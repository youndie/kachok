---
id: research-architecture
title: kachok — architecture research
type: research
status: active
date: 2026-09-05
---

# Research: the architecture of kachok

kachok is a BitTorrent client written in Kotlin. The engine — bencode, the peer wire protocol,
piece selection, choking, storage — is common Kotlin from the first commit; the I/O behind it is
whatever the platform does best, and on the desktop that platform is JDK 25: virtual threads, the
foreign memory API, compact object headers, the ahead-of-time cache. Phase 1 is a **headless JVM
client**; phase 2 puts a Compose Multiplatform UI on the same engine (desktop and wasmJs); phase 3
adds Android and iOS through `expect`/`actual`. The niche is deliberate: not a port of libtorrent,
and not another Java client that allocates a heap object per block — a client whose hot path is
socket → direct buffer → disk with nothing on the heap in between.

This document records **verified facts** (read in the JDK that is installed, in dependency
listings, in the protocol specifications), **decisions** — including where the research changed
the brief — and **risks**. Anything not verified is marked as a hypothesis and says where it will
be settled. The layer documents say what the system does; this one says why it is built this way.

The brief this research was written against is reproduced in [§5](#5-the-brief-and-where-the-research-departs-from-it),
next to every point where the research departs from it.

---

## 1. Verified facts

### 1.1 What JDK 25 actually ships as final, and what it does not

Verified on the JDK the project builds with — `openjdk 25.0.2 2026-01-20` — by reading the class
files with `javap`, the flags with `-XX:+PrintFlagsFinal`, and the sources in the JDK's own
`src.zip` (`jdk-25.0.2!/lib/src.zip`); and against the JEP texts at `openjdk.org/jeps/<n>`.

| Fact | Where verified |
|---|---|
| `java.lang.ScopedValue` is a final API in 25 (no `PreviewFeature` annotation in the class file) | `javap -v java.lang.ScopedValue`; JEP 506, *Release 25* |
| `java.util.concurrent.StructuredTaskScope` is **still preview** in 25 | `javap -v` shows `jdk.internal.javac.PreviewFeature` on the class; JEP 505 |
| Virtual threads are final since 21; `synchronized` no longer pins the carrier since 24 | JEP 444 (*Release 21*), JEP 491 (*Release 24*) |
| A blocking `SocketChannel` read on a virtual thread parks the virtual thread rather than the carrier | `jdk-25.0.2!/lib/src.zip!/java.base/sun/nio/ch/SocketChannelImpl.java`: `park(Net.POLLIN)` in `read`, `park(Net.POLLOUT)` in `write`, gated on `Thread.currentThread().isVirtual()` |
| Blocking file I/O on a virtual thread is *compensated* (the carrier pool grows), not unmounted | `jdk-25.0.2!/lib/src.zip!/java.base/sun/nio/ch/FileChannelImpl.java`: `Blocker.begin(...)` / `Blocker.end(...)` around `read`, `write`, positional variants, `transferTo` |
| The carrier pool's ceiling is `jdk.virtualThreadScheduler.maxPoolSize` | `jdk-25.0.2!/lib/src.zip!/java.base/java/lang/VirtualThread.java`, the scheduler's `createDefaultScheduler` |
| `-XX:+UseCompactObjectHeaders` is a **product** flag in 25, default `false` | `PrintFlagsFinal`: `bool UseCompactObjectHeaders = false {product lp64_product}`; JEP 519, *Release 25* |
| JEP 519 reports 22 % less heap and 8 % less CPU on SPECjbb2015, 10 % less time on a JSON parser benchmark | JEP 519, *Motivation* — those are the JEP's numbers for the JEP's workloads, not this project's |
| The AOT cache flags `AOTCache`, `AOTCacheOutput`, `AOTConfiguration`, `AOTMode` are product flags | `PrintFlagsFinal`; JEP 514 (*Release 25*), JEP 515 (*Release 25*) |
| The AOT cache requires jar-only, identical class paths and identical module options across training and production runs | JEP 483, *Description → Consistency* |
| ZGC is the generational collector only; the non-generational mode was removed in 24 | JEP 490 (*Release 24*); `PrintFlagsFinal` on 25 has no `ZGenerational` flag at all |
| G1 is the default collector on this machine; `UseZGC = false` by default | `PrintFlagsFinal` |
| `FileChannel.map(MapMode, long, long, Arena)` returning a `MemorySegment` exists; `Arena.ofConfined()` / `ofAuto()` / `global()` exist | `javap java.nio.channels.FileChannel`, `javap java.lang.foreign.Arena`; JEP 454 (*Release 22*) |
| `FileChannel` has positional `write(ByteBuffer, long)` and gathering `write(ByteBuffer[], int, int)`; `transferTo(long, long, WritableByteChannel)` | `javap java.nio.channels.FileChannel` |
| `StandardOpenOption.SPARSE` exists **and is ignored on Unix** | `javap java.nio.file.StandardOpenOption`; `jdk-25.0.2!/lib/src.zip!/java.base/sun/nio/fs/UnixChannelFactory.java`: `case SPARSE: /* ignore */ break;` |
| A heap `ByteBuffer` handed to channel I/O is copied into a temporary direct buffer first | `jdk-25.0.2!/lib/src.zip!/java.base/sun/nio/ch/IOUtil.java`: `Util.getTemporaryDirectBuffer(rem)` in both the read and the write paths |
| SHA-1 / SHA-256 / SHA-3 / SHA-512 intrinsics are on for this CPU | `-XX:+UnlockDiagnosticVMOptions -XX:+PrintFlagsFinal`: `UseSHA1Intrinsics = true`, `UseSHA256Intrinsics = true` (diagnostic flags, so invisible without the unlock) |
| `jlink`, `jpackage`, `jfr` and the `jmods` directory ship with this JDK build | `ls <JDK>/bin`, `ls <JDK>/jmods` |
| JFR's default configuration records `jdk.VirtualThreadPinned` | `<JDK>/lib/jfr/default.jfc` |
| Linking a run-time image without jmods is a build-time option of the JDK, not the default | JEP 493 (*Release 24*), *Restrictions* |

**Consequence 1 — the whole "one blocking channel per peer" design stands on two different
mechanisms.** Socket reads and writes *unmount* the virtual thread, so ten thousand parked peers
cost ten thousand stacks and no carriers. File reads and writes do **not** unmount: they block the
carrier and the scheduler compensates by adding one, up to `maxPoolSize` (256 by default). A design
that performs disk I/O from every peer's virtual thread therefore converts "thousands of peers" into
"up to 256 blocked platform threads" under load. That is why disk I/O is concentrated in one writer
([D4](#d4-one-writer-a-queue-of-blocks-and-one-gathering-write-per-piece)) and the read side is bounded
([D5](#d5-seeding-reads-go-through-transferto-first-mmap-is-a-measured-hypothesis)).

**Consequence 2 — direct buffers are not an optimisation, they are the absence of a copy.** The
JDK copies every heap buffer into a temporary direct buffer on the way to the kernel. A pooled
direct buffer that travels socket → pool → disk is the only path with zero copies on the Java side.

**Consequence 3 — `SPARSE` costs nothing and buys nothing on macOS and Linux**, where files are
sparse by default; it matters on Windows only. It stays in the open options because it is free and
phase 1 does not test Windows ([Risk 6](#3-risks-and-open-questions)).

**Consequence 4 — `StructuredTaskScope` is out.** The brief did not ask for it, and the point is
worth recording anyway: structured concurrency for this project is kotlinx.coroutines, not the JDK
preview API, so no `--enable-preview` anywhere.

### 1.2 The AOT cache, measured on this JDK

The JEP text for JDK 24 (JEP 483) says "ZGC is not yet supported". The JDK 25 JEPs (514, 515) do
not say whether that changed. So it was run. A one-class program on `-cp app.jar`, one-step
workflow (`-XX:AOTCacheOutput=<file>`), three configurations:

| Configuration | Result |
|---|---|
| G1 (default) | cache created, 11.9 MB; mapped on the next run (`-Xlog:aot=info`: *Opened AOT cache*) |
| `-XX:+UseZGC` | cache created, 10.0 MB; **mapped on the next run under ZGC** — the JDK 24 limitation is gone on 25.0.2 |
| `-XX:+UseCompactObjectHeaders` | cache created, 12.5 MB; mapped; the log records `UseCompactObjectHeaders = 1` in the cache |
| a G1-made cache run under `-XX:+UseZGC` | **refused**: *The saved state of UseCompressedOops and UseCompressedClassPointers is different from runtime, CDS will be disabled* — and the program then ran normally without it |

"Mapped" in this table was read off *Opened AOT cache*, which §1.3h later showed the VM prints
before a refusal as well; the rows were not read again with the line that does prove it (B-163).

The AOT cache built from a `jlink`ed run-time image (the one in §1.3) is created the same way.

**Consequence 1.** The cache is bound to the exact VM configuration — collector, compressed oops,
header layout — and to the exact jar list. The distribution has to fix all of those in a launcher,
build the cache with that launcher's flags, and ship the cache next to the jars. A user who edits
the flags gets a silently uncached start, not an error.

**Consequence 2.** "Silently" is the risk: the fallback is a warning line and a normal start. A
distribution smoke test has to assert that the cache was *mapped*, not that the program ran —
[Risk 3](#3-risks-and-open-questions).

### 1.2a2 What the cache is worth, and what it costs

The cache §1.2 proved *works* is now the one the distribution ships, trained by a real 8 MB
download through the launcher (`./gradlew :cli:aotCache`). macOS/aarch64, JDK 25.0.2, 2026-09-05,
ten timed runs per configuration after two warm-ups, min/median:

| Start | With the cache | Without | Saved |
|---|---|---|---|
| `kachok` with no arguments (usage, exit 2) | 50 / 51 ms | 102 / 103 ms | **52 ms, 51 %** |
| `kachok download <torrent whose tracker refuses>` | 438 / 459 ms | 663 / 674 ms | **215 ms, 32 %** |

| | Size |
|---|---|
| run-time image + jars | 35 MB |
| the cache | **27.9 MB** |
| what a user unpacks | 63 MB |

**Consequence 1 — the trade is size for start-up, and it is a large trade in both directions.** The
cache nearly doubles the distribution and halves the start. For a client a user launches and leaves
running, 215 ms is not much; for one driven from a script it is most of the run. The number to
revisit is the *training workload*: this cache was recorded over a whole download, so it holds the
wire, the picker, the hasher and the writer as well as the start-up path. A cache trained on
start-up alone would be smaller and worth less.

**Consequence 2 — the cache is not bound to the directory it was built in.** Measured by copying
the distribution elsewhere on the same machine: `Opened AOT cache` at the new path and the same
51 ms. Read again on 2026-10-30 with the line that proves the mapping (B-163): the image copied
with `cp -a` on the Linux box, 25.0.4.1, logs `Using AOT-linked classes: true` at the new path. The launcher's class path is written relative to its own location, which is what makes that
true; an absolute one would have made a moved distribution silently uncached.

**Consequence 3 — the proof has to run through the launcher.** `scripts/verify_runtime_image.sh`
trains and then checks inside `debian:stable-slim`, and an earlier version of it did not: it wrote
its *own* launcher instead of copying the build's, so the training run had no `KACHOK_JVM_OPTS` to
read and trained nothing at all. The script had a mechanism against exactly this drift — it reads
the module set and the flags out of the image the build produced — and then re-introduced the drift
two lines below it. A copy of a generated artefact is the same hazard as a copy of a number.

### 1.2a The transport, measured on this machine

Verified by `SocketPeerConnectionTest` (B-07) on macOS/aarch64, JDK 25.0.2, 2026-09-05.

| Measurement | Result |
|---|---|
| 1 000 connections to a local peer, each parked on a blocking `SocketChannel.read` | **+8 platform threads**, and 266 ms to open all of them |
| the same, per connection | 0.008 platform threads |

**Consequence.** The design's central claim is not a quotation from a JEP any more. One thread per
connection would have been a thousand platform threads; the eight are the carrier pool growing to
the machine's parallelism. The test asserts a bound of `availableProcessors() + 32` rather than
the measured 8, because the bound rules out the failure that matters — one platform thread per
peer — without failing on a scheduler that adds a carrier for its own reasons.

### 1.2b A real swarm, measured

The Debian 13.6.0 netinst image — 791 674 880 bytes, 3 020 pieces of 256 KiB, HTTP tracker —
downloaded from the public swarm on 2026-09-05, macOS/aarch64, JDK 25.0.2, with JFR recording and
`-Xlog:gc`. The SHA-256 of the result equals the one Debian publishes in `SHA256SUMS`, which is
the only oracle here that this project did not write.

| Measurement | Result |
|---|---|
| Time to complete | 368 s, about 2.05 MB/s |
| Peers | 21–24 unchoked of ~50 known; 35–105 requests in flight |
| `jdk.VirtualThreadPinned` events | **0** |
| Heap live after GC | **8 MB** peak, in a 256 MB heap |
| Young collections | 4, longest 14.8 ms, mean 8.9 ms |
| Full collections | 0 |
| Allocation samples on the block path | **none** — no sample in `readLoop`, the pool or the writer's block handling |
| Allocation samples, top two sites | `PiecePicker.rarestUnstarted` (353), `PiecePicker.next` (182) |

**Consequence 1 — the memory design holds, and by a wide margin.** Eight megabytes live for a
download running at two megabytes a second is the off-heap design working: the data is in pooled
direct buffers and the heap holds bookkeeping. Open question 2 asked what heap the engine needs;
the answer is "far less than the 256 MB the launcher gives it", and the number to argue about now
is how much lower to set it, not whether 256 is enough.

**Consequence 2 — no carrier was ever pinned.** The claim §1.1 took from the JEPs is now a
measurement under load: 80 496 socket reads on virtual threads, zero pinning events.

**Consequence 3 — the allocation that remains is in the picker, not on the block path.** The brief
asked for zero garbage where the bytes flow, and that is what the profile shows. What it also shows
is `rarestUnstarted` building a candidate list over all 3 020 pieces on **every** request — the one
place in this engine that allocates per decision. It is not on the byte path and it did not cost
anything measurable here; it will at a hundred thousand pieces
([B-43](../backlog/B-43-picker-allocates-per-decision.md)).

### 1.2c The baseline profile

The Debian swarm again, two runs — one to completion (§1.2b) and one of 449 pieces stopped
deliberately — with `settings=profile` and `-Xlog:gc`. The two agree, which is the only reason to
believe either.

| Measurement | Completed run | Partial run |
|---|---|---|
| `jdk.VirtualThreadPinned` | 0 of 80 496 socket reads | 0 of 9 080 |
| Peak **platform** threads | 25 | 25 |
| Live heap after collection | 8 MB | 6 MB |
| Young collections / full | 4 (max 14.8 ms) / 0 | 1 (3.3 ms) / 0 |
| Buffer pool peak | not instrumented | **117 of 144** |
| Top allocated type | `java.lang.Integer` | `java.lang.Integer` |
| Top allocation site | `PiecePicker.rarestUnstarted` | `PiecePicker.rarestUnstarted` |

**Consequence 1 — the pool cap formula was wrong, and the measurement is what showed it.** It was
`maxStartedPieces × blocksPerPiece + pipelineDepth`, which reads as "the blocks of the pieces in
flight, plus one peer's worth of reads in progress". There is not one peer; a block occupies a
buffer from the moment its read begins, so the transient term is bounded by the number of *peers*,
not by one peer's pipeline. At 19 unchoked peers the pool peaked at 117 of 144 — 81 % of a cap that
a faster link would have hit, and hitting it does not break anything but silently throttles the
download. The formula is now `maxStartedPieces × blocksPerPiece + maxPeers`.

**Consequence 2 — the allocation that remains is boxing, and it is in one place.** `Integer` is the
most-allocated type in both runs, from `PiecePicker.rarestUnstarted` building a `List<Int>` of
candidate pieces on every request. Nothing on the block path appears at all. That is
[B-43](../backlog/B-43-picker-allocates-per-decision.md), and the profile has now named not just
the method but the mechanism.

*(Later, B-43: fixed, and the size of it measured. On a 100 000-piece torrent one choice allocated
**4 477 304 bytes** before and **448 bytes** after — `getThreadAllocatedBytes` over a hundred
choices, `PickerAllocationTest`. The profile's `Integer` had two sources, not one: the candidate
list, and `index in started` on a `Map<Int, _>`, which boxes the index once per piece per request.
A `BooleanArray` beside the map removes the second.)*

**Consequence 3 — Open question 2 is answered.** The engine's heap is 6–8 MB live under load. The
launcher's `-Xmx256m` is thirty times what the engine needs. *(§1.2d, later: this paragraph then
left the setting alone on the grounds that phase 2's UI would want the room. Measured, 128m keeps
the same live set, pauses less in total, and costs 80 MB less resident memory, and phase 2 will set
its own flags for its own process. The launcher sets `-Xmx128m`.)*

**Consequence 4 — writes are rare because they are gathered.** 20 sampled `jdk.FileWrite` events
against 449 pieces, and 9 `FileRead`. The gathering write and the deferred `force()` are visible in
the profile rather than only in the design.

### 1.2c2 A second torrent, and what it costs

Measured in phase 2 for [B-54](../backlog/B-54-many-torrents.md), because the question the item had
to answer was whether the buffer pool should be shared by a set of torrents or stay one per
session.

Two 4 MiB torrents in 256 KiB pieces — sixteen blocks a piece, so the pool is actually asked for
something; with the one-block pieces the earlier fixtures used it hands out eight buffers however
large the torrent is — downloading at once from two local swarms in one process, through one
`TorrentSet`.

| | peak outstanding | cap |
|---|---|---|
| torrent A | 18 | 178 |
| torrent B | 18 | 178 |

The cap is `maxStartedPieces × blocksPerPiece + maxPeers` = 8 × 16 + 50. Each peak is a tenth of
it, which is the same shape as the single-torrent measurement in §1.2c (117 of 144 against a real
swarm, where the peers were real and numerous).

**Consequence — the pool stays per session.** Sharing one would have bought a global cap and cost
the property the design rests on: *the cap is the back-pressure*, and back-pressure that is global
lets a fast torrent's peers take the buffers a slow torrent's writer is waiting for. Direct buffers
are allocated lazily and never freed, so N pools cost what N torrents actually use rather than the
sum of their caps — 36 buffers, 576 KiB, for the two above.

> **Amended 2026-10-31 ([B-174](../backlog/B-174-the-block-memory-is-one-budget-for-the-client.md)).**
> "What N torrents actually use" was true of 4 MiB test torrents and is not a bound: a pool keeps
> its peak for the life of the process, and each cap is the torrent's *own* window — 500 peers at a
> pipeline of 64 is 32 500 buffers, 508 MiB, per torrent. Three films in 8 MiB pieces downloading at
> 100 Mbit/s in the window (`MaxDirectMemorySize=192m`) had 8 959 buffers on loan, 140 MiB, when
> every torrent stopped at once, peers connected and requests out, and stood still until the window
> was restarted (read off the MCP server's `torrent_status` every 20 s, 10:50–11:05; a thread dump
> showed no thread blocked on a disk or a lock). *Inferred, not seen:* with the JDK's own direct
> buffers on top, the next `allocateDirect` had no room, and an open piece cannot finish without the
> block it was for — no error reached any surface to say so. At 16 Mbit/s the same
> torrents never opened enough pieces to reach it. The replacement keeps the per-torrent cap and
> its back-pressure, and adds what was missing: the buffers come from one pool for the set, and a
> piece is reserved whole from one budget before it begins, both split from the VM's direct memory
> (`SharedBlockBudget`). A writer is never waiting on a buffer — it only gives them back — so the
> concern above is met by the reservation: every open piece has room for the rest of its blocks.
>
> **Amended again 2026-10-31 ([B-175](../backlog/B-175-a-piece-waits-on-its-slowest-peer-outside-the-endgame.md)).**
> The budget has a cost the measurement above could not show, because its swarms were fast: few
> open pieces means few pieces for a torrent's peers to share, and a piece closes at the speed of
> the slowest peer holding any of its blocks. With the limits off on slow swarms the same window
> held 120 MiB of 140 reserved in every sample for eight minutes and downloaded 1.3 MiB/s, peers
> connected with nothing asked of them, because the endgame waits for the torrent's last reachable
> block. An idle peer now takes over a block that has sat on another for ten seconds — a guess, not
> a measurement — and the loser is cancelled, as in the endgame.
>
> **Amended again 2026-12-25 ([B-268](../backlog/B-268-a-fast-peer-steals-from-slow-ones.md)).**
> Ten seconds saves a torrent whose peers are all slow; it does nothing for one fast peer among
> them, which drains what is free in a moment and waits. A user saw a neighbour on their own network
> give no more than anybody else in the swarm. Simulated, 180 peers of 16 to 530 KiB/s and pieces of
> 8 MiB: a peer good for 15.6 MiB/s gave 1.7. The size of the request queue, the obvious suspect, was
> not it: beside 40 slow peers, with room in the window, the same queue let a real peer give
> 34 to 75 MiB/s. What replaces the wait is an estimate: the picker knows how many
> blocks each peer owes and how fast it gives, so a faster peer takes at once what is more than a
> second further off than it needs to be. The same peer then gives 13.2 MiB/s, the slow ones lose
> nothing and 1.4 % of the blocks come twice. The second is measured: at 0.6 s the speed is the same
> and the waste half as much again or more, because a peer has about half a second of its sending
> past recall.

**What is shared instead:** the listener, because there is one port and it is announced to every
tracker; the DHT, because there is one routing table and BEP 5's `implied_port` needs one stable
source port; and the dispatcher, because every coroutine in the engine already runs on the same
virtual-thread executor. An incoming peer names the torrent it wants in its own handshake, so the
socket is read first and routed second — which is why `SocketPeerConnection` grew a two-step
accept.

*Not measured: what happens at sixteen torrents, which is what the design's list draws. The two
numbers above are linear in the count only if the peers are, and a real swarm decides that.*

### 1.2c4 What asking in order costs, and the stand that cannot say

The figure [B-65](../backlog/B-65-sequential-download.md) refused to invent, taken with the harness
of [B-125](../backlog/B-125-a-measurement-that-is-a-pair.md): 128 pieces of 16 KiB, five seeds —
one holding the torrent and four holding a fixed half each, so availability runs from one to five
across the pieces — each seed limited to 256 KiB/s. Four rounds, interleaved, the first of each
discarded, on the Linux build machine (20 cores, 2026-09-20).

| | runs | median | ratio |
|---|---|---|---|
| rarest-first | 1625, 1612, 1621 ms | 1621 ms | — |
| sequential | 1624, 1613, 1623 ms | 1623 ms | 0.99–1.01, **contains 1.00** |
| *unlimited (control)* | 1620, 1611, 1613 ms | 1613 ms | — |
| *half the swarm's rate (control)* | 3448, 3449, 3196 ms | 3448 ms | **2.14** (1.97–2.14) |

**The null is believable because of the last two rows and for no other reason.** A stand that cannot
distinguish anything reports "no difference" in exactly the same words as a stand on which two
variants really are the same, so the catalogue carries a positive control — the same client against
itself with its download limited to half of what the swarm will give it — whose answer is
arithmetic. It says 2.14. The harness can see a difference of that size; it saw none between the
orders.

**What the null means is narrower than it looks, and this is the honest part.** Five seeds at
256 KiB/s is 1.25 MiB/s, and 2 MiB at 1.25 MiB/s is 1.6 seconds — which is what *both* variants
took, to within a few milliseconds. On this stand the client is bound by the swarm's bandwidth, and
no order can beat a cap. So what was measured is: **asking in order costs nothing while the swarm's
bandwidth is the bottleneck** — worth knowing, and not the claim B-65 made.

B-65's claim was about the *other* peers — *"every peer asks for piece 0 first, nobody has anything
rare to trade"* — and that is an externality: a cost this client imposes on a swarm, which cannot
appear on a stand with one leecher and five seeds that hold everything they hold from the start.
Measuring it needs several leechers trading with each other and no seed with the whole torrent
([B-126](../backlog/B-126-a-stand-with-more-than-one-leecher.md)). Until that exists, the swarm cost
of `sequential` remains a direction and not a number, and it is now written down *why* rather than
merely that.

### 1.2c5 What asking in order costs the swarm, measured on a swarm

[§1.2c4](#12c4-what-asking-in-order-costs-and-the-stand-that-cannot-say) could not answer
[B-65](../backlog/B-65-sequential-download.md)'s claim because it had one downloader, and the claim
is about the peers a client trades with. The stand of
[B-126](../backlog/B-126-a-stand-with-more-than-one-leecher.md) has four: 10 MiB in 64 KiB pieces,
**one** seed whose uplink is 1 MiB/s shared across all of its connections, four clients that start
together and can find each other through the tracker. Four rounds, interleaved, the first of each
discarded, Linux build machine, 2026-09-20.

| | makespan | blocks from the seed |
|---|---|---|
| rarest-first | 39 250, 39 250, 39 256 ms | 2 512, 2 513, 2 512 |
| sequential | 39 997, 39 993, 40 003 ms | **2 560, 2 560, 2 560** |
| | ratio **1.02** (1.02–1.02) | four whole copies is 2 560 |

**2 560 is exactly four copies of the torrent.** Four clients asking in order took every single block
from the seed and gave each other nothing, in every run, without exception. Rarest-first traded 48
blocks — 1.9 % — and that is the whole of the difference: 48 blocks is 768 KiB, which at the seed's
1 MiB/s is 0.75 s, and the makespans differ by 0.747 s. The mechanism and the number agree to three
figures, which is the part worth trusting.

So B-65's sentence is confirmed in direction and mechanism: *every peer asks for piece 0 first,
nobody has anything rare to trade*. What it is not is large, and the reason belongs to the stand
rather than to the picker: **connections start choked, the choke pass runs every ten seconds and the
optimistic slot rotates every thirty**, so a forty-second swarm gets about four passes and trading
barely begins for either order. The 2 % is a floor measured in a swarm that had almost no time to
trade at all; what a swarm of hours does is not in these numbers.

**Two defects in the stand had to be found before any of this meant anything, and both were found by
looking at where the bytes came from rather than at the clock.** The seed's rate was per connection,
so "one seed at one client's worth of bandwidth" gave each of four clients that bandwidth in full and
nobody needed to trade; and the first stand ran for four seconds, which is shorter than the choker's
pass, so nothing was ever unchoked. Each version reported a confident ratio of 1.00. A comparison
that cannot say where the bytes came from cannot tell a null result from a stand that asked nothing,
which is why the report now prints the seed's own count beside every median and refuses to publish a
ratio when both sides took everything from the seed.

### 1.2c6 Why four clients give each other nothing, and it is not the choker

[B-126](../backlog/B-126-a-stand-with-more-than-one-leecher.md) left a number lying beside its
result: even the better picker moved only 1.9 % of the data between the four clients. The obvious
suspect was time — connections start choked, the choke pass is ten seconds, the optimistic slot
thirty — so [B-127](../backlog/B-127-trading-barely-starts-before-a-download-ends.md) took the same
stand at three durations, which is the same swarm given more to download.

| torrent | in the swarm | gave / took | from the seed |
|---|---|---|---|
| 10 MiB | 39.3 s | 1.9 % | 39.2 of 40.0 MiB |
| 30 MiB | 119.2 s | 0.6 % | 119.2 of 120.0 MiB |
| 60 MiB | 239.2 s | 0.3 % | 239.2 of 240.0 MiB |

Two runs at each size, agreeing to the tenth of a percent. **The share falls as the swarm lasts
longer, and the absolute does not move: 0.8 MiB traded, every time.** Trading does not start slowly
here — it happens once, at the very beginning, and then stops. Time was the wrong variable, and the
hypothesis the item was written on is refuted by its own measurement.

**The cause is one line in the picker, and it is the tie-break.** Rarest-first breaks ties by taking
the lowest index — `if (availableFrom < rarest)`, strictly less. On a fresh swarm around one seed
every piece nobody has yet has availability 1, so *every* client resolves the tie the same way and
asks the seed for the same piece. Four clients that always want the same piece next stay in lock
step, and a swarm in lock step has nothing to trade: each of them can only wait for the seed.

An experimental build differing in that line alone — a reservoir sample among the equally rare,
which is the technique already used for the first piece of a torrent — on the same stand, the same
machine, the same afternoon:

| torrent | | in the swarm | gave / took |
|---|---|---|---|
| 10 MiB | lowest index | 39.3, 39.2 s | 1.9 % |
| 10 MiB | **random among the rarest** | **13.1, 12.6 s** | **68.8 %, 68.6 %** |
| 30 MiB | lowest index | 119.2, 119.2 s | 0.6 % |
| 30 MiB | **random among the rarest** | **34.2, 33.4 s** | **71.7 %, 72.2 %** |

The clients give each other seventy per cent of the data instead of two, and the swarm finishes
**three times faster**. The seed stops being asked for four copies and is asked for a little over
one.

So the answer to the question B-127 asked — *is a short-lived client a free rider?* — is that
duration has nothing to do with it. **This client is a free rider at every duration**, because its
picker keeps it in step with its peers, and it stops being one the moment the tie is broken at
random. The fix and its acceptance are [B-128](../backlog/B-128-ties-among-equally-rare-pieces.md);
it is not folded in here, because a measurement and a change to the download path of every torrent
are two things to review, and the measurement is what makes the change arguable.

**Taken again after the change shipped** ([B-128](../backlog/B-128-ties-among-equally-rare-pieces.md)),
on the build this repository now has rather than on a patched one, with stderr captured in full:

| torrent | in the swarm | gave / took | from the seed |
|---|---|---|---|
| 10 MiB | 12.8, 12.6 s | 68.0 %, 68.8 % | 12.8, 12.6 of ~41 MiB |
| 30 MiB | 34.0, 34.2 s | 71.8 %, 71.5 % | 34.1, 34.3 of ~121 MiB |

The shipped build reproduces the experimental one, which is the only reason the experiment above is
worth quoting: a number taken from a patch that never became the product measures the patch.

**And it costs a single downloader nothing.** The `picker-order` stand of §1.2c4 — one client, five
seeds, rarest-first against in-order — re-run after the change: rarest-first 1 624 ms median against
1 625 ms for in-order, *no difference this stand can see*, against 1 621 and 1 623 ms before it. The
stand is bandwidth-bound, so what this says is narrow and is exactly what it needs to say: drawing
the tie rather than taking the lowest index did not make one client's own download slower.

*One caveat carried from the experiment: in the runs with heavy trading the clients between them
recorded taking 40.9 MiB of a 40.0 MiB torrent — about 2 % more than exists. A counter that rises
per verified piece can only do that if a piece was verified twice, and it was:
[B-129](../backlog/B-129-a-piece-can-be-verified-twice.md) found every arriving block going to the
writer even for a piece already had, which the writer then gathered into a fresh entry and verified
— and wrote — a second time. **Fixed**, and the same stand now reports `40.0 MiB of 40.0 MiB taken`.
The ratios above are unaffected: the denominator was inflated identically in both arms, and the
2 % was real bandwidth spent, which is why it is counted rather than merely dropped.*

### 1.2c3 What the desktop stage did not decide

Recorded because [B-40](../backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md) is the one
phase-2 item that cannot be built without an answer somebody else owns.

The browser build was answered in phase 1 as *the JVM headless client is the backend, the browser
build of the UI is its client*. The desktop stage has since made three of that answer's assumptions
checkable rather than hopeful — `SessionState` is still plain data, the UI's whole mapping layer is
pure functions of it, and `TorrentSet` is a process that already holds several sessions and routes
an incoming peer by info hash.

**Three questions remain and none of them is a measurement:** which transport, which serialisation,
and what happens when the socket is not only local. Nothing built so far forces any of the three,
and picking one would put an authentication model in the repository that nobody chose. Left open on
purpose; the item says so too.

### 1.2d The collector, the headers and the heap, measured against each other

Six configurations, the same 1 GB download three times each, round robin so that whatever else the
machine did during those minutes landed on all six. The swarm is local — one seed in the harness
process, serving from memory — because a collector is chosen on its behaviour at this engine's
allocation rate, and the public swarm sets that rate by whatever the internet gives on the day: two
runs of one configuration would have differed more than two configurations do. Pauses and heap come
from the run's own flight recording (`jdk.GCPhasePause`, `jdk.GCHeapSummary`) rather than from
`-Xlog:gc`, whose shape differs per collector; resident memory is sampled every 100 ms. Every run's
output was checked against the SHA-256 of the payload, so no row is a configuration that was fast
because it was wrong. macOS 27/aarch64, JDK 25.0.2, 2026-09-05,
`./gradlew :cli:collectorBench -PbenchArgs="--megabytes 1024 --runs 3"`.

| Configuration | Wall (s) | Heap after GC | Max pause | Total pause | Collections | Peak RSS |
|---|---|---|---|---|---|---|
| G1 + compact headers, 256m | 3.6–3.9 | 8 MB | 3.39–4.10 ms | 13.9–16.2 ms | 5 | 257–265 MB |
| G1, 256m | 3.5–3.9 | 8 MB | 3.12–4.30 ms | 14.6–16.4 ms | 5 | 262–263 MB |
| ZGC + compact headers, 256m | 3.6–4.0 | 68–74 MB | 0.03–0.05 ms | 0.2–0.4 ms | 9–10 | 349–354 MB |
| ZGC, 256m | 3.7–4.4 | 78–88 MB | 0.01–0.04 ms | 0.3–0.4 ms | 9–11 | 342–343 MB |
| **G1 + compact headers, 128m** | 3.6–3.9 | 7–8 MB | 3.73–3.86 ms | **12.3–13.2 ms** | 9 | **180–186 MB** |
| G1 + compact headers, 64m | 3.6–3.7 | 8 MB | 4.70–5.38 ms | 28.3–30.9 ms | 18 | 144–147 MB |
| ZGC + compact headers, 64m | 4.1–4.6 | 62–64 MB | 0.03–0.05 ms | 1.7–1.9 ms | 65–75 | 183–191 MB |

Each cell is the range over three runs. **Wall time decides nothing here** and is in the table only
to show that: the spread within a configuration covers the spread between configurations, because
the download is bounded by the local seed, the disk and the SHA-1 of a gigabyte, not by garbage
collection. What separates the rows is the other five columns, and those are tight.

"Heap after GC" is not the same quantity in the G1 rows and the ZGC ones, and the table would
assert more than was measured if that went unsaid. The live set is a property of the program, not
of the collector: G1's 8 MB is that. ZGC's 62–88 MB is what its heap holds when its own summary is
written — it lets the heap fill further before collecting and reclaims after the summary. ZGC is
not keeping ten times the data alive; it is keeping ten times the memory occupied, which is
precisely why its resident set is 90 MB larger.

**Consequence 1 — G1, and now for a reason rather than by elimination.** ZGC delivers what it
promises: pauses of 10–50 µs against G1's 3–5 ms, a hundredfold. It charges 90 MB of resident
memory for them at the same heap setting. A headless BitTorrent client has no frame to miss and no
request to answer; its own timers are in seconds, and five four-millisecond pauses per gigabyte
downloaded are invisible in a run whose pieces arrive over the network. Ninety megabytes on a
process whose live set is eight is not invisible. This is the opposite trade from the one ZGC is
built for, and it is the trade this program makes.

**Consequence 2 — compact object headers are not measurable here, and the reason to keep them
changes.** D6 took the brief's "10–20 % of heap" as the argument. With and without, at 256m: 8 MB
live either way, 257–265 MB against 262–263 MB resident, pause ranges that overlap. The claim is
not wrong about headers; it is irrelevant at a live set of 8 MB, where a fifth of the object
headers is well under a megabyte and the resident set is dominated by *committed* heap. The flag
stays because it costs nothing, because the AOT cache is already built with it (§1.2), and because
phase 2 puts a UI in this process where the live set will be large enough for the number to
reappear — and now there is a row to compare it against.

**Consequence 3 — the heap setting mattered more than the collector, and it was never measured.**
`-Xmx256m` came from the brief and survived two milestones unexamined. At 128m the engine sees the
same 8 MB live set, spends *fewer* total milliseconds paused (12.3–13.2 against 13.9–16.2 — more
collections, each of a smaller young generation), and the process is 80 MB smaller. At 64m the
curve turns: total pause more than doubles to 28–31 ms and the longest grows to 5.4 ms. 128m is
where the measurement points, and it is what the launcher now sets. This also retires the last
piece of Open question 2: not "is 256 enough" but "256 was three times more than it should have
been".

**Consequence 4 — the flags are pinned, not inherited.** `-XX:+UseG1GC` is now explicit. G1 is this
JDK's default on this machine, so the flag changes nothing today; it exists because §1.2 measured
that an AOT cache built under one collector is refused under another *silently*, and a JDK that
changes its default would turn the distribution's cache into a warning nobody reads.

### 1.3 A trimmed run-time image, measured

`jlink --add-modules java.base,java.net.http,jdk.jfr,java.management --strip-debug --no-man-pages
--no-header-files --compress zip-6` from this JDK produces a **32 MB** image on macOS/aarch64 that
runs `java -version` and creates an AOT cache. The brief's "40–60 MB instead of the full JDK" is
consistent with that for a headless client; the Compose phase adds `java.desktop` and grows it.

**Consequence.** The phase-1 distribution does not need `jpackage` or the Compose Gradle plugin:
a run-time image, the application jars on the class path, a launcher script and an AOT cache is
the whole artefact — [D10](#d10-phase-1-ships-a-jlinked-runtime-plus-jars-jpackage-arrives-with-compose).

*(§1.3b, later: the module set in the `jlink` line above was wrong in both directions. What the
build ships now is measured.)*

### 1.3b The module set, read out of the jars

`jdeps --print-module-deps --ignore-missing-deps --multi-release 25` over the distribution's own
jars (`cli`, `engine-jvm`, `kotlin-stdlib`, `kotlinx-coroutines-core-jvm`, `annotations`) on
2026-09-05, JDK 25.0.2:

| Module | In §1.3's list | What `jdeps` says | Verdict |
|---|---|---|---|
| `java.base` | yes | required | keep |
| `java.net.http` | yes | required | keep |
| `java.instrument` | **no** | required | **added** — kotlinx-coroutines' debug agent |
| `jdk.unsupported` | **no** | required | **added** — `sun.misc.Unsafe`, from the Kotlin runtime |
| `jdk.jfr` | yes | not referenced | kept **as a decision**, see below |
| `java.management` | yes | not referenced | **dropped**, 688 KB |

> **Amended 2026-10-31 ([B-174](../backlog/B-174-the-block-memory-is-one-budget-for-the-client.md)).**
> `java.management` is referenced now: the engine reads `-XX:MaxDirectMemorySize` through
> `ManagementFactory` to size the client's block budget, so it is back in both images, 688 KB. Found
> the late way this section warns of — the window built without it opened no torrent and reported
> nothing — and the engine falls back to the heap's ceiling if an image is ever linked without it.

| Image (macOS/aarch64, `--strip-debug --no-man-pages --no-header-files --compress zip-6`) | Size |
|---|---|
| what `jdeps` requires | 31.4 MB |
| + `jdk.jfr` — what the build ships | **32.2 MB** |
| + `java.management` | 32.8 MB |
| §1.3's original set | 32.7 MB |

**Consequence 1 — two of the required modules would have been found by a user.** `java.instrument`
and `jdk.unsupported` are reached from code paths that do not run at start-up: the coroutines debug
agent is loaded only when enabled, and `Unsafe` when the Kotlin runtime happens to need it. The
image without them starts, prints its usage, parses a torrent and reports an unreachable tracker —
every check short of the one that matters. This is what a module set fails like.

**Consequence 2 — `jdk.jfr` is not optional in the way "unreferenced" suggests.** With
`-XX:StartFlightRecording` on an image that lacks it, the VM does not warn and does not run without
recording; it refuses to start at all: `java.lang.module.FindException: Module jdk.jfr not found`,
from boot layer initialisation. The distribution is profilable or it is not, and 824 KB is the
price. Nothing else in the table costs enough to argue about.

**Consequence 3 — the check has to run where there is no JDK.** None of this can be established on
the machine that built the image: a `java` on the `PATH`, a `JAVA_HOME`, a JDK the launcher could
fall back on. `scripts/verify_runtime_image.sh` links the same module set for `linux/amd64` in a
container, serves a torrent from this machine, and runs the client in `debian:stable-slim` — which
it first checks has no `java` at all. On 2026-09-05 it downloaded 8 MB, 32 pieces, and
`sha256sum -c` agreed. The `linux/amd64` image is 47 MB against the 35 MB of this machine's
`macos/aarch64` one, jars included.

### 1.3e The desktop image, and the module nobody needs

The Compose distribution is a second trimmed runtime, linked by `jpackage` from what
`nativeDistributions { modules(...) }` names, and it shipped without `java.net.http`. The packaged
Windows build died on its first announce with `NoClassDefFoundError: java/net/http/HttpClient`;
adding the module fixed it, confirmed by a real download on Windows 11 (build 26200) on 2026-09-06.

**This is §1.3b's Consequence 1 happening again, to the module set nobody wrote a check for.** The
CLI's image has `scripts/verify_runtime_image.sh`, which runs the client in a container with no JDK
at all. The desktop image has nothing: `:ui:run` and all 559 tests use the full JDK, and the trimmed
runtime exists only inside `createDistributable`, whose next step is to zip it. Filed as
[B-78](../backlog/B-78-nothing-runs-the-packaged-application.md), and **closed on 2026-09-06**: the
distribution now answers `--preflight`, and `:ui:check` runs it against the image on the platform
that produced it. There is no `java` in that image to run anything else with — `jlink` strips the
native commands and the runtime image has no `bin` directory — so the application's own launcher is both the only
way in and the most faithful one.

**`jdk.crypto.ec` is not needed, and the reasoning that said it was is worth writing down.** The
argument was: JCA providers are loaded by name, so `jdeps` cannot see them; this client speaks
`https://` trackers; therefore the elliptic-curve provider must be named explicitly or every TLS
handshake fails at ECDHE. The first clause is true and the conclusion is false on this JDK.

Measured on 2026-09-06, JDK 25.0.2 (macOS/aarch64). Two images linked from the CLI's module set,
one with `jdk.crypto.ec` and one without; a `com.sun.net.httpserver.HttpsServer` on loopback with a
**secp256r1** self-signed certificate; the client run from each image:

| Image | `Security.getProvider("SunEC")` | ECDHE suites enabled | TLS 1.3 handshake against an EC certificate |
|---|---|---|---|
| without `jdk.crypto.ec` | `SunEC version 25` | 14 of 31 | **completes**, HTTP 200 |
| with `jdk.crypto.ec` | `SunEC version 25` | 14 of 31 | completes, HTTP 200 |

The two images are the same size to the megabyte. The provider moved into `java.base`, so the module
adds a name and nothing else. **Consequence:** neither module list needs it, and a future reader who
reaches the same argument should stop here. A trimmed runtime stops being trimmed one plausible
guess at a time.

### 1.3f A real public swarm, on all three platforms

Every measurement above this line was taken against `LocalSwarm` — one seed on loopback, which is a
disk and a socket and no swarm at all. This is the other kind: Debian 13.6.0 netinst, 791 674 880
bytes in 3 020 pieces, from whoever was seeding it on 2026-09-07, through `kachok download`.

| | Wall | Rate | Peers connected, of known | Buffer pool at peak |
|---|---|---|---|---|
| macOS 27, aarch64 | 278 s | 2.7 MiB/s | 10–42 of up to 768 | 120 of 178 |
| Ubuntu 24.04, x86-64 | 67 s | 11.3 MiB/s | 17–25 of up to 306 | 118 of 178 |
| Windows 11 26200, x86-64 | 54 s | 14.0 MiB/s | 20–26 of up to 275 | 145 of 178 |

All three finished, and all three produced a file whose SHA-256 is Debian's published one. The
per-second progress line is the clock, so the wall times are ±1 s.

**The rates are not a comparison of the three machines.** They share one connection and the macOS
run went first and alone for its first ninety seconds, after which the other two ran beside it — so
the mac's 2.7 MiB/s is a number measured *while two other clients on the same line were downloading
the same torrent*, which is the least favourable of the three positions and not a property of the
platform. What the table is evidence for is that each platform completes and verifies, and that the
pool's cap holds on all of them: 178 buffers is `maxPeers + pipelineDepth × …` and the peak never
reached it.

**The known-peer counts are the tracker's, and they are much larger than the connected ones** — 768
against 42 on the mac — which is `maxPeers = 50` doing its job rather than a failure to dial.

Two things this exercised that no local swarm can:

* **The port range.** The Windows run bound **6883**, because 6881 and 6882 were held by earlier
  attempts on the same box. `TrackerProtocol.PORT_RANGE`'s fallback is normally only exercised by a
  test that occupies ports on purpose.
* **Resume, on data somebody else's swarm produced.** A second run over the finished directory said
  `resuming with 3020 of 3020 pieces` and completed without asking the swarm for anything.

### 1.3g What the desktop image is made of, and what ProGuard takes out of it

> **Amended 2026-10-31 ([B-173](../backlog/B-173-the-window-ships-unshrunk-and-without-an-aot-cache.md)).**
> This section measured what ProGuard takes out and B-155 shipped it. It cannot stay: with Compose's
> optimisation on, the shrunk window threw `java.lang.VerifyError: Inconsistent stackmap frames` in
> `SeededDesignKt.seededDesign` the moment the colour setting was changed (read off
> `startup-error.txt` on the Windows machine, `kachok-0.1.222`), and `checkDistributable` and
> `checkDownload` had both passed on that image, because neither draws the seeded scheme; with a
> configuration directory of its own and `colourSeed=#E91E63` the shrunk image throws it at once
> and the unshrunk one opens. The replacement is the release variant with
> `proguard { isEnabled = false }`: the classes as compiled, and the image sizes before B-155 below.

Measured on 2026-10-30 for [B-155](../backlog/B-155-the-desktop-distribution-ships-shrunk-classes.md).
The installed Linux app image at `ca74b97`, built on the Linux box with Ubuntu's `openjdk-25`
25.0.4.1:

| Part | Size |
|---|---|
| the runtime's `modules` file — the linked JDK classes, uncompressed | 55 MB |
| the runtime's `libjvm.so` | 28 MB |
| `libskiko-linux-x64.so` beside the jars — Skia | 29 MB |
| the application's 59 jars | 30 MB (68.7 MB inflated) |
| **the image** | **145 MB** |

Through ProGuard (Compose's release build, 7.8.0, optimisation on, obfuscation off) the jars other
than Skiko's go to about 13 MB, and the same image is **128 MB**. On the runners, Temurin 25.0.5,
`distributions.yml` run 41099212492:

| | Installed image | Installer |
|---|---|---|
| Linux x64 | 134 MB | `.deb` 44 MB |
| macOS aarch64 | 122 MB | `.dmg` 57 MB |
| Windows x64 | 115 MB | `.msi` 49 MB |

The unshrunk image was not measured on the runners, so the before-and-after is the Linux box's
145 → 128 alone; the runners' numbers are the image as it now ships. Neither Skiko nor the runtime is
touched by a shrinker — together they are three quarters of what is left, and the runtime's half is
[B-156](../backlog/B-156-the-desktop-runtime-is-compressed.md)'s.

**Consequence 1 — a JDK without `jmods` is a ProGuard with no library.** Compose names
`<java.home>/jmods/*.jmod` as ProGuard's library, and Temurin 25 is built to link run-time images
without them (JEP 493): `jlink` works, the directory is absent, and ProGuard on all three runners
failed with `can't find superclass or interface java.lang.Object` for every class it read. The two
JDKs it was first tried on, Ubuntu's and JetBrains Runtime, both still ship `jmods`, which is why it
passed there. `:ui:extractJdkClasses` takes the classes out of the JDK's own `modules` image with its
`jimage` when there are no `jmods`, and a generated rules file names them; verified on the Linux box
with a copy of the JDK whose `jmods` was removed (69 modules, no warnings) and on the runners.

**Consequence 2 — the preflight could not have caught a shrinker.** It exits before
`application {}`, so every class only a window reaches — the composables, the renderer, the MCP
server and its serialisation — is outside it. `:ui:checkDownload` starts the packaged launcher and
has its MCP server download a megabyte from `LocalSwarm`; it passed on all three runners and on the
Linux box under WSLg, and fails against a seed that refuses (measured, as the mutation check).

### 1.3h The window's AOT cache: what it buys, and why the installers would refuse it

> **Amended 2026-10-31 ([B-173](../backlog/B-173-the-window-ships-unshrunk-and-without-an-aot-cache.md)).**
> The `.deb`'s and `.dmg`'s caches below were trained on the shrunk classes of §1.3g, which no
> longer ship, and the `.msi`'s could not work at all (its file times move with the installing
> machine's time zone, below). The owner's word was to take the window's cache out with ProGuard:
> no installer carries one, and the measurements stay for whoever weighs it again. The CLI's cache
> (§1.3) is unaffected.

Measured on 2026-10-30 for [B-157](../backlog/B-157-the-desktop-distribution-ships-an-aot-cache.md),
on the Linux box (x64, Ubuntu's `openjdk-25` 25.0.4.1, WSLg display), against the release app image
at `292786f`.

**Training.** `:ui:checkDownload` with `-Pkachok.jvmOptions=-XX:AOTCacheOutput=<file>` — the packaged
window started, a megabyte downloaded through its MCP server, SIGTERM. That run wrote the
*configuration* (57 MB) and no cache: the one-step workflow assembles the cache in a child JVM, and
the image has no `java` to start one, because Compose links it with `--strip-native-commands`. The
second step through the image's own launcher works —
`JAVA_TOOL_OPTIONS="-XX:AOTMode=create -XX:AOTConfiguration=… -XX:AOTCache=…" bin/kachok` printed
`AOTCache creation is complete`, **62.6 MB**, and exited without opening a window.

**What it buys.** `scripts/aot_startup.py`, ten interleaved pairs after a discarded warm-up of each,
from launch to the lock answering `kachok/mcp` — the engine exists, which is after the first
composition:

| | min | median | max |
|---|---|---|---|
| no cache | 924 ms | 1169 ms | 1403 ms |
| the cache | 359 ms | **413 ms** | 826 ms |

Every run with the cache mapped it (one of them read back with `-Xlog:aot`: no warning, no error).
**Two thirds of the start**, against 32–51 % for the CLI in §1.2a2 — a window loads far more classes
before it is useful, and they are what the cache holds.

**Why it does not reach a user as things are.** Compose's package tasks do not package the app image
the cache was trained on: `packageReleaseDeb` copies the jars again into a directory of its own, and
the copies have new modification times (19:10:26 in the `.deb`, 19:10:39 in the image, same names,
same sizes). The cache trained on the image, given to the launcher extracted from the `.deb`:

    [info ][aot] Opened AOT cache /tmp/b157/kachok.aot.
    [warning][aot] This file is not the one used while building the AOT cache: '…/ui-desktop-0.1.0-SNAPSHOT.jar', timestamp has changed
    [error  ][aot] shared class paths mismatch …
    [error  ][aot] Unable to map shared spaces

**Consequence 1 — `Opened AOT cache` is printed before the refusal, so it proves nothing.** The line
B-28's check and `verify_runtime_image.sh` look for is the first line of a *failed* mapping as much
as of a successful one. Filed as [B-163](../backlog/B-163-an-aot-cache-is-opened-before-it-is-refused.md). The
line a mapped cache prints and a refused one does not, read off both logs on 25.0.4.1 (a refused
one gets as far as `Mapped static region #1` before it unmaps them): `Using AOT-linked classes:
true`. Both CLI checks now require it and fail on any `[error` from `aot`; with one jar touched
after training both fail, and the old ones passed (B-163).

**Consequence 2 — a cache in an installer has to be trained on that installer's files.** Not on
the image beside it: after packaging, on what the package will put on the disk, and then put back
into the same package — per format, because each copies differently (the `.deb` by `dpkg-deb`, as
`patchDesktopEntry` already does; the `.dmg` by `hdiutil`; the `.msi` from a cabinet whose times
have a resolution of two seconds). Whether the 750 ms is worth that and 63 MB is B-157's question.

**Shipped for the `.deb`, 2026-10-30, on the owner's choice.** Trained after packaging on the
package's own files and packed back in (`:ui:addAotCacheToDeb`; B-157 has the mechanism), the cache
is accepted by a copy unpacked anywhere else — the VM's path check allows the relocation, `dpkg`
keeps the times. Installed copies of the same build, with and without it, ten interleaved pairs on
the Linux box:

| | min | median | max | installed | `.deb` |
|---|---|---|---|---|---|
| without the cache | 809 ms | 936 ms | 1310 ms | 130 MB | 44.9 MB |
| with it | 347 ms | **388 ms** | 834 ms | **191 MB** | **57.2 MB** |

The cache compresses to about 12 MB in the package. A jar touched after the cache was assembled
fails the build (`timestamp has changed`), which is the check's positive control. The `.dmg` and the
`.msi` are B-171 and B-172.

**The `.dmg`, 2026-10-31.** The same training on the bundle inside a writable copy of the image
(B-171), measured on the mac (aarch64, JetBrains Runtime 25.0.4.1), ten interleaved pairs, the bundle
copied out of the final image with `ditto` against the app image of the same build:

| | min | median | max | installed | `.dmg` |
|---|---|---|---|---|---|
| without the cache | 979 ms | 1010 ms | 1031 ms | 133 MB | 66.9 MB |
| with it | 505 ms | **517 ms** | 537 ms | **198 MB** | **85.1 MB** |

Two things the `.deb` did not have. A converted image is sized to what it holds, so the VM could
not write the cache into it ("Unable to seek to position") until the image was enlarged first. And
the bundle is sealed: jpackage signs it ad hoc, a file added afterwards breaks the seal, so it is
signed again ad hoc and `codesign --verify --deep --strict` is part of the check. The image's zlib
takes the cache to about 18 MB, against the `.deb`'s 12.

**Consequence — a sealed jar and an AOT cache do not mix, and only one platform showed it.** On the
macOS runner (Temurin 25.0.5) the cache mapped and the VM failed at once with
`[error][aot] java.lang.SecurityException: sealing violation: can't seal package com.jetbrains:
already defined`. `jbr-api` is the image's one sealed jar, and the window reaches the JetBrains
Runtime API from its first frame on macOS only, so only there are its classes in the cache — defined
from it before the jar can seal the package. Linux never loads them; the mac's own JetBrains Runtime
carries `com.jetbrains` itself, so the local run passed. The seal is taken out of the shrunk jar
before packaging; afterwards the runner's copied bundle mapped its cache clean (run 41186420766:
a 58 MB cache, the `.dmg` 57 → 75 MB). The B-163 check — no `aot` error, not only the mapped line —
is what caught it: a check on `Using AOT-linked classes: true` alone would have passed.

**The `.msi`, 2026-10-31: the times move with the installer's time zone.** Measured on the Windows
runner (`distributions.yml` run 41187815134) for one jar of the release build:

| | the jar's modification time (UTC) |
|---|---|
| the app image the package was built from | 09:20:00.538 |
| `msiexec /a` and `msiexec /i` with the zone at UTC | 09:20:36 |
| `msiexec /i` and `msiexec /a` with the zone at Tokyo (UTC+9) | **00:20:36** |

The cabinet keeps a time to two seconds — taken when the package was built, not the image's — and
**in local time without a zone**, so a file is installed with that clock reading interpreted in the
installing machine's zone. A cache trained on the runner at UTC matches only a machine that installs
at UTC; every other one gets a silent slow start and 60 MB it cannot use. So the `.deb`'s and the
`.dmg`'s way — train on the package's own files, ship the cache inside — does not carry to the
`.msi` at all, whatever the rebuild. What could: a cache made on the user's machine, after the
installation set the times (B-172 has the options).

### 1.3i The desktop runtime, compressed

Measured on 2026-10-30 for [B-156](../backlog/B-156-the-desktop-runtime-is-compressed.md), on the
Linux box (x64, Ubuntu's `openjdk-25` 25.0.4.1, WSLg), release image at `b618eb0`. The same seven
modules and flags, once as Compose links them and once with `--compress 2` (`zip`, set through the
jlink task's internal `compressionLevel`):

| | `modules` | the image |
|---|---|---|
| as Compose links it | 57.1 MB | 128 MB |
| `--compress 2` | 26.0 MB | **99 MB** |

**What it costs at start: nothing this machine can see.** Fifteen interleaved pairs, launch to the
lock answering `kachok/mcp` (§1.3h's measure), each run in a home of its own:

| | min | median | max |
|---|---|---|---|
| uncompressed | 848 ms | 1145 ms | 1816 ms |
| compressed | 901 ms | 1047 ms | 1856 ms |

The median of the fifteen paired differences is −64 ms, and one start differs from the next by up to
±500 ms on this box, so the honest reading is "not distinguishable from the spread", not "faster".
What would have shown is a cost the size of the start itself; inflating 26 MB of classes on demand
is not that. The CLI took the same trade in §1.3 without a number for it; this is the number, for the
window.

**What it costs in the download: the installers grow.** B-156 expected them to "barely move"; on the
runners (`distributions.yml` run 41108125361, Temurin 25.0.5, against §1.3g's run of the
uncompressed image):

| | Installed | Installer |
|---|---|---|
| Linux x64 | 134 → **105 MB** | `.deb` 44 → **56 MB** |
| macOS aarch64 | 122 → **93 MB** | `.dmg` 57 → **63 MB** |
| Windows x64 | 115 → **86 MB** | `.msi` 49 → **56 MB** |

Every installer compresses its payload, and it compressed the JDK's classes better than `jlink`'s
`zip` does: once the classes are compressed inside `modules`, the installer's own compression has
nothing left to take from them. **Consequence:** this is a trade of 29 MB on the disk for 6–12 MB
more to download, every update included — not a saving with a hidden cost, but two sizes moving
in opposite directions. B-156 asks which one matters.

**Decided on 2026-10-30 by the owner: the download.** The runtime stays as Compose links it; the
change (`f7c5924`, with its guard) is on the B-156 branch for the day the other size matters more.

### 1.3j Conveyor, read against what the packaging already does

Read on 2026-10-30 for [B-158](../backlog/B-158-conveyor-as-the-packager.md), from Conveyor's and
Microsoft's documentation — **not** from an installed build: running Conveyor means downloading it
and accepting its licence, which is the owner's to do. Every row below is therefore what a document
says, with where, and the last column is whether this repository already depends on the behaviour.

| The packaging today | What Conveyor does, per its documentation | Already relied on |
|---|---|---|
| jpackage, one runner per platform | Builds all three from one machine, Windows and macOS included ([overview](https://conveyor.hydraulic.dev/latest/)) | — |
| Whole installer per update | Windows: delta "from anything to anything"; macOS: Sparkle with `.delta` patches; Linux: an apt repository, deltas not mentioned ([updates](https://conveyor.hydraulic.dev/latest/understanding-updates/)) | — |
| `.torrent` association on all three (B-84) | `app.file-associations`; on Linux it appends the `%f` jpackage leaves out, which `patchDesktopEntry` does today ([OS integration](https://conveyor.hydraulic.dev/latest/configs/os-integration/)) | yes |
| A runtime linked from `nativeDistributions.modules`, checked by the preflight (B-78) | Its own `jlink`, modules by `jdeps` (`app.jvm.modules = [ detect ]`), flags through `app.jvm.jlink-flags` ([JVM](https://conveyor.hydraulic.dev/latest/configs/jvm/)) — the module list and the preflight move to it | yes |
| The classes through ProGuard (B-155) | Its Gradle plugin "doesn't yet know about the ProGuard output"; a manual configuration is described ([JVM](https://conveyor.hydraulic.dev/latest/configs/jvm/)) | yes |
| An AOT cache (B-157, a question) | AppCDS "isn't used by Conveyor yet" ([JVM](https://conveyor.hydraulic.dev/latest/configs/jvm/)) | asked |
| A per-user `.msi` | MSIX, plus an `.exe` installer ([Windows](https://conveyor.hydraulic.dev/latest/configs/windows/)); migration from an installed `.msi` is not covered | yes — #27's user has one |
| Autostart: a value under `HKCU\…\Run` written by the client (B-83, `Autostart.kt`) | In a packaged app "all writes under *HKCU* are copied on write to a private per-user, per-app location" ([Microsoft](https://learn.microsoft.com/en-us/windows/msix/desktop/desktop-to-uwp-behind-the-scenes)) — Windows' own `Run` key never sees it | yes |
| `<config>` in `%APPDATA%\kachok`, read by the window *and* a headless `kachok mcp` (B-117, B-136) | New files under `AppData\Roaming` "are redirected to a per-user, per-package private location" ([Microsoft](https://learn.microsoft.com/en-us/windows/msix/desktop/desktop-to-uwp-behind-the-scenes)); an unpackaged `kachok mcp` would not find the window's lock. Conveyor can exclude a directory (`virtualization.excluded-directories`), which turns on the `unvirtualizedResources` capability ([Windows](https://conveyor.hydraulic.dev/latest/configs/windows/)) | yes |
| A desktop shortcut (#27). This row used to say "still missing"; [B-186](../backlog/B-186-the-msi-makes-no-desktop-or-start-menu-shortcut.md) turned on `shortcut` and `menu` in `windows {}`, and `distributions.yml` reads the `.msi`'s Shortcut table for a desktop row and a Start menu row | Not documented; MSIX entries go to the Start menu | asked for |
| Unsigned installers | Self-signed by default. Windows: the download page has the user run a PowerShell script that installs the certificate, which "requires local administrator access"; macOS: a shell script that removes the quarantine flag; notarisation needs an Apple developer account ([keys and certificates](https://conveyor.hydraulic.dev/latest/configs/keys-and-certificates/)) | — |
| — | Free for projects under an OSI-approved licence ([pricing](https://www.hydraulic.software/pricing.html)). **This row used to say the repository has no licence** — `gh repo view` reported none and there was no `LICENSE` file. Since [B-185](../backlog/B-185-the-readme-says-mit-and-the-repository-has-no-licence.md) (2026-11-09) it is MIT, a `LICENSE` file at the root, which is OSI-approved; the free tier's condition is met, and B-158 stays deferred for its other reasons | — |

**Consequence 1 — on Windows it is not the same client in a different box.** The two virtualisation
rules reach two features that work today: autostart, and one engine for the window and the agent.
Both have answers — MSIX's own startup task instead of the `Run` key, an excluded directory for the
configuration — but each is a change to the client and a re-test on Windows, not a packaging switch.

**Consequence 2 — it undoes, or does not take, the two size items.** The runtime would be Conveyor's
`jlink` and not Compose's, the ProGuard output has to be fed to it by hand, and there is no cache to
take. B-155's check that downloads through the packaged window would have to be rebuilt around
Conveyor's output.

**Consequence 3 — nothing here can be adopted before a licence is chosen.** The free tier is for
OSI-licensed projects, and this one is public without a licence.

### 1.3a Sparse files: the mechanism is not interchangeable

Measured on this machine (macOS 27, APFS, JDK 25.0.2, 2026-09-05) by creating a 4 MB file four
ways and reading `du -k` and `stat -f %b`:

| How the file was given its length | Reported size | Allocated |
|---|---|---|
| one byte written at `position = length - 1` | 4 000 000 | **3 908 KB** |
| two 4 KiB blocks written with a hole between them | 4 000 000 | **3 908 KB** |
| `RandomAccessFile.setLength(length)` | 4 000 000 | **0 KB** |
| written out in full with zeros | 4 000 000 | 3 908 KB |

**Consequence 1 — the obvious trick is preallocation.** Extending a file by writing past its end
costs exactly as much as writing the whole file, which is the thing D4's sparse-file decision
exists to avoid. Only `setLength` leaves a hole. `FileSet` therefore sizes every file with
`RandomAccessFile.setLength` before opening its channel, and the class comment says why, because
the two calls look interchangeable and are not.

**Consequence 2 — the JDK cannot tell you this.** There is no portable allocated-block count:
the `unix` attribute view on macOS exposes `size` and not `blocks`, so the test that guards this
shells out to `du`. A check that quietly skipped would be indistinguishable from one that passed.

**Correction to §1.1, Consequence 3.** That paragraph said `SPARSE` "costs nothing and buys
nothing on macOS and Linux, where files are sparse by default". The first half stands — the option
is dropped by `UnixChannelFactory`. The second half was too glib: a file is sparse only if it is
*extended* rather than *written*, and nothing about the platform makes that choice for you.

**Second correction to §1.1, Consequence 3: on Windows the option bought nothing either, for a
different reason** ([B-146](../backlog/B-146-files-are-sparse-on-windows.md)). "It matters on
Windows only" assumed it was applied there. It was not: `WindowsChannelFactory` sets the sparse flag
only for an open that creates the file with `CREATE_NEW` (`if (dwCreationDisposition == CREATE_NEW
&& flags.sparse) DeviceIoControlSetSparse(handle)`, `jdk-25.0.1!/lib/src.zip!/java.base/sun/nio/fs/
WindowsChannelFactory.java`), and `FileSet` passed `SPARSE` to an open with `CREATE` of a file
`setLength` had already made. `fsutil sparse queryflag` on the files of running torrents: not
sparse. An NTFS file sized but not sparse has a valid data length of zero, and a write at offset X
zero-fills up to X inside the write call — measured, 1 872 ms for a 16 KiB write at the end of a
fresh 4 GiB file on an NVMe disk, 6 ms for the same file created `CREATE_NEW` + `SPARSE`; on a USB
disk under three fresh 16–19 GiB torrents, the client wrote 14 MB/s and the disk 99 MB/s for
minutes. The working replacement: a fresh file is created empty with `CREATE_NEW` + `SPARSE`, then
sized. Files created before it stay non-sparse.

### 1.3c `transferTo` against a mapped file, measured

[D5](#d5-seeding-reads-go-through-transferto-first-mmap-is-a-measured-hypothesis-deviation-from-the-brief)
chose `transferTo` over the brief's FFM mmap on an argument about copies. Both readings were
plausible, which is the only reason to measure. A 256 MB file, five peers on loopback pulling flat
out, 16 KiB spans at random positions, one virtual thread per connection; three runs of eight
seconds each, macOS/aarch64, JDK 25.0.2, 2026-09-05 (`./gradlew :engine:uploadPathBench`):

| Read path | Throughput | CPU per GB served | Peak platform threads |
|---|---|---|---|
| **`transferTo`** | **3157–3298 MB/s** | **1.84–1.92 s** | 17 |
| `mmap` + `write(segment.asByteBuffer())` | 2603–2870 MB/s | 2.10–2.30 s | 17 |

The ranges do not overlap on either column, which is what makes this a result rather than an
impression. Five peers because that is the operating point the choker defines — four regular slots
and one optimistic (§1.5) — not because more would not fit.

**Consequence 1 — D5 stands, and now for a measured reason.** `transferTo` moves about 15 % more
data for about 15 % less CPU. The copy-count argument said the two paths should be *equal*; they
are not, and the difference goes the way the argument's conclusion did rather than the way its
reasoning implied. What the mapping costs is the `asByteBuffer()` view and the page faults behind
it, neither of which appears in a count of copies.

**Consequence 2 — the carrier price D5 warned about is not visible at the operating point.**
`transferTo` is compensated file I/O (§1.1), so a seeding storm should cost carriers; `mmap` +
`write` is a memory access and a socket write, which should not. At five peers both peaked at 17
platform threads. Whatever the compensation costs, it is not what separates these two paths here.

**A hazard found while measuring.** Above about ten concurrent peers the harness could no longer
stop itself: after the run flag was cleared and every socket closed, its threads were still alive
two seconds later, and `FileChannel.close()` then blocked indefinitely in
`NativeThreadSet.signalAndWait`. The guess written here first — that closing a `SocketChannel` does
not end a blocking write on it — was **wrong**, and §1.3d has the measurement that says so: a plain
blocked write ends five different ways. It is `transferTo` specifically, and the numbers above are
from five peers where it does not arise.

**Not covered.** A file larger than the page cache. Both numbers above are cache-to-socket, which
is the case a seeding client usually has and the favourable one for both paths; a cold file would
be a different measurement and is not this one. Nor is the mapping's other use — scanning a
multi-gigabyte file to hash it at start-up — which is what mmap uniquely buys and remains
[B-24](../backlog/B-24-startup-verification-of-existing-data.md)'s question rather than this one.

### 1.3d What ends a write that is already blocked

[B-44](../backlog/B-44-does-closing-a-peer-end-a-write-in-flight.md), from the hazard §1.3c ran
into. Eight virtual threads are blocked writing to a socket whose far end accepted and never reads;
each row then tries one way of stopping them and counts how many came back within five seconds.
`./gradlew :engine:blockedWriteProbe`, run on macOS 27/aarch64 (JDK 25.0.2) and in a Linux
container (JDK 25.0.4), 2026-09-05:

| What was tried | macOS | Linux |
|---|---|---|
| `SocketChannel.close()` from another thread | **8 of 8** | **8 of 8** |
| `SocketChannel.shutdownOutput()` | 8 of 8 | 8 of 8 |
| `Thread.interrupt()` on the writer | 8 of 8 | 8 of 8 |
| `Socket.close()` / `shutdownOutput()` | 8 of 8 | 8 of 8 |
| `FileChannel.transferTo`, then close the socket | **0 of 8** | **0 of 8** |
| `FileChannel.transferTo`, then `shutdownOutput` | **8 of 8** | **8 of 8** |
| `FileChannel.transferTo`, then interrupt the writer | 0 of 8 — *the interrupt never returned* | 0 of 8 — *the interrupt never returned* |
| `FileChannel.transferTo`, then close the file | 0 of 8 — *the close never returned* | 0 of 8 — *the close never returned* |

**Consequence 1 — the hypothesis in §1.3c was wrong, and in an instructive direction.** A plain
blocked `write` ends every way there is. What does not end is a thread inside
`FileChannel.transferTo(position, count, socket)`: it is waiting on the *socket* while registered
on the *file* channel, and closing the socket signals nobody. The symptom was "closing does not
work"; the mechanism is one thread and two channels.

**Consequence 2 — two of the obvious remedies are worse than doing nothing.** Closing the file
channel signals the thread and then waits for it to leave, which it never does, so the closer hangs
too. `Thread.interrupt()` reaches `AbstractInterruptibleChannel.postInterrupt`, which closes the
channel, which waits — so *the interrupting thread* hangs. Both were found by a probe that hung
itself before it hung on purpose.

**Consequence 3 — `shutdownOutput` is the answer, and it is the same on both kernels.** So this is
not a platform quirk to be avoided by shipping elsewhere; it is how `transferTo` behaves.
`SocketPeerConnection.close` now shuts the output down before closing, and
`BlockedTransferTest` keeps both halves of the row: that `close` alone is not enough, and that
`shutdownOutput` is. A peer that stops reading mid-block would otherwise hold a coroutine for as
long as TCP takes to give up, and the `FileSet.close()` at the end of a download would never
return.

### 1.4 Kotlin, coroutines and the build

Verified against Maven Central (`repo1.maven.org/maven2/<group>/<artifact>/maven-metadata.xml`),
the Kotlin release notes at `kotlinlang.org/docs/whatsnew*.html`, the coroutines `CHANGES.md` in
`Kotlin/kotlinx.coroutines`, and the shared build conventions this portfolio publishes
(`ru.workinprogress.sborka`, source at `github.com/youndie/sborka`).

| Fact | Where verified |
|---|---|
| Kotlin **2.4.10** is the current stable release; 2.4.20 is at RC3 (planned September 2026) | Maven Central `kotlin-stdlib` metadata; `kotlinlang.org/docs/releases.html` |
| Java 25 bytecode since Kotlin 2.3.0; Java 26 since 2.4.0 | *What's new in Kotlin 2.3.0 → Kotlin/JVM*; *2.4.0 → Support for Java 26* |
| `-Xjvm-default` is **deprecated**; the stable option is `-jvm-default` with `enable` / `no-compatibility` / `disable` (Kotlin 2.2.0) | *What's new in Kotlin 2.2.0 → Changes to default method generation*; `compiler-reference.html`, `-jvm-default mode` |
| Guard conditions in `when` are Stable since 2.2.0 | *What's new in Kotlin 2.2.0 → Stable features* |
| `-Xwhen-expressions=indy` compiles a `when` over a sealed hierarchy to one `invokedynamic` type switch, JVM target 21+ (Kotlin 2.2.20) | *What's new in Kotlin 2.2.20* |
| `-Xno-param-assertions` / `-Xno-call-assertions` are **not** in the documented compiler reference; the compiler accepts them | `compiler-reference.html` has no entry; accepted by `kotlinc` 2.4.10 in this repository's release build (`./gradlew build -Pkachok.release`) |
| kotlinx.coroutines **1.11.0** is current; its changelog has **no** virtual-thread dispatcher — `Executor.asCoroutineDispatcher()` is the mechanism | Maven Central metadata; `CHANGES.md` (the only "virtual" entries concern virtual *time* in tests) |
| Compose Multiplatform 1.12.0 is current (phase 2) | Maven Central `compose-gradle-plugin` metadata; the shared catalog pins the same |
| Gradle 9.7.1 is current and runs on JDK 25 | `services.gradle.org/versions/current`; `docs.gradle.org/current/userguide/compatibility.html` lists 25 |
| The shared conventions (`ru.workinprogress.sborka`) are at 0.2.0.29 on a **publicly readable** snapshot repository; the `wip` catalog they carry pins coroutines 1.11.0, serialization 1.11.0, ktor 3.5.2, compose 1.12.0, koin 4.2.2, junit 6.1.3 | `reposilite.kotlin.website/snapshots/ru/workinprogress/sborka/settings/maven-metadata.xml`; `youndie/sborka@efafdb6c664725f0c1050f253402b2db8c7453d7!/catalog/sborka.versions.toml` |
| This repository's skeleton — `:engine` (multiplatform, `jvm()` only) and `:cli` — **builds, lints and tests green** on JDK 25 with Kotlin 2.4.10, Gradle 9.7.1, sborka 0.2.0.29, `-jvm-default=no-compatibility`, and with the release flags | `./gradlew build` and `./gradlew build -Pkachok.release` in this repository, 2026-09-05 |

**Consequence 1.** The brief's `-Xjvm-default=all` becomes `jvmDefault = NO_COMPATIBILITY` in
`engine/build.gradle.kts` — same effect, the supported spelling.

**Consequence 2.** "Compiles to `tableswitch`" is true of a `when` over integer constants, which is
what a peer-wire message id is; it is not true of guard conditions, which compile to branches. The
codec dispatches on the id byte with a constant `when`; guards are for readability elsewhere and
carry no performance claim. Whether the compiled codec really is a `tableswitch` was
checked with `javap` — see §1.4a. **Confirmed.**

**Consequence 3.** The engine's coroutine dispatcher is
`Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()`, and every other dispatcher
in the engine is a `limitedParallelism` view of it — [D1](#d1-one-virtual-thread-dispatcher-blocking-io-inside-it-coroutines-above-it).

### 1.4a The codec's dispatch, as `javap` sees it

`javap -c` on `PeerWire` compiled by Kotlin 2.4.10 for JVM 25
([B-31](../backlog/B-31-verify-codec-dispatch-is-a-tableswitch.md), 2026-09-05):

| Dispatch | Shape |
|---|---|
| `decode`, a `when` over the message id byte | **`tableswitch { // 0 to 20 }`**, 21 entries, one jump |
| `encode`, a `when` over the sealed `Message` hierarchy | 16 `instanceof` / `Intrinsics.areEqual` tests, **no switch** |

```
 58: iload         6
 60: tableswitch   { // 0 to 20
                0: 160
                1: 190
                …
               20: 697
          default: 743
     }
```

**Consequence 1 — the brief's claim is true, of the half it is true of.** The id dispatch is one
jump table; the ids BEP 3, BEP 6 and BEP 10 assign happen to be dense enough over 0–20 that the
compiler chooses `tableswitch` over `lookupswitch`, with the gaps (9–12, 18–19) falling to the same
`default` as an unknown id. An extension that assigned a far-away id would flip that to a
`lookupswitch` — a hash lookup rather than an index — which is a fact worth knowing before adding
one, and not a reason to avoid it.

**Consequence 2 — the encoder is not a switch and does not need to be.** A `when` over a sealed
hierarchy is a chain of type tests; Kotlin 2.2.20 can compile one to an `invokedynamic` type switch
with `-Xwhen-expressions=indy`, which this project does not enable. It is on the *send* path, once
per message, against a decode path that runs once per frame received — and the sixteen tests are
ordered with the common cases first by the order of the `when` itself.

### 1.5 The protocol, from the specifications

Verified against the BEP texts at `www.bittorrent.org/beps/bep_<nnnn>.html`. Every number a
feature document quotes comes from here.

| Fact | Where verified |
|---|---|
| Requests are for `2^14` (16 KiB) blocks; "all current implementations … close connections which request an amount greater than that" | BEP 3, *peer messages*, `request` (amended 11-Oct-2013) |
| Handshake: one byte `19`, the string `BitTorrent protocol`, eight reserved bytes, the 20-byte info hash, the 20-byte peer id | BEP 3, *peer protocol* |
| Message ids: `0` choke, `1` unchoke, `2` interested, `3` not interested, `4` have, `5` bitfield, `6` request, `7` piece, `8` cancel; a zero-length message is a keep-alive, sent "once every two minutes" | BEP 3, *peer messages* |
| `bitfield` is only ever the first message; high bit first; spare bits zero | BEP 3 |
| Connections start choked and not interested; requests are pipelined; on choke, queued requests are dropped | BEP 3 |
| The reference choking algorithm: re-evaluate every ten seconds, unchoke the four best interested downloaders, one optimistic unchoke rotating every thirty seconds; a seed ranks by upload rate | BEP 3, *choking and optimistic unchoking* |
| Tracker request keys `info_hash`, `peer_id`, `ip`, `port`, `uploaded`, `downloaded`, `left`, `event` (`started` / `completed` / `stopped`); response `interval` + `peers`, or `failure reason` | BEP 3, *trackers* |
| Listening port convention: 6881, then 6882 … give up after 6889 | BEP 3, *trackers*, `port` |
| Trackers may return `peers` as a packed string of 6 bytes per peer (4 ip + 2 port), requested with `compact=1` | BEP 23 |
| The extension protocol is advertised by `reserved[5] & 0x10`; extended messages use id `20` | BEP 10 |
| The fast extension is advertised by `reserved[7] |= 0x04` and adds Have All / Have None, Reject Request, Suggest, Allowed Fast | BEP 6 |
| Metadata over the wire (`ut_metadata`) moves in 16 KiB (16384-byte) blocks | BEP 9 |
| UDP trackers use a `connect` / `announce` handshake with a `connection_id` | BEP 15 |
| BEP 15's connect is 16 bytes (magic `0x41727101980`, action, transaction) and its announce is 98, with the action at offset 8 and the transaction id at 12 in both | BEP 15, *connect* and *announce* |
| BEP 15 numbers events `none` 0, `completed` 1, `started` 2, `stopped` 3 — not the order BEP 3 lists the words in | BEP 15, *announce* |
| A connection id is valid for one minute; a reply whose transaction id does not match is to be ignored | BEP 15, *time outs* |
| The retransmit schedule is 15 · 2ⁿ seconds for n = 0…8, so 64 minutes before giving up | BEP 15, *time outs* |
| DHT is a UDP protocol (KRPC) | BEP 5 |
| KRPC has three shapes — `y` of `q`, `r` or `e` — and the transaction id `t` is the asker's, echoed verbatim | BEP 5, *KRPC protocol* |
| `nodes` is 26 bytes per node (20-byte id + compact address); `values` is a **list of strings**, one peer each — not one string of many, which is what BEP 23's `peers` is | BEP 5, *find_node* and *get_peers* |
| `announce_peer` carries a `token` from a previous `get_peers` to the same node; `implied_port` non-zero tells the node to use the datagram's source port instead of the `port` argument | BEP 5, *announce_peer* |
| A node becomes questionable after 15 idle minutes and bad after failing to answer "multiple" queries; `k` is 8 | BEP 5, *routing table* |
| A private torrent uses no DHT, no PEX and no local discovery | BEP 27 |
| v2 torrents use SHA-256, a `piece layers` dictionary and 16 KiB leaf blocks; the request limit is the same `2^14` | BEP 52 |
| Peer id convention `-XX0000-` (Azureus style) | BEP 20 |

**Consequence 1.** The block size is not a tunable. 16 KiB is what the swarm will accept; a buffer
pool sized to one block is a buffer pool sized to the protocol.

**Consequence 1a.** The extension protocol is a *request*, not an announcement. A peer sends its
`m` dictionary only to a client whose reserved bit asked for it, so a client that does not
advertise `reserved[5] & 0x10` never learns any peer's extension ids — and the ids are what PEX and
metadata exchange are addressed with. Advertising the bit is therefore the whole of
[B-10](../backlog/B-10-extension-protocol-handshake.md)'s value, and an empty `m` in reply costs
nothing.

**Consequence 2.** The protocol has three timers with three periods — 10 s choke, 30 s optimistic,
120 s keep-alive — and all three are per *session*, not per peer, which is why one timer coroutine
suffices ([D1](#d1-one-virtual-thread-dispatcher-blocking-io-inside-it-coroutines-above-it)).

**Consequence 3.** v1 and v2 share the 16 KiB block and the request shape but not the hash function
or the piece verification; phase 1 is v1, and the seam is the hasher —
[Open question 3](#3-risks-and-open-questions).

### 1.5a BEP 15 against a tracker this project did not write

The fake tracker in `engine/src/jvmTest/.../FakeUdpTracker.kt` and the client that talks to it were
written in the same hour from the same reading of BEP 15, so they agree by construction and a
mistake shared by both is invisible. One announce to a real tracker is the independent
implementation ([B-32](../backlog/B-32-udp-tracker.md), 2026-09-05, the Debian 13.6.0 netinst info
hash):

| Tracker | Answer |
|---|---|
| `udp://tracker.opentrackr.org:1337/announce` | `interval` 3 473, 60 seeders, 43 leechers, **10 peers** for `numwant=10`, first `114.224.221.212:20005` |
| `udp://bttracker.debian.org:6969/announce` | `action = 3`, "torrent not found" |

**Consequence 1 — the layout is right where a fake cannot vouch for it.** Ten peers back for a
`numwant` of ten means offset 92 is the field BEP 15 says it is; plausible seeder and leecher counts
mean 12 and 16 are theirs; decodable addresses mean the reply's peers are six bytes each from offset
20. A tracker that disagreed with any of that would have answered nothing, and nothing is what a
dropped datagram also looks like.

**Consequence 2 — Debian's UDP port is not Debian's HTTP tracker.** The same info hash that
downloads over `http://bttracker.debian.org:6969/announce` (§1.2b) is "not found" on the UDP port of
the same host and port number. This is a fact about that tracker's whitelist, not about the client:
the refusal came back with a matching transaction id and BEP 15's error action, so the exchange
worked and the answer was no. It is also why a torrent's announce list is walked in order rather
than trusted at its first entry.

*The probe itself was a temporary test and was deleted; redoing it is twenty lines against
`UdpTrackerClient` and any torrent file.*

### 1.6 The DHT's two shapes of compact data

BEP 5 uses two packed formats that look alike and are not, and both sit next to BEP 23's, which is
a third. Written down because the tracker code was in this repository first and sets the wrong
expectation:

| Field | Shape |
|---|---|
| the tracker's `peers` (BEP 23) | **one** string, six bytes per peer |
| the DHT's `values` (BEP 5) | a **list** of strings, one peer each |
| the DHT's `nodes` (BEP 5) | **one** string, twenty-six bytes per node — id then address |

**Consequence.** A reader written from the tracker's shape decodes `values` as one long string and
finds nothing, or worse finds peers whose addresses are made of two other peers' halves. The three
share only `CompactPeers`, which is the six bytes and nothing above them.

### 1.7 What a phone would connect to, read before anything is built

*Read on 2026-12-23 at `f118a2e`, for the phone remote ([D17](#d17-a-phone-is-a-client-of-wire-and-the-socket-moves-to-control)
to D20). Nothing in this section is built; it is what the code does today and what that means for a
client that is not on this machine. The socket was `:cli`'s when this was read and is `:control`'s since
[B-196](../backlog/B-196-the-socket-and-its-backend-move-to-control.md), which moved it and changed nothing below.*

| Fact | Where verified |
|---|---|
| The only socket that speaks `:wire` is `kachok serve`'s. The window opens none | `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/`; no reference to it from `ui/` |
| It is bound to the loopback address in the constructor, with a queue of 8 | `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocketServer.kt` |
| A connection is sent the whole state the moment it is accepted, before it has said anything | `Backend.connected`, `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt` |
| One coroutine sends every client its snapshot in turn, with a blocking write each | `Backend.start`, the same file |
| A connection has a thread of its own, no read timeout, no ping, no limit on how many there are, and no limit on the sum of a fragmented message | `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocketServer.kt` |
| A frame may claim up to 16 MiB, and the array is allocated on the claim | `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocket.kt` |
| `addMagnet` is in the contract and the backend refuses it always: fetching one "does not do that yet" | `Backend`, the same file; `Request.AddMagnet` in `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` |
| The MCP server does fetch a magnet, with the engine's `fetchMetainfo` | `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpServer.kt` |
| A magnet the window is fetching is the window's own row and not in the `TorrentSet`, so no snapshot has it | `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/ClientModel.kt` |
| What the socket's requests change is told to nobody: `Backend` has no counterpart of the `McpKeeper` an agent's changes go through | `Backend`; `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpKeeper.kt` |
| The socket's remove-with-data deletes the files and leaves the folders; the window and MCP remove the folders too (B-191) | `Backend`; [B-191](../backlog/B-191-remove-with-data-leaves-the-torrents-empty-folder.md) |
| `serve` does not take the single-instance lock, does not open the torrent list and does not read `limits.properties` | `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/Serve.kt` |
| `Snapshot.sequence` starts from one with each `Backend`, and grows on a connect as well as on a tick | `Backend` |
| A refusal is a request's name and a sentence; there is no reason a program can branch on. *There is since [B-197](../backlog/B-197-wire-pair-hello-and-why-a-refusal.md)* | `Reply.Refused`, `Protocol.kt` |
| The set's own words for a duplicate are `this set already has <name>` | `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/runtime/TorrentSet.kt` |
| The settings are one scrolling screen of sections, not pages, drawn through whichever kit is chosen — two of them, one with light skins | `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/Settings.kt`, `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/theme/Kit.kt` |
| `ui`'s `theme` package imports nothing of the engine; it does import oldge-ui and MaterialKolor | `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/theme/` |
| The client maps its peer port on the router through NAT-PMP and UPnP | `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/nat/PortMapper.kt` |

And outside this repository, read the same day:

| Fact | Where verified |
|---|---|
| An app that targets API 28 or higher may not open cleartext connections unless its network security configuration permits it, for a named domain or, in `base-config`, for all | developer.android.com, "Network security configuration" |
| **An app that targets API 37 or higher may not open a TCP connection to a local address without the runtime permission `ACCESS_LOCAL_NETWORK`; refused, the connection typically times out rather than failing.** Below 37 the permission is implied by `INTERNET` | developer.android.com, "Local network permission" |
| `10.0.2.2` inside the Android emulator is the host's *loopback* interface | developer.android.com, "Emulator network address space" |
| Ktor's OkHttp, CIO and Darwin client engines support WebSockets; its Android engine does not | ktor.io, "Client engines", Limitations |
| Compose Multiplatform 1.13.0's Android artefacts ask for AGP 9.1 or newer and `compileSdk` 37.1 | `youndie/sborka@c04ba8c1819b3ec95e78a0305cabad0fa1067c0d!/catalog/sborka.versions.toml`, the comment above `composeMultiplatform` |

**Consequences:**

- Moving the bind address is the smallest part of the work. Everything `serve` does before a client
  has spoken — the snapshot, the thread, the sixteen megabytes — is done today for programs already
  on this machine, and would be done for anybody on the network. All of it has to move behind the
  first valid message.
- One client that stops reading stops the snapshots of every other, because one coroutine writes to
  them in turn. On loopback that client does not exist; a phone that goes to sleep is exactly it.
- A phone may not order snapshots by `Snapshot.sequence` across connections: after the backend
  restarts the numbers start again, and "drop what is older" would drop everything.
- A window with a socket on it must tell a keeper what the socket changed, or a torrent added from a
  phone is gone at the next restart — the defect B-133 fixed for agents.
- An emulator that reaches the backend at `10.0.2.2` arrives over loopback, where no token is asked
  for. An acceptance run that way proves nothing about the door.
- A denied permission on the phone and a computer that is switched off look the same to a socket. The
  app has to ask the system which one it is.

### 1.8 µTP: what the specification, two implementations and this JDK say, and what a swarm answers

*Read and measured on 2026-12-25 by [B-261](../backlog/B-261-what-utp-would-reach.md), for
[D23](#d23-µtp-stays-unbuilt-its-refusal-does-not-and-this-is-its-shape-if-it-is-built). The BEPs are read in
`bittorrent/bittorrent.org@7b7b41f`; the rest names its commit where it is quoted. The raw runs are in
`docs/research/measurements-2026-12-25/raw/`; no address of any peer is in them.*

**What is read:**

| Fact | Where verified |
|---|---|
| A packet is a 20-byte header — type and version, extension, connection id, two microsecond clocks, window in bytes, `seq_nr`, `ack_nr` — and its payload. Sequence numbers count packets, so a lost packet is sent again as it was and never re-cut | BEP 29, *header format*, *overview* |
| Loss halves the window; the delay target is 100 ms over the lowest delay of the last two minutes; `timeout = max(rtt + 4 × var, 500 ms)` | BEP 29, *congestion control*, *packet loss*, *timeouts* |
| **The text and the implementations disagree in three places.** It says the window shrinks when `off_target` is above zero, and its own formula says the opposite, which is what libutp does. It starts `seq_nr` at 1; both implementations start at random, and libutp keeps the 1 in a comment about compatibility with 1.8.1. The floor of the timeout is 500 ms in the text and in libtorrent's settings, 1 000 in libutp | `bittorrent/libutp@2b364cbb0650bdab64a5de2abb4518f9f228ec44!/utp_internal.cpp:1652-1689`, and `:1380` and the comment in `utp_connect` of the same file; `arvidn/libtorrent@a9acf0e678eb6f292cb6bad57e899ef9c5232a5e!/src/settings_pack.cpp:319` |
| **And in a fourth that breaks a connection.** The diagram has the accepting side send its `ST_STATE` with `seq_nr++`, so its first data would be one further on. Both implementations take the number in that `ST_STATE` as the number of the first *data* packet: `ack_nr = seq_nr - 1` | `bittorrent/libutp@2b364cbb0650bdab64a5de2abb4518f9f228ec44!/utp_internal.cpp:1874`; `arvidn/libtorrent@a9acf0e678eb6f292cb6bad57e899ef9c5232a5e!/src/utp_stream.cpp:2992-2996` |
| µTP, KRPC and the UDP tracker share one socket and are told apart by the first byte: `0x01` to `0x41` ending in 1, `d`, and 0 | `transmission/transmission@4c99ee734cd91797f003b66efc371c7e5915ece2!/libtransmission/tr-udp.cc:118-124`; `arvidn/libtorrent@a9acf0e678eb6f292cb6bad57e899ef9c5232a5e!/src/session_impl.cpp:3078-3096` |
| **libtorrent assumes every peer has µTP and dials it first**; TCP comes after µTP failed, and that peer is then remembered as having none. Transmission falls back the same way | `arvidn/libtorrent@a9acf0e678eb6f292cb6bad57e899ef9c5232a5e!/src/torrent_peer.cpp:158`, `arvidn/libtorrent@a9acf0e678eb6f292cb6bad57e899ef9c5232a5e!/src/torrent.cpp:8441-8447`, `arvidn/libtorrent@a9acf0e678eb6f292cb6bad57e899ef9c5232a5e!/src/peer_connection.cpp:4376-4403`; `transmission/transmission@4c99ee734cd91797f003b66efc371c7e5915ece2!/libtransmission/handshake.cc:660-684` |
| Hole punching (BEP 55) is one message through a peer connected to both ends, then µTP from both sides at once. libtorrent tries it when TCP has failed and PEX flagged the address `0x08`; Transmission has had it since 2026-08-23 | BEP 55; `arvidn/libtorrent@a9acf0e678eb6f292cb6bad57e899ef9c5232a5e!/src/peer_connection.cpp:4412-4424`, `arvidn/libtorrent@a9acf0e678eb6f292cb6bad57e899ef9c5232a5e!/include/libtorrent/pex_flags.hpp`; the history of `bep55-holepunch.h` |
| `DatagramChannel.receive` into a direct buffer copies nothing in the JVM, parks a virtual thread, and keeps only the **last** sender's address: the next datagram from somebody else builds a new `InetSocketAddress` | `jdk-25.0.4.1!/lib/src.zip!/java.base/sun/nio/ch/DatagramChannelImpl.java`, `receive`, `sourceSocketAddress` |
| The JDK sends one datagram a call: no `sendmmsg`, no segmentation offload. "Do not fragment" exists as `IP_DONTFRAGMENT` in the module `jdk.net`, which the run-time image does not carry | `DatagramChannelImpl.sendFromNativeBuffer`; `jdk-25.0.4.1!/lib/src.zip!/jdk.net/jdk/net/ExtendedSocketOptions.java:226`; `kachokModules` in `cli/build.gradle.kts` |
| On the JVM there is `utp4j`, which calls itself experimental, last pushed in March 2024 | `Tribler/utp4j` |

**What a swarm answers.** `scripts/utp_reach.py` asks the DHT for a torrent's peers and tries each
address over TCP and over µTP at the same moment, to the same depth: the connection opens and nothing
is said over it. *Gain* is the peers only µTP reached over the peers TCP reached. One host, a home line
behind a NAT, within half an hour: the rows can be compared.

| Swarm | Run | Addresses | TCP | µTP | Only µTP | Gain | TCP timed out | …and answered µTP |
|---|---|---|---|---|---|---|---|---|
| Ubuntu 26.04.1 desktop | 1 † | 1 534 | 337 | 195 | 27 | 8.0 % | 888 | 20 (2.3 %) |
| | 2 | 727 | 194 | 113 | 21 | 10.8 % | 421 | 18 (4.3 %) |
| | 3 | 889 | 264 | 179 | 24 | 9.1 % | 541 | 20 (3.7 %) |
| Debian 13.8.0 netinst | 1 † | 730 | 324 | 112 | 11 | 3.4 % | 348 | 9 (2.6 %) |
| | 2 | 740 | 329 | 110 | 13 | 4.0 % | 356 | 10 (2.8 %) |
| | 3 | 680 | 315 | 102 | 12 | 3.8 % | 312 | 8 (2.6 %) |

† Counted by a rule that missed a peer which accepts and at once hangs up. The control found it, the
rule was widened, and no threshold moved; the item says how.

**Who could be hole-punched**, in the third run of each: addresses a held peer lists over PEX with the
holepunch flag, that answer neither transport.

| Swarm | Peers held 75 s | Handshaked | Offer `ut_holepunch` | Punchable | Over the peers TCP reached |
|---|---|---|---|---|---|
| Ubuntu | 264 | 160 | 150 | 27 | 10.2 % |
| Debian | 300 | 115 | 91 | 2 | 0.7 % |

It is a rough number in both directions: a listed address may have left or have a NAT that cannot be
punched, and a client that stays connected for hours hears far more PEX than seventy-five seconds of it.

**What our silence costs a peer that dials us.** libtorrent 2.1.3 dials a TCP listener over loopback
whose UDP port of the same number is in one of three states; the time is from `connect_peer` to
`accept`, the median of five interleaved rounds (`scripts/utp_refusal.py`).

| The UDP port | libtorrent as it ships | with its outgoing µTP off |
|---|---|---|
| closed: the DHT off | 4.50 s | 1.09 s |
| open and silent: the DHT on, since B-143 | 4.50 s | 1.01 s |
| answers the SYN with `ST_RESET` | **1.50 s** | 0.51 s |

The right-hand column is the control. It should be flat, and it is only within libtorrent's own timer:
single rounds are anywhere from 0.07 to 1.1 s in every arm. The three seconds are outside that, and the
rounds of the last two rows do not overlap in the left column (4.50–5.06 against 1.07–2.02).

**What the JVM does with it.** `./gradlew :engine:datagramProbe` on the Linux build machine, 1 400-byte
datagrams over loopback, one virtual thread, three counted rounds of three seconds:

| Arm | MB/s, the slowest round | Allocated for each datagram |
|---|---|---|
| receive, `DatagramChannel`, one peer | 107 | 13 B |
| receive, `DatagramChannel`, 64 peers in turn | 156 | **130 B** |
| receive, `DatagramSocket`, 64 peers in turn: what the DHT does today | 115 | 170 B |
| send, one peer | 95 | 2 B |
| send, 64 peers in turn | 231 | 1 B |

The rates are floors: the other side shares the machine and is as likely to be the limit, which is why
sixty-four peers come out faster than one. No packet was parsed, acknowledged or timed.

**Consequence 1 — both sentences this project had about reach were wrong.** D14 said µTP does not cross
a NAT. It does for a few: a client whose DHT and µTP share a port keeps the port's mapping open by
itself, and 2.3 to 4.3 % of the addresses that let a TCP dial time out answered µTP in the same ten
seconds. The README said 65 % of dials time out because only µTP would reach those peers. It would
reach about one in thirty of them.

**Consequence 2 — the absence has a price nobody had looked for, and it is paid by the peers that dial
us.** B-103 saw it in passing, "small, and real". It is three seconds on every first connection from the
most common library there is. A silent port is not cheaper than a closed one, so B-143 did not make it worse.

**Consequence 3 — the socket is not the bottleneck; the rule about allocation is the casualty.** At the
20 MB/s of D16 a swarm is about 15 000 datagrams a second and so about 2 MB/s of short-lived addresses.
That is harmless to this heap (§1.2d) and it is still not "the hot path allocates nothing".

---

## 2. Decisions

### D1. One virtual-thread dispatcher; blocking I/O inside it, coroutines above it

Brief: virtual threads for I/O, coroutines on top for orchestration, a `limitedParallelism(cores)`
dispatcher for hashing, one timer coroutine per session.
Decision: exactly that, with one clarification the brief leaves open — **there is one root
dispatcher**, built from `Executors.newVirtualThreadPerTaskExecutor()`, and every other dispatcher
the engine uses is a `limitedParallelism` view of it. No `Dispatchers.IO`, no `Dispatchers.Default`
in engine code.

Why:

- a coroutine that suspends on a `Channel` and resumes is resumed on *some* virtual thread of the
  executor; a blocking socket read inside it parks that virtual thread (§1.1). Both halves of the
  brief live on the same threads, and there is no hand-off between a "coroutine pool" and an "I/O
  pool" to get wrong;
- `limitedParallelism(cores)` on top of the same executor is enough to keep hashing from taking
  every carrier, and it costs one line;
- the price: CPU-bound hashing shares carriers with socket-parking peers. Parked peers hold no
  carrier, so the practical contention is hashing versus the writer and the timer — measured in M7
  with JFR before anyone tunes it.

Per-peer structure: one coroutine per peer owns the connection; its *reader* is a blocking loop
(read length prefix, read message, dispatch); its *writer* drains a `Channel<Outgoing>`. The
session owns the timer, the picker, the choker and the tracker announcer as coroutines under one
`SupervisorJob`; cancelling the session cancels every peer.

**Correction found while implementing M2** (B-07): this paragraph used to say the reader "never
suspends". It cannot. Reading an incoming block means taking a buffer from the pool, and that call
suspends when every buffer is out — which is not an oversight but the back-pressure of D3, the only
flow control the download path has. The reader therefore has exactly one suspension point, at the
one place where waiting is the correct behaviour; everything else in the loop blocks. See the
knock-on correction in D2.

**Second correction: two suspension points, and the second one holds a buffer**
([B-147](../backlog/B-147-a-closed-connection-keeps-its-buffers.md)). "Exactly one" was not true
either: handing the event to the session is `incoming.send` on a queue of 64, and it suspends
whenever the session is behind — which it is for as long as the writer waits on the disk. A block
waits there in its pooled buffer, and a connection closed at that moment cancelled the send and
kept the buffer: a closed or cancelled `Channel.send` does not hand its element to anybody. The
same was true of the events a session left unread when its loop for a peer ended on an exception.
Neither is visible as a failure — the pool works until its last buffer, and then every reader waits
in `acquire`, no socket is read, and every torrent of the process stands at 0 B/s with peers
connected and requests out. Seen on Windows after a night of writer stalls (B-146): nine torrents,
seven hours, 96 requests out on one of them, the D: disk idle and six of 39 readers in a socket
read — the rest suspended. The working replacement: the incoming queue releases an undelivered
block itself (`onUndeliveredElement`), and the session drains what it did not read when a
connection's loop ends.

### D2. `ScopedValue` is allowed in the blocking loops only *(deviation from the brief)*

Brief: `ScopedValue` instead of `ThreadLocal` for the session context.
Decision: session context travels as a `CoroutineContext.Element` in coroutine code. `ScopedValue`
may be used **inside a blocking loop that never suspends** — the per-peer reader — and nowhere
else. Whether it is used at all is decided in M2; the default is "not".

Why:

- a scoped value is bound to a *thread* for the dynamic extent of `run` (JEP 506, §1.1). A
  coroutine suspends on one virtual thread and resumes on another one the executor creates; the
  binding does not follow it. Reading a `ScopedValue` after a suspension point is either unbound or
  another coroutine's value — the exact class of bug thread-locals have under coroutines, with
  better-looking syntax;
- `CoroutineContext` is the mechanism the coroutine runtime already propagates through `launch`,
  `withContext` and `Channel` hand-offs; it is the same idea with the right scope;
- the price: two mechanisms if `ScopedValue` is used in the reader loop. The reader loop is one
  function, and the rule "no `ScopedValue.get()` after a suspension" is checkable by reading it.

**Correction found while implementing M2** (B-07): there is no such loop, so there is no price and
no second mechanism. The reader suspends when it takes a pool buffer (see D1's correction), which
means a `ScopedValue` binding does not survive it there either. `ScopedValue` is therefore not used
anywhere in this engine, and Open question 5 is answered: no. The exemption this decision carved
out was carved for a loop that turned out not to exist.

### D3. A pool of 16 KiB direct buffers is the unit of everything

Decision: `BufferPool` hands out direct `ByteBuffer`s of exactly one block (16 KiB, §1.5). A peer
reads a `piece` payload straight into a pooled buffer; the buffer travels to the writer queue; the
writer returns it to the pool after the gathering write. The pool has a hard cap; a peer that
cannot get a buffer does not read, which turns the cap into TCP back-pressure.

Why:

- §1.1: a heap buffer is copied into a temporary direct buffer by the JDK anyway; pooling the
  direct buffer removes the copy and the temporary;
- one size means no fragmentation and no size classes; the last block of a torrent is shorter and
  uses a slice, not a smaller buffer;
- the price: memory is committed off-heap up front and counted separately from `-Xmx`; the cap is
  a config knob with a measured default (M7), not a guess.

`piece` and `request` messages are parsed **in place** — index, begin, length read from the buffer,
no message object. The sealed `Message` hierarchy exists for the rare messages (`have`, `bitfield`,
choke/unchoke, the extension handshake) where an object per message is noise, not cost.

### D4. One writer, a queue of blocks, and one gathering write per piece

Decision: a single writer coroutine consumes `Channel<Block>`; blocks are grouped per piece; when
a piece is complete it is **hashed from the buffers** on the hashing dispatcher and, if the hash
matches, written with one positional gathering `write(ByteBuffer[])` per contiguous file span, then
the buffers go back to the pool. Files are opened with `CREATE, WRITE, READ, SPARSE`. `force()` runs
on a timer and at close; the resume file is written to a temporary and `ATOMIC_MOVE`d.

Why:

- §1.1 Consequence 1: file I/O blocks carriers. One writer means one blocked carrier at a time
  instead of one per peer;
- hashing from the buffers before the write means a corrupt piece never touches the disk and is
  never re-read to be checked; the cost is holding a piece's blocks in the pool until it completes,
  which the picker bounds by finishing started pieces first (BEP 3 "strict priority");
- gathering: a 4 MiB piece is 256 blocks; 256 `write` calls become as many calls as the piece has
  file spans — one, for the common case;
- positional writes need no seek and no lock; the writer is the only writer anyway, and the
  seeding read path never writes;

**Correction found while implementing M3** (B-11): there is no such thing as a positional gathering
write. `FileChannel` offers `write(ByteBuffer, long)` — positional, one buffer — and
`write(ByteBuffer[], int, int)`, which writes at the *channel's* position; `write(ByteBuffer[],
long)` does not exist (`javap java.nio.channels.FileChannel`). Aiming a gathering write therefore
means calling `position(…)` first, which is channel state and not a parameter. That is safe here
only because exactly one coroutine ever writes — so "one writer" is load-bearing for a second
reason on top of the carrier-thread one, and a future optimisation that adds a second writer would
break the file layout rather than merely the thread budget.
- the price: a crash between the write and the next `force()` loses what the page cache had;
  the resume file records verified pieces, so the recovery is a re-hash of the pieces the resume
  file did not mention. [Risk 5](#3-risks-and-open-questions).

### D5. Seeding reads go through `transferTo` first; mmap is a measured hypothesis *(deviation from the brief)*

Brief: FFM `MemorySegment` + `Arena` for mmap, "for seeding read straight from the page cache
without copies into the heap".
Decision: the phase-1 upload path is `FileChannel.transferTo(position, 16 KiB, socketChannel)`. The
mmap path (`FileChannel.map(READ_ONLY, …, Arena)`) is implemented **only if** M7's measurement says
`transferTo` is the bottleneck, and then first for start-up hashing of large files, where a
sequential scan over a mapping is the obvious win.

Why:

- `transferTo` from a file to a socket is the kernel's zero-copy path (`sendfile` on Linux and
  macOS); it copies nothing into the Java heap and nothing into a direct buffer either. That is the
  brief's goal with less machinery;
- an mmap read still ends in `SocketChannel.write(segment.asByteBuffer())`, which is a copy from
  the mapping into the socket by the kernel — the same copy count as `transferTo`, plus unmapping
  to manage;
- what mmap uniquely buys — hashing a multi-gigabyte file by scanning a mapping — is a start-up
  concern, not a seeding one;
- the price: `transferTo` is compensated file I/O (§1.1), so a seeding storm blocks carriers up to
  `maxPoolSize`. Uploads are bounded by the choker (four unchoked peers plus one optimistic, §1.5)
  which bounds the concurrent `transferTo` calls to five per torrent. Measured in M7 with
  `jdk.VirtualThreadPinned` and thread counts before the cap is raised.

**Confirmed by §1.3c (M7, B-30), with the reasoning corrected.** `transferTo` moves 15 % more data
for 15 % less CPU than the mapped path at the choker's operating point, and the ranges do not
overlap. The decision is unchanged; the second bullet above is not. It said an mmap read ends in
"the same copy count as `transferTo`" and therefore in the same cost — and if that were the whole
story the two would have measured equal. They did not. The mapping's `asByteBuffer()` view and the
faults behind it are real work that a count of copies does not see. The carrier price in the last
bullet did not appear either: seventeen platform threads on both paths at five peers.

### D6. G1, compact object headers, and a 128 MB heap — all three measured *(deviation from the brief)*

Brief: Generational ZGC, or G1 with `-Xmx` 128–256 MB.
Decision: G1, `-XX:+UseCompactObjectHeaders`, `-Xmx256m` as the *starting* value, all three in
`cli/build.gradle.kts` (`applicationDefaultJvmArgs`) so that `./gradlew :cli:run` runs the same VM a
distribution would. ZGC is tried in M7 on the same workload; whichever wins on the measured heap
and pause profile is what the launcher ships.

Why:

- §1.2: the AOT cache is bound to the collector. Picking one now means one cache to build and one
  launcher to test;
- the heap this engine needs is small by construction (D3: the data is off-heap). At 256 MB, G1's
  pauses are the young-collection pauses of a heap that mostly holds peer state; ZGC's advantage
  is pause time on large heaps, and its cost is a higher memory overhead per byte of heap;
- the price: "128–256 MB is enough" is the brief's estimate and this document's hypothesis. It is
  measured in M7 (`-Xlog:gc`, JFR allocation profile) on a real swarm before it becomes a number in
  the README.

**Amended after §1.2d (M7, B-27).** Two of the three flags above did not survive the measurement in
the form they were written.

- The collector is G1, and the reasoning above was right for the wrong reason. It guessed that
  ZGC's advantage is pause time on large heaps and its cost is memory overhead per byte of heap.
  Measured, ZGC's pauses here are a hundred times shorter than G1's, not comparable to them, and
  its cost is 90 MB of resident set. The decision is the same and the trade is not the one this
  paragraph described.
- `-Xmx256m` is now **`-Xmx128m`**. It was never anything but the brief's number; at 128m the live
  set is unchanged, the total pause is *lower*, and the process is 80 MB smaller.
- `-XX:+UseCompactObjectHeaders` buys nothing measurable at phase-1 scale. It is kept, but on the
  grounds of costing nothing and of the AOT cache already being built with it, not on the brief's
  "10–20 % of heap" — which is true of a header and irrelevant to an 8 MB live set.
- `-XX:+UseG1GC` was added, because the AOT cache is refused in silence under another collector.

### D7. Two modules now, and the phases are seams, not stubs

Decision: `:engine` is a Kotlin Multiplatform library module with the `jvm()` target only;
`:cli` is a JVM application. Phase 2 adds `:ui`; phase 3 adds Android and iOS targets to `:engine`.
A target is declared **when there is an implementation behind it**, never earlier.

Inside `:engine`, common code depends on I/O through interfaces — `PeerTransport`, `Storage`,
`TrackerClient`, `Hasher` — and phase 1 has one implementation of each, in `jvmMain`. The
platform-primitive layer underneath those (a monotonic clock, secure random bytes, SHA-1) is
`expect`/`actual`.

Why:

- an interface can have two implementations on one platform — a real transport and a test fake
  that feeds recorded byte streams — and a test that exercises the picker against a fake peer is
  the cheapest test in the project. `expect`/`actual` forces one implementation per platform and
  makes that fake impossible without a second module;
- `expect`/`actual` is right where there is genuinely one answer per platform, which is what a
  clock and a hash function are;
- a target with no `actual` behind it fails to compile; a target with a stub `actual` compiles and
  lies. Neither belongs on `main`;
- the price: the phase-3 port is "write four `jvmMain` classes again for Android and iOS", which is
  the plan the brief describes, plus keeping the interfaces platform-neutral — no `ByteBuffer` in a
  common signature. The seam for that is the buffer abstraction in `commonMain`, and it is the one
  place the phase-1 code has to be careful on behalf of phases it is not implementing.

### D8. HTTP tracker announces use `java.net.http` in phase 1

Decision: `TrackerClient` is an interface in common; the JVM implementation uses
`java.net.http.HttpClient` and the bencode decoder. Ktor is not a dependency of phase 1.

Why: an announce is one GET every `interval` seconds per tracker. A client library is weight in
the run-time image and a second HTTP stack next to the JDK's for no request the JDK's cannot make.
When a second platform needs the same code (phase 3), the shared catalog already pins Ktor 3.5.2
and the interface does not change. UDP trackers (BEP 15) are their own implementation on
`DatagramChannel` and a backlog item.

### D9. Build conventions come from the portfolio's shared plugin

Decision: `ru.workinprogress.sborka.settings` in `settings.gradle.kts`; `sborka.kmp` + `sborka.lint`
on the engine; `sborka.base` + `sborka.test` + `sborka.lint` on the CLI; `sborka.jvmToolchain=25`,
`sborka.jvmFloor=25`; Kotlin from `gradle/libs.versions.toml`, everything that must agree with it
from the `wip` catalog the settings plugin provides. Verified green in §1.4.

Why: the conventions are one line per property instead of the usual sixty lines of Kotlin per
repository, and — the part that matters here — `sborka.test` refuses a test task that ran nothing
and checks that every declared `@Test` executed, which is exactly the class of silent failure a
protocol codec's test suite is prone to. The price is a dependency on a snapshot repository; it is
publicly readable (§1.4) and the same one nine other repositories already build from.

### D10. Phase 1 ships a `jlink`ed runtime plus jars; `jpackage` arrives with Compose

Decision: the phase-1 distribution is a directory: the run-time image of §1.3, `engine` and `cli`
jars with their dependencies on the class path, a launcher script that fixes the JVM flags of D6,
and an AOT cache built by a training run through that launcher. `jpackage` and installers are
phase 2, where the Compose Gradle plugin produces them.

Why: the application is not modular (Kotlin's stdlib and coroutines are automatic modules, which
`jlink` cannot link), so a "jlinked application image" would be the run-time image plus a class
path either way. Naming that honestly saves a plugin. The price: no installer and no code signing
in phase 1, which a headless CLI does not need.

### D11. Compiler settings

Decision, all verified by the green build in §1.4: `explicitApi()` and warnings-as-errors on the
engine (from `sborka.kmp`); `jvmDefault = NO_COMPATIBILITY`; `-Xno-param-assertions` and
`-Xno-call-assertions` **only** behind `-Pkachok.release`. K2 is the only compiler in 2.4.

Why the release gate: the assertions catch a `null` coming out of a JDK platform type at the call
site, which is where one wants to catch it while the JDK bindings are being written. They cost on
the hot path — `ByteBuffer` calls in a codec — and the hot path is what a release build is for.

### D12. Documentation follows the docs-bootstrap format, and `main` stays honest

Decision: `docs/` in this repository, the layered format of `docs/README.md`, a file-per-item
backlog. Feature documents describing behaviour that does not exist yet are `status: draft` and
live in an open branch, not on `main`; `main` documents the skeleton it has.

Why: a document that says "the client downloads a torrent" on a branch where `Main.kt` prints
usage and exits is a document nobody can trust about anything else either.

---

### D13. How many peers this client meets is unmeasured, and the instruments now exist

*Opened 2026-09-17 by [B-98](../backlog/B-98-how-many-peers-does-this-client-meet.md). Status:
instrumented, not yet run.*

Every claim in stage M9 is a reading of the code, not a measurement. An owner compared this client
against a mature one on the same public torrent on Windows and saw several times the peer count;
reading the source found six mechanisms that plainly cost peers, and not one of them carries a
number. The ordering between them is therefore a hypothesis, and this is where it stops being one.

**What is comparable between two clients, and what is not.** Each client counts "peers" its own
way — some include half-open dials, some include peers they are choked by, some count per torrent
and some per session — so the two windows' numbers cannot be subtracted from each other. An
established TCP connection owned by the process is the same fact for both, and the operating system
is what reports it. `scripts/peer_reach.py` samples exactly that, from `ss`, `lsof` or `netstat`
depending on the host, every ten seconds, for any process id. It counts **distinct remote
endpoints**, not sockets: one peer is one `ip:port`, however many connections lead to it.

**What only this client can report about itself** is how hard it worked for the peers it holds.
`SessionState` gained `dialsAttempted`, `dialsHandshaked` and `dialFailures` — the last bucketed by
a closed set of labels rather than by message, because a dial failure's message names the address
it failed to reach and counting messages would give one bucket per peer. A client holding five
peers after fifty dials and one holding five after six are different clients, and until these
existed they were indistinguishable from outside.

**Two clients on one machine are not two independent samples.** They share a NAT binding, an
uplink and a public address, and a peer already connected to one refuses a second connection from
the same address — so running them at once makes each look worse than it is. The runs are therefore
sequential, within the same hour, on the same torrent, and each records the swarm size its tracker
reported at the start, so that a swarm which emptied between runs is visible rather than invisible.

**What the first smoke run found, before any measurement was taken.** `torrent.ubuntu.com` returns
**exactly one peer per announce**, at `numwant` unset, 50 and 200 alike — three requests, same
answer — while its own scrape reports 515 seeders and 11 leechers for the same info hash. The
tracker is not a peer source on that swarm; it is a bootstrap into one. A client with the DHT off
therefore has one address to work with, and nothing stage M9 changed can matter to it: the dial
loop has nothing to dial.

That reshaped the runs. A `before M9` against `after M9` comparison with the DHT off would compare
one peer against one peer and prove only that the tracker is stingy. The variants are therefore
four, and `--dht` is a parameter of the harness rather than a constant:

- `kachok before M9, DHT on` — the dial loop as it was, on a swarm that has peers to dial;
- `kachok after M9, DHT on` — the same swarm, with this stage's changes;
- `kachok after M9, default` — what a person actually gets, with the DHT off;
- `qBittorrent 5.2.1` — the reference, whose own start-up log reports DHT, LSD, PEX and encryption
  all on.

It also moves the weight of the original question. If the peers of a public swarm are reachable
only through the DHT, then the dominant reason a mature client shows more of them is
[B-99](../backlog/B-99-the-dht-is-off-and-its-reason-for-being-off-expired.md) — the default this
project has not revisited since the condition it was waiting on came true — and not
[B-95](../backlog/B-95-the-dial-loop-only-runs-when-something-else-happens.md). The runs are what
decide that, and the fourth variant is in the list so that the cost of the default is a number
rather than an inference.

An earlier attempt used `ubuntu-24.04.3`, whose tracker answered *"Requested download is not
authorized for use with this tracker"* to a hand-built announce carrying an independently computed
info hash — the release had been superseded and de-listed. qBittorrent found 74 peers on it anyway,
from the DHT, which is the same lesson arriving by accident: **a torrent whose tracker refuses the
announce looks exactly like a client whose announce is broken**, and the only thing that told them
apart was reproducing the request by hand.

The table below is the shape of the answer, not the answer.

Subject: `ubuntu-26.04-desktop-amd64.iso`, 515 seeders and 11 leechers by the tracker's scrape at
the start — the busiest of four candidates, and one the tracker still authorises. Eight runs of
twenty minutes, two per variant, interleaved rather than blocked, so that a swarm which thins over
an afternoon cannot systematically favour whichever variant ran first. Twenty and not thirty
because the reference client reached seventy peers inside two minutes: the dynamics this is about
happen early, and eight runs at twenty minutes buys every variant a second sample, which thirty
would not.

| Run | Client | Median held | p90 | Peak | Distinct ever | Time to half peak | Dials | Handshaked | Downloaded |
|---|---|---|---|---|---|---|---|---|---|
| 1 | kachok before M9, DHT on | 12 | 18 | 21 | 27 | 102 s | n/a | n/a | 61 % |
| 2 | kachok after M9, DHT on | 23 | 27 | 31 | 48 | 40 s | 4 423 | 303 | 6 % |
| 3 | qBittorrent 5.2.1 | 183 | 192 | 195 | 273 | 72 s | n/a | n/a | not read |
| 4 | kachok after M9, default | 1 | 1 | 1 | 1 | 0 s | 1 | 1 | 0 % |

**Four runs and one each, which is not the eight this was designed as. Read it accordingly.** The
owner's connection is the measuring instrument's host as well as its subject, and a reference
client holding 190 peers with no rate limit takes all of it; the second qBittorrent run was
dropped at their request and the second pass of the kachok variants with it. `n/a` in the dial
columns is not a missing measurement: the *before* build predates the counters, and qBittorrent
does not report in these terms at all. Run 4 is the default configuration and its row is the whole
argument of [B-99](../backlog/B-99-the-dht-is-off-and-its-reason-for-being-off-expired.md): one
peer, because the tracker hands out one and there is no second source.

**What runs 1 and 2 say, and what they do not.** This stage roughly doubles what the client holds
— median 12 to 23, distinct peers met 27 to 48, time to half its peak 102 s to 40 s — and it
removes the shape the defect was named for: run 1 climbs to 21 by five minutes and then falls back
to 11 and stays there, while run 2 holds 20–27 for the whole twenty minutes. That is
[B-95](../backlog/B-95-the-dial-loop-only-runs-when-something-else-happens.md) doing exactly what
it was written to do.

It is also nowhere near enough, and it came with a number that has to be looked at rather than
celebrated: **run 1 downloaded 61 % of the file and run 2 downloaded 6 %.** Run 2 held three times
the peers, nineteen of which had unchoked it, and had fourteen requests outstanding against run 1's
forty-five. More peers, less work in flight, a tenth of the throughput. One run each cannot tell a
regression from a swarm that changed between 16:51 and 17:11, and this document does not claim it
is one — it is [B-105](../backlog/B-105-connections-are-made-and-not-kept.md), which starts by
building the instrument that would say.

**Where the gap to the reference client actually is.** Not discovery: run 2 knew 1 059 addresses.
Not, any longer, the dial loop. Of 4 423 dials, 303 reached a handshake — 6.9 %, and 2 856 of the
failures are `connect timed out`, which is a swarm mostly behind NAT that an outgoing connection
cannot reach and that could have reached us
([B-103](../backlog/B-103-upnp-and-nat-pmp-port-mapping.md)). And of those 303 handshakes, 22 were
still held at the end: connections are made and not kept, which nothing in the client counts.

Twice each was the design, because one run of a variant is not a measurement.

**What the four runs were actually measuring, found afterwards.** The 61 % against 6 % above is not
a regression and not swarm noise: it is
[B-105](../backlog/B-105-connections-are-made-and-not-kept.md). `maxStartedPieces` was a constant
8, a piece holds its picker slot from its first requested block until the writer has hashed it, and
a diagnostic run reported `window 8 pieces @ 959ms` — 8 x 256 KiB / 0.959 s = 2.13 MB/s against a
measured 2.03 MB/s. **The client's throughput was its window, and the window did not know how many
peers there were.** So more peers meant a smaller share each, fewer requests outstanding, and less
downloaded — and the peers noticed: 40 of that run's 44 disconnections were `peer closed, never
asked`.

That also retires the reading that run 2's peer count came at the cost of its speed. The window is
now `maxPeers x pipelineDepth` blocks and the same eight minutes on the same torrent finished it:

| | before | after |
|---|---|---|
| window | 8 pieces @ 959 ms | 50 pieces @ 657 ms |
| requests outstanding | 32–57 | 258–279 |
| peers held, median | 17 | 30 |
| unchoked of connected | 9 of 13 | 27 of 28 |
| downloaded in eight minutes | 15 % | 100 % |

Roughly 2 MB/s to roughly 14, with the peer count rising rather than falling — which is the point:
the two were never a trade, they were one defect. The buffer pool, sized from the same figure,
peaked at 772 of 850.

D3 said the pool and the started-piece count "are chosen together" and it is still true; what it did
not say, and now does, is that **both of them are chosen against the peer count**, and that a
constant there is a speed limit nobody can see. *Time to half peak* is the column
that separates [B-95](../backlog/B-95-the-dial-loop-only-runs-when-something-else-happens.md) from
everything else: a client that reaches its ceiling in a minute and one that takes twenty look
identical in every other column.

`maxPeers = 50` waits on this table. It is the placeholder `SessionConfig` opens with, it has never
bound because the client has never reached it, and it gets a number here or an explicit decision to
keep it — with the run that produced it named beside it, the way every other default in this
document is.

**Amended 2026-09-17, at the point where the numbers above stop meaning what they said
([B-110](../backlog/B-110-this-client-never-uploads-a-block.md)).** Every figure in this section —
the 4 423 dials, the 303 handshakes, the 22 held, the peers-held medians of 12, 17, 23 and 30 —
was taken by a client that **uploaded nothing to anybody**. No live connection had been given the
storage to serve from, and a request it could not serve was dropped in silence; the tracker was
told `uploaded=0` throughout. This used to be read as a client that meets fewer peers; it cannot be
read that way, because a peer that never reciprocates is one every choker in the swarm ranks last
and drops first, and "connections are made and not kept" is exactly what a swarm does to such a
client. The working replacement is the measurement re-run with the client serving, which is
recorded in B-110 with an `uploaded` column beside the old ones; what does *not* change is D13's
method, which was sound, or B-105's finding, which was a real second cause.

**Cold starts, 2026-12-25.** The number of peers held in D13 can rise while useful work
falls. For a cold start the question here is how soon the client verifies 32 MiB, and how
much it has verified after one minute. One peer in the first pair illustrates why time since
connect is a poor reason to hang up. It appeared at second 6, sent its first data at second 36
and went on to lead that run at 5.48 MiB/s over the twenty-second window.

Five pairs of outgoing TCP starts used one public swarm with 8 MiB pieces on the same Mac,
the DHT on, no port mapping and a fresh directory per run. Each pair used the same heap size
on both arms, 512 MiB for the first two pairs and 64 MiB for the last three. The direct memory
budget was 192 MiB throughout. The [one-second samples](measurements-2026-12-25/raw/peer-starts.json)
are in run order. Each trial stopped at 60 seconds or 512 MiB, whichever came first. All ten
reached the last sample. Two baseline runs missed 32 MiB and count as later than 60 seconds.

| Median across five runs | Baseline at `1ca8667` | Candidate |
|---|---:|---:|
| Time to 32 MiB | 44 s | 6 s |
| Verified at 10 s | 0 MiB | 40 MiB |
| Verified at 60 s | 40 MiB | 353.44 MiB |
| Dials / successful handshakes | 154 / 9 | 1,625 / 111 |
| TCP connect timeouts | 97 | 1,173 |

[All five pairs and their median curves](measurements-2026-12-25/peer-starts.png).
The candidate moved more data in each pair. The peers changed between runs and the experiment
cannot separate the effects of earlier discovery, wider search and queue depth. The last two
guards, on retries and on a full table with no traffic, came after these trials. Three further
pairs used the packaged engine with a 64 MiB heap. At 25 seconds the baseline had verified
16, 0 and 0 MiB and the new engine 192, 72 and 112 MiB in the same pair order.

[The replay](measurements-2026-12-25/peer-replay.png) fixes the order and behaviour of 1,000
simulated addresses for each random seed. It runs the session, picker, writer and shared budgets
with a virtual clock. The disk, digest and network are test doubles. At a 48-request ceiling
the median verified volume at 60 seconds on seeds 1 through 24 was 440 MiB with 80 concurrent
dials and 476 MiB with either 96 or 128. This is the reason to stop at 96. The profiles model
delays, refusals, timeouts and individual upload rates. They impose no shared last-mile limit.

On the 256 held-out orders (`./gradlew :engine:swarmBench -PbenchArgs="501 756"`) the
baseline reached 32 MiB within one minute 111 times. The final engine reached it 256 times
with a median of 24 seconds. These runs test sensitivity to discovery order in one model.
They do not estimate the probability of a fast start on an arbitrary swarm.

Comparing at equal limits separates the change in policy from the change in defaults.
Add the last two numbers to the command above on both revisions, for example
`-PbenchArgs="501 756 20 16"`. On the same 256 orders the old engine and the new one gave
these medians. A time over 60 s means fewer than half of the runs reached 32 MiB.

| Concurrent dials / requests per peer | Time to 32 MiB, old → new | MiB at 60 s, old → new | Attempts at 60 s, old → new |
|---|---:|---:|---:|
| 20 / 16 | >60 s → 41 s | 16 → 112 | 173 → 404 |
| 20 / 48 | >60 s → 40.5 s | 16 → 152 | 173 → 404 |
| 96 / 16 | 31 s → 26 s | 200 → 328 | 773 → 1,046 |
| 96 / 48 | 35 s → 24 s | 216 → 488 | 773 → 1,046 |

At 96 / 48 the new engine completed more data on every order. The shorter deadline lets
it try more addresses even at the same concurrency. The difference includes that extra work.

### D14. µTP is deferred, and the number that would change that is not the obvious one

*Decided 2026-09-17 by [B-101](../backlog/B-101-utp-transport.md).*

Every peer connection is TCP. The obvious argument for adding BEP 29's µTP is
[D13](#d13-how-many-peers-does-this-client-meet-is-unmeasured-and-the-instruments-now-exist)'s own
figure: **2 856 of 4 423 dials end in `connect timed out`**, 65 % of them, and those are peers an
outgoing connection cannot reach.

That argument does not hold, and the reason is worth keeping. A peer unreachable over TCP is almost
always a peer behind a NAT with nothing forwarded, and **µTP does not traverse a NAT either**. What
reaches those peers is a forwarded port so they can dial *us*
([B-103](../backlog/B-103-upnp-and-nat-pmp-port-mapping.md)), or hole punching — which itself needs
µTP underneath, and which is how µTP would earn a place rather than by being a second transport for
its own sake.

So the number that would un-defer it is not the 65 %. It is what remains *after* a run with a
forwarded port: if incoming connections still leave this client materially short of a reference
client on the same swarm, the gap is reachability TCP cannot buy. That run does not exist, because
the network this was measured on has a router that maps nothing.

One cost is real, unmeasured, and imposed on somebody else: µTP's LEDBAT yields to interactive
traffic, and a TCP-only client saturating an uplink makes its owner's other traffic worse in a way a
µTP client's does not. It is not enough on its own to justify an XL piece of work whose literature is
congestion control, and it should not be forgotten the next time this is weighed.

**Amended 2026-09-18: it is on the live connection path now.** The handshake this section is
about was, for a stage, a proven exchange with nothing behind it — a real download went out in the
clear. It no longer does: every connection can be encrypted, the dial offers it first and falls
back, and qBittorrent 5.2.1 *configured to require encryption* both downloads from this client and
serves it, with its own peer row reading `E` for encrypted traffic. The cost is where the
implementation said it would be and nowhere else: an encrypted connection loses `transferTo` and
copies each block through user space, which is why the choice is per connection rather than per
client.

**Amended 2026-09-19 by [B-118](../backlog/B-118-a-peer-that-never-answers-is-dialled-for-ever.md),
at the 65 %.** That figure was read here as a statement about reachability — how many of a swarm's
addresses this client can open a socket to. It was also, and nobody noticed, a statement about a
*schedule*: those addresses stay in `known` for the life of the session and the reconnect delay was
a flat thirty seconds, so the same unreachable 65 % was rediscovered twice a minute for as long as
the torrent was loaded. Verified on the author's Windows machine, three complete torrents seeding at
0 B/s: 726 sockets held, 342 of them in `SYN_SENT`, and 1 586 520 of the host's 1 880 068 outgoing
connection attempts failed over 14.8 hours of uptime — about 37 a second, sustained, against peers
that had never once answered. `netstat -s` and `Get-NetTCPConnection`, cross-checked; the retransmit
counter on the same host reports more segments resent than sent and was discarded as unusable.

Two things follow that D14's µTP argument does not touch. The first is that the wait between
dials to one address now doubles, which is B-118 and is a fix to the schedule, not to reachability —
the 65 % is unchanged and so is every conclusion D14 draws from it. The second is that this is the
measurement the last paragraph asked for, arriving from the other direction: the cost a TCP-only
client imposes on its owner's network was assumed to be about saturating an uplink, and on a
consumer router with a NAT table of one to four thousand entries it is about connection *count*
instead. A client that holds 726 sockets while transferring nothing is the case LEDBAT would not
have helped with either.

**Amended 2026-12-25 by [B-261](../backlog/B-261-what-utp-would-reach.md), at "µTP does not traverse a
NAT either".** It used to be the whole argument, and it is too strong: a client that runs the DHT and µTP on
one port holds its own mapping open, and 2.3 to 4.3 % of the addresses that let a TCP dial time out answered
a µTP one (§1.8). The conclusion survives on a number instead: that is 9 to 11 % more peers on one swarm and
4 % on the other, and hole punching adds about as much on the first and nothing on the second. What does not
survive is "deferred, so nothing to do" — see
[D23](#d23-µtp-stays-unbuilt-its-refusal-does-not-and-this-is-its-shape-if-it-is-built).

### D16. The download rate against the reference client, and what was between them

*Opened 2026-09-18 by [B-114](../backlog/B-114-a-peer-that-stops-reading-stops-the-whole-session.md).
Status: measured; two defects fixed; the remaining gap named and left.*

D13 measured how many peers this client meets; this measures what it does with them. Same
public torrent, same box, same link, one client at a time, upload capped at 800 KiB/s on both,
download uncapped, three minutes each, A/B interleaved. qBittorrent 5.2.1 read through its
WebUI; kachok as `download`, on the build machine behind WSL 2's NAT and then on Windows beside
the reference.

| client | where | rate over 180 s |
|---|---|---|
| qBittorrent 5.2.1, twice | Windows | 20.9 and 18.1 MB/s |
| kachok, twice | WSL | 0 — one peer for three minutes |
| kachok, twice more, ten minutes later | WSL | 1.0 (capped) and 2.0 MiB/s |
| kachok | Windows | 10.2 MiB/s, 12.3 in the steady stretch |
| kachok, deeper pipeline, or a wider window | Windows | a minute at 20 MiB/s, then frozen |
| kachok, after B-114 | Windows | 19.7 MiB/s, 23 in the steady stretch, no freeze |

**Three things, in the order they were found.** The WSL zeros were the DHT: the first lookup
found nothing while two bootstrap nodes were not answering, the tracker on this swarm gives one
peer per announce, and the next lookup was fifteen minutes away — a starving client now looks
again in thirty seconds. The Windows freezes were a peer that stopped reading: the connection's
send queue *suspended* its caller when full, and the caller was the session's timer — a send
never waits now, and a full queue is a closed peer. What is left between 12 MiB/s and 20 MB/s is
what B-105 named: the started-pieces window at its cap of 256 with pieces taking four seconds
each, which bounds the steady rate at about 14 MiB/s on a 256 KiB-piece torrent. It is not
touched here; with nothing freezing, it is the next thing to measure. And the difference between
7 connected peers on WSL and 158 on Windows with the same binary is the machine's reachability,
not the client's — on this swarm the seeds dial.

**A method note.** qBittorrent's numbers came from its own API and kachok's from its own progress
line; neither is a neutral instrument, but each is the count the client acts on, and "frozen at
24 % with 152 requests outstanding and `unchoked` never changing again" is not a reading that
needs a second opinion. What did need one was the tracker: three hand-built announces from the
same address, `numwant` unset, 50 and 200, one peer each — the same finding as D13's, repeated
because a reading that decides an argument is worth taking twice.

### D15. MSE's prime is not RFC 2409's, and a real router was built to prove the mapping

*Established 2026-09-17 by [B-100](../backlog/B-100-protocol-encryption.md) and
[B-103](../backlog/B-103-upnp-and-nat-pmp-port-mapping.md), against a real reference client and a
real gateway.*

**The MSE handshake failed against libtorrent for six iterations because of twelve hexadecimal
digits.** Message Stream Encryption uses its own 768-bit prime, and it is *not* RFC 2409's group 1,
though both are built from the digits of π and agree for their first 180 digits. RFC 2409 ends
`…A63A3620FFFFFFFFFFFFFFFF`; MSE's ends `…A63A36210000000000090563`. libtorrent's `pe_crypto.cpp`
and Transmission's `crypto.c` carry the latter.

The lesson is the one the earlier iterations kept re-learning and is now paid for: **a symmetric
test cannot see a symmetric mistake.** This client used the RFC prime, an independent Python check
written from the same reading used the RFC prime, and the two agreed with each other perfectly and
with no mainstream client. Every unit test passed. Only a third party could tell them apart, and it
took building the harness to dial one: `:engine:mseInteropProbe` against libtorrent 2.0.10 now
completes both ways —

| reference client setting | `crypto_select` | result |
|---|---|---|
| `out_enc_policy=forced, allowed_enc_level=rc4` | RC4 | INTEROP OK, reply decrypts to the right info hash |
| `out_enc_policy=forced, allowed_enc_level=both` | plaintext | INTEROP OK |

A known-answer test now pins the prime by the property only the correct one has: with fixed
exponents the two primes give different shared secrets, and the code's must match MSE's. Reverting
`MseHandshake.PRIME_HEX` to the RFC value fails it — which is the CI-runnable guard the six
iterations never had, because the interop probe needs a peer.

**What is done and what is not.** The handshake, both sides, and the primitives are correct and
proven against a real client. MSE is *not yet wired into the live connection path*:
`SocketPeerConnection` still speaks plaintext, and there is a reason it is a separate piece of work
rather than a finish to this one — the zero-copy upload path (`FileChannel.transferTo`, D3/§1.3d)
cannot be RC4'd in the kernel, so an encrypted connection has to give it up and copy each block
through user space. That is a real change to the hot path, not a wrapper, and it is scoped as the
remaining work on [B-100](../backlog/B-100-protocol-encryption.md).

**Port mapping was proven on a router that does not exist on this network, by building one.**
[B-103](../backlog/B-103-upnp-and-nat-pmp-port-mapping.md) could show its *failing* path against the
real gateway here but never its mapping path, because that gateway maps nothing. A container lab —
an inside network, an outside network, and a `miniupnpd` between them answering NAT-PMP and UPnP —
closed that gap. Every clause of the item's acceptance now holds against a real mapping daemon:

- kachok's own `PortMapper` mapped its bound port over NAT-PMP (lifetime 7 200 s, its own constant,
  distinct from the reference tool's), and `miniupnpd` installed the forwarding rule.
- A seeder on the outside network dialled the *mapped* port and reached the client behind the NAT:
  the client finished the torrent with `1 of 0 peers` and `dials 0/0` — an incoming connection it
  never dialled, which is precisely what the listener's header promised and the mapping delivered.
  The bytes were correct end to end (SHA-256 of the download matched the seed).
- On exit the client released the mapping (NAT-PMP external port 0, lifetime 0) and the forwarding
  rule was gone from the router.

The one incidental finding: the outside seeder's *first* attempt was µTP and timed out, because
this client has none ([D14](#d14-utp-is-deferred-and-the-number-that-would-change-that-is-not-the-obvious-one));
it fell back to TCP and connected. A reference client reaching an incoming kachok will pay one
handshake-timeout of µTP before it does.

### D17. A phone is a client of `:wire`, and the socket moves to `:control`

*D17 to D20 were taken on 2026-12-23 for the phone remote. Of it only the move to `:control` is made
([B-196](../backlog/B-196-the-socket-and-its-backend-move-to-control.md)). Where a line is the
owner's answer it says so; where it is a default nobody confirmed it is called a hypothesis.*

**Decision.** The phone's app speaks `:wire` to a client running on a computer. It has no engine and
no sockets to peers; [B-41](../backlog/B-41-android-and-ios-targets.md) stays the placeholder it is.
The listener serves both the window and `kachok serve` (the owner's answer), so the socket and its
backend leave `:cli` for `:control`, over a `TorrentSet` they do not own — the cut B-117 made for
MCP, for the same reason: both surfaces need it and `:ui` may not depend on `:cli`.

**What moves with it.** A `Backend` hosted by the window has to do four things it does not do now
(§1.7): fetch a magnet, tell a keeper what changed, delete the folders a torrent leaves empty, and
write to one slow client without holding up the rest.

**The socket stays hand-written.** [B-40](../backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md)
wrote the codec to keep a server stack out of an image whose module list is guarded, and that reason
has not changed. The price has: the codec was written for programs on this machine and becomes the
first code a stranger's bytes reach. Its limits — frame size, message size, time to speak, number of
connections — are part of the door and not a later hardening.

**Rejected:** a REST server beside the socket, which would be a second contract for one client; the
MCP surface, whose tools are shaped for an agent that waits, not for a list that follows.

### D18. A phone is let in by a code shown on the computer, and keeps a token of its own

**Decision** (the owner's answer): pairing by QR code or by typing the same code, a token per device,
no TLS, the home network only. Authentication arrives before the bind address does, which is what
[B-87](../backlog/B-87-a-server-with-a-web-face.md) §3 asked of whoever opened this socket.

**Why a token per device and not one password:** a phone that is lost can be shut out without
pairing the others again.

**What it does not cover, and has to be said wherever the switch is.** Anyone who can read the
network's traffic reads the token and the list; anyone who can alter it sends commands, one of which
deletes files. A token protects against the other devices of a home network, not against its router.
This used to be a *hypothesis* about the code; [B-199](../backlog/B-199-the-listener-refuses-everything-unpaired.md)
built it and it holds: a relay between a phone and the listener reads the token out of the answer to `pair`, and a
third connection is let in with it (`RemoteListenerTest`). [control](../services/control.md) §2 says it in full.

**Defaults, all of them hypotheses** — taken in the brief, not confirmed by the owner and not
measured: a code lives two minutes and there is one at a time; a connection has five seconds to say
who it is; a token is 256 bits from `SecureRandom`.

**Which listener a connection arrived at is who it is**, not the address it came from. The brief let a
connection from loopback in without a token wherever it arrived. It cannot: a reverse proxy, a tunnel
or an emulator on the computer makes every stranger a caller from loopback. So the network listener
asks everybody, and `serve`'s loopback socket stays a separate one. *(Taken by the feature's analysis,
2026-12-23; the owner was not asked.)*

**The computer keeps a hash of the token.** The configuration directory is copied by backups, and a
copy of it should not open the client. The token is long and random, so a plain SHA-256 is enough.

**The port is chosen once and kept.** `serve` asks the system for a free port today and prints it,
which is right for a page opened a minute later and wrong for a phone that remembers.

**The port a remote connects to is never mapped on the router.** The client asks the router to
forward its peer port (B-103), and the same code pointed at this one would put a cleartext door on
the internet.

### D19. A remote may do what the first version draws, and every device the same

**Decision, a hypothesis in both halves** — defaults of the brief the owner was not asked about:

- every paired device may do everything a remote may do. One person; a role per device is a second
  product;
- `recheck`, `announce`, `sequential`, `move` and a directory in `addTorrent` are refused to a
  remote. The reason for the last two is read from the contract: `Move.directory` and
  `AddTorrent.directory` name a place "in the backend's own filesystem", which a phone cannot see. The
  first three have no control on the phone.

**A refusal gains a reason a program can read.** `Reply.Refused` carries a sentence, which is right
for the person and useless to the phone, that has to go back to pairing when it was revoked and stay
where it is when a torrent is a duplicate. Matching on the sentence would freeze its wording.

### D20. The phone's app is its own module, and depends on the contract alone

**Decision.** A module `remote`: Compose Multiplatform, `android` first and `ios` as a later stage
(the owner's answer), plus a `jvm("desktop")` target that exists so that viddik can draw its fixtures
and the app can be run on a desk. It depends on `:wire` and on nothing else here: `:engine` has one
`jvm()` target on JDK 25, and `:ui`'s common code is written against the engine's types
([B-80](../backlog/B-80-the-ui-moves-to-commonmain.md)).

**`:wire` gains an `android` target when `remote` exists and `ios` at its stage**, by D7's rule: no
target without an implementation behind it.

**What [B-203](../backlog/B-203-the-module-the-phone-s-app-is.md) decided** (2026-12-23), when the module was made:

| What | Decided | Why |
|---|---|---|
| modules | two: `remote`, and `remote-android` with the activity and the manifest | AGP 9's application plugin refuses a multiplatform module |
| the oldest Android | 8.0, API 26 | Compose 1.13 asks for 24 (read in `ui-android` 1.13.1's manifest). The design's faces are variable fonts, and Android applies their variations from 26 on |
| the target | API 37 | it is what the artefacts are compiled against, and what a shop will ask for. The price is the permission above, asked for at run time |
| Ktor's engine | OkHttp, on the desk too | what the tests talk through is then what a phone does; the Android engine has no WebSockets |
| the theme | its own, thirty lines | sharing means taking `ui`'s Material half apart from oldge-ui, MaterialKolor and the seeded scheme for eight colours, a radius and a face. A test compares the colours with the design's document |

**What [B-204](../backlog/B-204-the-phone-is-paired.md) decided** (2026-12-23), when the phone was paired:

| What | Decided | Why |
|---|---|---|
| the scanner | Google Play services' code scanner, 16.1.0 | it draws itself and has the camera, so the app asks for no camera and has no screen of its own for it. Its libraries ask for Android 6, so the oldest Android stays 8 |
| what that costs | a proprietary library, and a scanner that is not there without Play services or before they fetched it | typing is always there. **Rejected for now:** CameraX with ZXing, which is open and works without Google: a camera permission, a screen nobody drew, and more in the APK. It is the way if the app is ever to be in F-Droid |
| the pairing's file | sealed with a key of Android's key store, in the directory that is never backed up | the token is the whole of what lets somebody in |
| when it is connected | while the app can be seen | a phone in a pocket would hold one of the computer's connections and its own radio |

| Claim it rests on | State |
|---|---|
| Kotlin 2.5.0, Compose Multiplatform 1.13.0, AGP 9.5.3 | verified: [B-203](../backlog/B-203-the-module-the-phone-s-app-is.md) built with them, once `pluginManagement` named Google's repository |
| Ktor's WebSocket client, on OkHttp or CIO for Android and Darwin for iOS | the engines are read (§1.7); OkHttp carried a snapshot a second for an hour in [B-204](../backlog/B-204-the-phone-is-paired.md), 3596 of them and no wait over 1.1 s. Darwin's is a *hypothesis* for [B-214](../backlog/B-214-the-app-on-ios.md) |
| cleartext needs a permission in the network security configuration | read (§1.7). An address typed by a person cannot be named in advance, so it is the `base-config` that has to allow it |
| `ACCESS_LOCAL_NETWORK` is asked for at run time | read (§1.7). The app targets 37, so it has to be asked for |
| iOS asks for the local network and restricts cleartext | *hypothesis*, for [B-214](../backlog/B-214-the-app-on-ios.md) |
| a QR code can be drawn in the window and the terminal without a new dependency in the run-time image | in the terminal, done in [B-200](../backlog/B-200-serve-remote-prints-how-to-pair.md): under four hundred lines of `:control`, no module and no library added, read back by ZXing in the tests. In the window, done in [B-202](../backlog/B-202-the-window-s-section-remote-control.md) with the same code, read back by ZXing from the picture of the whole window in three skins |
| the phone scans through a platform scanner | done in [B-204](../backlog/B-204-the-phone-is-paired.md) on Android, behind an interface and not an `expect`: a Pixel 6a read the window's code. On iOS a *hypothesis*, for [B-214](../backlog/B-214-the-app-on-ios.md) |
| the phone is dark only, in the design's own seed | the design is dark (`docs/design/design-tokens.md` §1). The *window* is not dark only since B-161 and B-162, so its section has to stand in both kits |
| the calibration's heights do not apply to the phone | `docs/design/design-tokens.md` §3 calls them desktop numbers |

### D21. What the phone's list is, decided before it is drawn

**Decision, in every line a default of the analysis** (2026-12-23, before the stage's first item); the owner was not asked about
any of them.

| What | Decided | Why |
|---|---|---|
| a magnet being fetched | a second list in the snapshot, `fetching`: hash, name, failure | a `TorrentState` with its fields blank would claim a torrent that nobody has opened |
| a fetch that failed | stays in that list with its sentence until somebody removes it or sends the link again | the phone that asked is seldom connected minutes later |
| that something was added | a new reply, `added`, to the client that asked | silence meant yes, and nobody knows how long to wait for a no |
| after a press | the control waits for the snapshot that shows it, five seconds at most; nothing is sent again by itself | the phone draws what the computer says, and a second *Pause* may be of a torrent somebody resumed meanwhile |
| not current | after five seconds without a snapshot. No rates and no totals then | a rate is of now. The connection itself is given up after ten, as before |
| order | by name | the contract has none, and rows must not change places |
| the states | the window's, with its precedence; queued is one of them, and the design's seven have none for it | one torrent must not be two things on two screens |
| Remove | asks, with data and without | the window asks, and a phone has no file to add it from again |
| checking a link | in `:wire`, beside the engine's parser and compared with it by a test | the app depends on the contract alone (D20) |
| a `.torrent` | three mebibytes at most, said before it is sent | the socket takes messages of four from a remote, and hangs up on a longer one |
| a limit | typed in KiB/s | the window's unit, so that whatever it can set can be shown |

**Dropped:** "a snapshot older than the newest one is not drawn". One connection is one TCP stream, so it cannot happen.

**Left out:** where a torrent is saved is not shown; a magnet being fetched is forgotten when the client closes, as the window's own
are today.

### D22. The remote is also a page, and the client serves it

**Decision** (2026-12-25). The phone's app is built for a browser too, and the client that accepts remotes serves it, at the
address and the port the phones use. The owner asked for the page, for the switch in the settings and for the port; asked
who is let in, the owner chose a link with a key over letting in the whole home network.

| What | Decided | Why |
|---|---|---|
| which interface | `:remote`, with a `wasmJs` target | it depends on `:wire` alone (D20). `:ui` is written against the engine's types, which is what [B-80](../backlog/B-80-the-ui-moves-to-commonmain.md) still waits for |
| who is let in | the pairing of D18 and nothing beside it. The link carries the code that is on the screen, and the browser becomes a device with a token, listed and revoked like a phone | a second way in is a second thing to get wrong. **Rejected by the owner:** everybody on the network, without a key: a remote can delete files |
| where the code is in the link | after `#` | a browser does not send that part to anybody, and the page takes it out of the address when it has read it |
| one QR code | with the page on, the code on the screen is the page's link; the app's scanner reads it as well | two codes side by side is a person scanning the wrong one |
| the switch | its own, off by default, and of use only while remotes are accepted | whoever has the app needs no page |
| the port | the listener's own | one door, one rule in a firewall |
| whose page may connect | one whose `Origin` is the `Host` it asked, which is an address and not a name | a foreign page cannot forge its origin. A name can be made to point here by its owner, an address cannot |
| where the page is | files beside the application, not in its jars | it is megabytes, and the window's heap is 64 MB; a build without them has no page and says so |

**What it does not change:** D18's cleartext. Whoever can alter the network's traffic could alter the page as well.

| Claim it rests on | State |
|---|---|
| Compose Multiplatform 1.13 draws `:remote` in a browser as on the phone | *verified* in Chrome 149 and 159 and in the Safari of iOS 27, **except for the scripts** it has no face for: Latin and Cyrillic only ([B-256](../backlog/B-256-the-page-draws-latin-and-cyrillic-only.md)), which the browser itself has written since |
| a page from a cleartext address can do what the remote needs. It is no secure context, so there is no clipboard interface for it | *verified* ([B-253](../backlog/B-253-the-remote-is-built-for-a-browser.md), [B-255](../backlog/B-255-the-walk-through-the-remote-in-a-browser.md)): it pastes by the keys and by the phone's keyboard |
| how large the page is, and how long it takes to open on a home network | *measured*: 5.3 MB, 1.3–1.5 s to the list with nothing kept and 0.9 s after that, in Chrome on a computer (B-255). Not measured on a phone |

### D23. µTP stays unbuilt, its refusal does not, and this is its shape if it is built

*Decided 2026-12-25 by [B-261](../backlog/B-261-what-utp-would-reach.md) on the measurements of
[§1.8](#18-µtp-what-the-specification-two-implementations-and-this-jdk-say-and-what-a-swarm-answers). It
amends [D14](#d14-µtp-is-deferred-and-the-number-that-would-change-that-is-not-the-obvious-one).*

| Question, with its threshold written before the run | Verdict | The number |
|---|---|---|
| Does µTP reach peers TCP does not? Green from 25 % on both swarms, red to 5 % on both | **grey** | 9–11 % on one, 4 % on the other |
| Would hole punching? The same lines | **grey** | 10 % and 0.7 % |
| Is it worth answering a µTP SYN with a refusal? Green from 1 s saved | **green** | 3.0 s |
| Can one virtual thread and one socket carry it? Green from 40 MB/s and nothing allocated | **grey** | the rate is green, over 100 MB/s; 130 B a datagram is not nothing |

**Decision, in two halves.**

1. **Refuse µTP out loud now** ([B-262](../backlog/B-262-a-utp-syn-is-refused-and-not-ignored.md)). A
   twenty-byte `ST_RESET` turns 4.5 s into 1.5 s for every libtorrent that dials us. In the same swarms 29 to
   140 addresses of each run already answer that way. **Built the same day**, and a running client gives the same
   numbers as the stand-in did: 4.505 s before, 1.506 s after. Only where the DHT is on, which is the default;
   with it off the UDP port stays closed.
2. **Do not build the transport for reach.** On the better swarm µTP and hole punching together are worth
   about a fifth more peers dialled, on the other a twentieth, against the largest single piece of work in
   the engine and the loss of two properties it is built around (below).

**What would change it**, since D14's own condition — a run with a forwarded port set beside a reference
client — is still not met:

- that run, showing incoming peers short of the reference client's. Nothing here measured the incoming side;
- politeness measured rather than argued: the round trip on the owner's line while this client seeds flat
  out, against the same with a µTP client. A cap on upload (B-151) is the cheap answer to the same problem and
  is the arm to beat. It is [Open question 11](#3-risks-and-open-questions);
- a swarm the owner cares about where the first number is not a tenth but a quarter. The probe takes any
  `.torrent`.

**The shape, so that it does not have to be found again.** *Everything from here is design and not
measurement; nothing of it exists.*

- **The protocol is a state machine in common code, without a socket and without a clock** — a packet and a
  time in, packets and a next deadline out — as `UdpTrackerProtocol` is. Loss, reordering and a queue that
  fills are then a simulated link in `commonTest` under virtual time, and LEDBAT can be asserted.
- **One socket and one reader for the process, owned by `TorrentSet`**, shared with the DHT and told apart by
  the first byte. The socket stops being the DHT's: it is open when the DHT is off. The reader never
  suspends, because it reads for every peer: what D1 says about one reader parking on a full pool would stop
  them all.
- **To the connection above, a stream is a blocking channel.** `SocketPeerConnection` needs of its socket a
  read, a write, a read with a deadline, an end of output, a close and a remote address. Behind an interface
  of those six, framing, MSE, the queues and every rule about buffers (B-147) stay as they are. That
  interface is the first step and changes no behaviour.
- **Back-pressure becomes ours.** With TCP the kernel's window closes when a connection stops reading for want
  of a pooled buffer (D3). Here the advertised `wnd_size` has to say it, from a bounded buffer per stream that
  is counted in B-174's budget; outside it, a hundred streams with a megabyte each is a hundred megabytes nobody
  reserved.
- **One timer for the socket**, not one per stream, holding the nearest deadline.
- **What is lost.** A block arrives as a dozen datagrams and is copied once into its pooled buffer. A block sent
  cannot use `transferTo` (D5): it is read, cut and kept until it is acknowledged. An encrypted connection
  already pays the second (D15).
- **The packet size is fixed at first**, with fragmentation allowed. Discovering it needs `IP_DONTFRAGMENT`,
  and so `jdk.net` in the image. That a fixed size is good enough is a *hypothesis*.
- **Dialling: TCP and µTP together, the first to open wins**, rather than libtorrent's µTP first, which is the
  very cost measured above. Neither the double count in B-152's budget of dials nor its effect on a small
  router's table (B-118) has been looked at.
- **The order**: the interface; the state machine with its simulated link; the socket and both directions
  against libtorrent; then `ut_holepunch`. Dialling without accepting stays rejected (B-101).
- **It is accepted against libtorrent and not against itself.** D15 paid six iterations for that lesson, and
  §1.8 has the trap laid: a client that follows the BEP's diagram and numbers its first data packet one past its
  `ST_STATE` agrees with itself perfectly and never delivers a byte to anybody else.

**Rejected:**

- *A connected `DatagramChannel` per peer on the same port* (`SO_REUSEPORT`), which would give back one
  thread per peer and drop the 130 B. Windows has no such option, and Windows is where the owner's client runs.
- *`utp4j`, or libutp through the foreign memory API.* The first by B-101's reasoning, which its repository
  still bears out. The second puts a native library for each platform into a distribution that has none of its own, for
  the half of the work that common code can test best.

---

## 3. Risks and open questions

**Risk 1 — measured, and it did not happen.** Carrier pinning and compensation hiding a thread
explosion: the Debian download recorded **zero** `jdk.VirtualThreadPinned` events over 80 496
socket reads (§1.2b). The mitigation below stays, because it is what keeps it that way.

**Risk 1 (as originally written). Carrier pinning and compensation hide a thread explosion.** Mechanism: file I/O and
`transferTo` block carriers (§1.1); enough concurrent disk operations grow the carrier pool to
`maxPoolSize` and then queue. Mitigation: D4 (one writer) and D5 (uploads bounded by the choker);
`jdk.VirtualThreadPinned` and the carrier count recorded by JFR in M7's baseline, with a threshold
in the smoke test rather than a feeling.

**Risk 2. The buffer pool cap is also the throughput cap.** Mechanism: every in-flight request
holds one 16 KiB buffer; `peers × pipeline depth × 16 KiB` is the pool's working set, and a pool
that is too small starves the pipeline. Mitigation: the picker reads the pool's free count before
issuing requests, the default cap is derived from the measured pipeline depth in M4, and the
config exposes both numbers so a measurement can move them.

**Risk 3. An AOT cache that fails to map fails silently.** Mechanism: §1.2 — a flag mismatch
produces a warning and a normal, slow start. Mitigation: the distribution's smoke test runs the
launcher with `-Xlog:aot=info` and asserts `Using AOT-linked classes: true` with no `[error` from
`aot`; a cache that does not map fails the build that would ship it. This used to say it asserts
the *Opened AOT cache* line; it cannot, because the VM prints that before it refuses a stale cache
(§1.3h, B-163).

**Risk 4. Phase 2's wasmJs target cannot be a BitTorrent peer.** Mechanism: a browser has no TCP
or UDP sockets; the wire protocol is TCP. A wasmJs *engine* is therefore impossible; a wasmJs *UI*
is possible only against an engine running elsewhere. Mitigation now: the engine's API is a
`StateFlow` of session state plus a command channel — a shape that can be put behind a WebSocket
without redesign. The decision — the JVM headless client is the backend, the browser build is its
client — was taken by the owner on 2026-09-05 and is recorded under
[Open question 4](#3-risks-and-open-questions), so that nobody designs the UI against an engine
that cannot exist.

**Risk 5. Data the page cache had at a crash is lost, and the resume file is the only map.**
Mechanism: D4 defers `force()`. Mitigation: the resume file records hashed pieces only, is written
atomically, and start-up re-hashes every piece the resume file does not vouch for. The cost is
re-hashing after an unclean exit, which is bounded by how often the resume file is written — a
knob, measured in M6.

**Risk 6. Windows is not tested in phase 1.** Positional writes, `SPARSE` and `ATOMIC_MOVE` behave
differently there and nothing in phase 1 runs on it. *It came due for `SPARSE`* (§1.3a, second
correction, B-146): the option never applied on Windows, and a large torrent stalled on it. Mitigation: it is said here and in the CLI
service document rather than implied by "JVM"; the CI matrix grows when there is a Windows user.
*The matrix grew* ([B-188](../backlog/B-188-ci-runs-the-engine-tests-on-windows.md), 2026-11-09): this
risk said nothing runs on Windows; since then `ci.yml` has a `windows-latest` job running `check` —
ktlint and every test — for `:engine`, `:wire`, `:swarm`, `:control` and `:cli` on each pull
request and push to `main`. B-146's `aFreshFileIsSparseOnWindows` runs there, and opening without
`CREATE_NEW` turns the job red. What stays untested on Windows is `:ui` (its goldens are a mac's
rasteriser) and the packaged window, which only `distributions.yml` starts, on dispatch.

**Risk 7. Peers close the connection on a request larger than 16 KiB** (§1.5). Mitigation: the
request size is a constant, the last block of a torrent is computed, and the codec test suite has
a scenario for the last block of the last piece.

**Risk 8. The first bytes a stranger can send arrive at code written for this machine.** Mechanism:
§1.7 — a snapshot before a word, a thread per connection, an array of a claimed length. A device that
is on the network and not paired could read the list or take the client's memory, in a window whose
heap is 64 MB. Mitigation: before a connection has proved itself it is held to a frame of a few
kilobytes, a few seconds and a small number of its kind, and gets nothing but a refusal; [B-199](../backlog/B-199-the-listener-refuses-everything-unpaired.md)
is accepted by a test that connects from a non-loopback address and tries each.

**Risk 9. A sleeping phone stops everybody's snapshots.** Mechanism: §1.7 — blocking writes, one
coroutine. A phone that sleeps keeps its connection and stops reading; the write blocks when the
kernel's buffer is full. Mitigation: each connection is written from its own side, holding the newest
snapshot and not a queue, and one that takes no byte for some seconds is closed; tested with a client
that never reads beside one that does.

**Risk 10. The walk goes in by the wrong door.** Mechanism: an emulator's usual address for its host
is loopback, where no token is needed (§1.7), so a walk would pass over a listener that checks
nothing. Mitigation: every acceptance that names a phone uses the computer's address on the network,
and says which address it used; and since the network listener asks everybody for a token (D18), the
wrong way in is refused rather than waved through.

**Open question 1. Does the seeding path need mmap at all?** Hypothesis: no — D5's `transferTo`
saturates a home uplink with five unchoked peers. Settled in M7 by measuring upload throughput and
carrier occupancy; the mmap implementation is written only if the hypothesis is refuted.

**Open question 2. What heap does the engine need?** ~~Hypothesis: under 256 MB with compact
headers for a hundred peers across ten torrents, because the data lives off-heap (D3).~~
**Answered** in M7 (§1.2b, §1.2c, §1.2d): 6–8 MB live for one torrent at 24 peers, unchanged
whether the heap is 256, 128 or 64 MB. The launcher sets `-Xmx128m`, which is where total pause
time is lowest and resident memory is 180 MB. The hypothesis's own case — a hundred peers across
ten torrents — remains unmeasured, because phase 1 downloads one torrent at a time.

**Open question 3. v2 and hybrid torrents (BEP 52).** Hypothesis: phase 1 handles v1 and reads
hybrid torrents through their v1 info dictionary; v2's SHA-256 piece layers are a second `Hasher`
and a second verification path behind the same `Storage`. Settled when the first hybrid torrent
fails to load — the backlog item is open and low priority on purpose.

**Open question 4 — settled 2026-09-05.** What does a browser UI talk to? The owner's answer:
**the JVM headless client is the backend, the wasmJs build is a client of it** — the same Compose
UI compiled for desktop (in-process engine) and for the browser (engine behind a socket). Not
WebRTC peers, not a browser-side engine. Two consequences for phase 1: the CLI grows into a
headless service in phase 2 rather than being replaced, and the engine's `StateFlow` + command
channel is a wire contract in waiting, so it must stay serialisable — no platform types, no
callbacks — from the first version ([B-40](../backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md)).

**Open question 5 — settled 2026-09-05, in M2.** Is `ScopedValue` worth having at all? No, and for
a firmer reason than the hypothesis had. The exemption in D2 assumed a reader loop that never
suspends; the reader suspends on pool acquisition, so a binding would not survive it. Nothing in
the engine uses `ScopedValue`, and [B-42](../backlog/B-42-scopedvalue-in-the-reader-loop.md) is
dropped rather than done.

**Open questions 6, 7 and 8 were the owner's**, and all three are answered:

**Open question 6 — settled 2026-12-24.** Where does a person get the phone's app, and what signs it? The owner's
answer: **a person builds it** ([remote](../services/remote.md) §3 has the command), so it is signed with that person's own key
and nothing is published. [B-212](../backlog/B-212-an-apk-a-person-can-install.md) is dropped.

**Open question 7 — settled 2026-12-23.** Which port does the listener take by default, and may the person
change it? The owner's answer: **6890 stays**, the brief's number. A person changes it in
`<config>/remote/instance.properties` and nowhere in the window. The phones remember the port, so a change
means pairing them again. It is one above the range peers are listened for on (6881–6889); whether that is a
reason to avoid it was not checked.

**Open question 8 — settled 2026-12-24.** Does a `magnet:` link or a `.torrent` opened on the phone start the app at its
add screen in the first version? The owner's answer: **yes**. It is a manifest entry and a second way into one screen:
[B-238](../backlog/B-238-a-link-or-a-file-opened-on-the-phone.md).

**Open question 9 — settled 2026-12-23, by the analysis of the feature (D21): a second list.** What does a magnet that is still being fetched look like on
the wire? `TorrentState` has no field for it, and it is worse than the brief thought: the window's own
fetches are not in the `TorrentSet` at all, so they are not in a snapshot under any description
(§1.7). Settled by [B-216](../backlog/B-216-the-backend-fetches-a-magnet.md).

**Open question 10 — settled 2026-12-23: its own (D20).** Is the phone's theme `ui`'s `theme` package moved to a
module both can depend on, or its own? The brief made it depend on whether that package imports the
engine. It does not (§1.7). It does import a desktop UI kit and a palette library, so sharing means
taking the Material half apart from them. Settled by [B-203](../backlog/B-203-the-module-the-phone-s-app-is.md),
with the minimum Android version.

**Open question 11.** What does this client's upload do to the rest of its owner's line, beside a µTP
client's and beside its own upload cap? It is the reason µTP was invented and nothing here has measured it
(D14, D23). It needs a line that can be saturated and somebody who agrees to have it saturated.

---

## 4. What happens next

The order of work and the acceptance criteria live in [backlog.md](../../backlog.md). Phase 1 is
eight milestones, in dependency order: the build and its gates (M0), bencode and metainfo (M1),
the wire codec and the virtual-thread transport (M2), storage (M3), an end-to-end download (M4),
seeding (M5), resume (M6), and the measurements that turn this document's hypotheses into numbers
(M7). Phases 2 and 3 are one stage of placeholders each, so that the questions above are asked
before their code is written.

The phone remote (D17 to D20) is four stages of its own, `remote-0-ground` to `remote-3-out`. The
second is analysed and the third is not: its items are provisional until the first feature is walked.

The first thing to nail down is M2's codec, because every scenario in every feature document is
phrased in its terms — message ids, block sizes, handshake bytes — and the codec is the one part of
the engine whose correctness is fully decidable from the BEP text alone.

---

## 5. The brief, and where the research departs from it

The brief is a list of JDK 25 and Kotlin techniques with the expected gains. Most of it survives
verification unchanged; the departures are listed so that nobody restores the original wording by
accident.

| Brief said | Research found | Where |
|---|---|---|
| `ScopedValue` instead of `ThreadLocal` for the session context | bindings are per thread and do not survive a coroutine's suspension; the reader loop that was to be the exemption suspends too, so `ScopedValue` is not used at all and `CoroutineContext` carries the session | D2, Open question 5 |
| FFM mmap for seeding, "read straight from the page cache" | `transferTo` is the kernel's zero-copy path with the same copy count and no unmapping; mmap is a hypothesis for start-up hashing | D5 |
| Generational ZGC *or* G1 | G1 + compact headers for phase 1, because the AOT cache is bound to the collector and the heap is small; ZGC measured in M7 | D6, §1.2 |
| `-Xjvm-default=all` | deprecated since Kotlin 2.2.0; `-jvm-default=no-compatibility` | §1.4 |
| Kotlin 2.2+ | 2.4.10 is current; Java 25 bytecode needs 2.3.0 or later anyway | §1.4 |
| `when` with guards "compiles to `tableswitch`" | constant `when` does; guards do not; the codec uses the former and the claim is checked with `javap` in M2 | §1.4 |
| `jlink` + `jpackage` via the Compose plugin | phase 1 has no Compose; a `jlink`ed runtime (32 MB measured) plus jars, `jpackage` in phase 2 | D10, §1.3 |
| `-XX:+UseCompactObjectHeaders`: "minus 10–20 % heap" | JEP 519's numbers are 22 % on SPECjbb2015; this project's number is Open question 2 | §1.1, D6 |
| Sparse files via `SPARSE` instead of preallocation | the option is ignored on Unix, where files are sparse anyway; kept for Windows | §1.1 |
| AOT cache "JEP 514/515" | works on 25.0.2 with G1, ZGC and compact headers, each needing its own cache; the silent fallback is a risk with a mitigation | §1.2, Risk 3 |

What survives as written: virtual thread per peer on a blocking `SocketChannel`; coroutines with
`Channel`/`select` for orchestration; the 16 KiB direct buffer pool and the socket → disk path;
`value class` ids and primitive arrays; in-place parsing of `piece`/`request`; `MessageDigest` with
one instance per hashing thread; whole-piece hashing on a `limitedParallelism(cores)` dispatcher;
one timer per session; one writer with gathering positional writes; deferred `force()`; atomic
resume files; `StateFlow` for the UI; `kotlin.time.Duration`; K2; JFR. Vector API and Valhalla are
not taken, as the brief says.

### The phone remote's brief

The brief of 2026-12-23 was read against the code before anything was drafted from it. What it says
about the product stands; these are the places where the code says otherwise.

| Brief said | The code or the platform says | Where |
|---|---|---|
| `addMagnet` is an existing request | it is in the contract and always refused | §1.7, D17 |
| with accepting remotes off the client listens on loopback only, "as `serve` does today" | true of `serve`. The window listens on nothing that speaks `:wire`, so off means it opens no socket at all | §1.7 |
| a snapshot older than the newest one seen is dropped | only within one connection: the count starts again with the backend | §1.7 |
| a duplicate is refused with "this torrent is already in the list" | the set says `this set already has <name>`; the rule that the backend's sentence is shown unedited wins over the sample | §1.7 |
| the entry is "Settings → Remote control" | there are no pages in the settings; it is a section of the one screen | §1.7 |
| no light variant, the design is dark only | the window has a second kit and light skins; the phone is dark only | §1.7, D20 |
| the phone must allow cleartext on Android | and ask for the local network, if it targets API 37 | §1.7, D20 |
| a restart keeps the devices, for the window and for `serve` | the devices, yes; `serve` itself forgets its torrents and its limits at every restart, and can run beside a window over the same configuration directory | §1.7 |
