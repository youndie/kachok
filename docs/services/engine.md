---
id: engine
title: engine (Kotlin Multiplatform library module)
type: service
module: engine
tech_stack: [Kotlin 2.4 Multiplatform, kotlinx.coroutines 1.11, JDK 25 (jvm target)]
owner: unassigned
depends_on:
  - BitTorrent trackers (HTTP and UDP)
  - BitTorrent peers (TCP)
publishes:
  - "engine-jvm.jar (consumed by :cli only; not published to a Maven repository)"
---

# engine

## 1. Responsibility

Everything a BitTorrent client does that is not a user interface: decoding metainfo, talking to
trackers, the peer wire protocol, choosing pieces, choking peers, verifying and storing data,
resuming. It owns the **session state** — one `StateFlow` per session, conflated, which is the only
thing a UI or a CLI reads — and the **command channel**, which is the only way anything outside
the module changes that state.

It deliberately does **not** own: argument parsing, printing, configuration files, the choice of
JVM flags, or any I/O primitive on its own — the common code sees interfaces
(research [D7](../research/research-architecture.md#d7-two-modules-now-and-the-phases-are-seams-not-stubs)),
and the JVM implementations behind them live in this module's `jvmMain` source set but are handed
in by the caller.

It also does not own a network listener's *policy*: which port to bind, whether to accept incoming
connections at all, is the caller's configuration. The engine implements BEP 3's 6881–6889 probe
when asked to.

## 2. API contracts

The engine has no HTTP surface. Its contracts are:

* **Inbound:** the public Kotlin API of `commonMain` — `explicitApi()` is on, so every public
  declaration is deliberate. The entry point will be a `Session` factory taking the I/O
  implementations and a configuration; today the public API is the three id value classes in
  `Ids.kt`.
* **Outbound, external:** BEP 3 (peer wire, HTTP tracker), BEP 23 (compact peers), BEP 15 (UDP
  tracker), later BEP 10/9/11 (extensions), BEP 5 (DHT). The facts the code relies on are in
  research [§1.5](../research/research-architecture.md#15-the-protocol-from-the-specifications).

## 2a. Code anchors

What exists on `main` today:

| File | What is there |
|---|---|
| `engine/build.gradle.kts` | the one target (`jvm()`), `jvmDefault = NO_COMPATIBILITY`, the release-only assertion flags |
| `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/Ids.kt` | `InfoHash`, `PeerId`, `PieceIndex` — the value classes every other type is phrased in |
| `engine/src/commonTest/kotlin/io/github/youndie/kachok/engine/IdsTest.kt` | the size checks |
| `.../engine/bencode/` | the codec: `BValue`, the strict decoder that records source byte ranges, the canonical encoder |
| `.../engine/metainfo/` | `Metainfo`, `TorrentFile`, and the parser that hashes `info` from its source bytes |
| `.../engine/platform/Sha1.kt` + `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/platform/Sha1.jvm.kt` | the one-shot SHA-1 primitive, `expect`/`actual` |
| `.../engine/wire/` | `Handshake`, the sealed `Message`, `PeerWire` — framing, the identifier table, in-place `piece` decoding |
| `.../engine/peer/Peer.kt` | `PeerAddress`, `Block`, `PeerEvent`, `PeerConnection` — what the session is allowed to know about a connection |
| `.../engine/runtime/TorrentSet.kt` (jvmMain) | several torrents in one process: one listener that reads a handshake before it routes it, one DHT, one dispatcher, where their resume records live when that is not beside the files (B-150), and the client's own limits and download queue (B-151) |
| `.../engine/runtime/SharedRateLimit.kt` (jvmMain) | one rate limit spent by every session of a set, locked, and refilled by the clock rather than by any session's tick (B-151) |
| `.../engine/choke/RateBudget.kt` | what a session spends bytes from, and `BothBudgets` — its own bucket and the client's, spent together (B-151) |
| `.../engine/peer/ConnectionBudget.kt` | the slots a session takes for a dial and for a connection, from the client's caps (B-152) |
| `.../engine/runtime/SharedConnectionBudget.kt` (jvmMain) | the set's count of connections and dials in flight against its two caps, behind one lock (B-152) |
| `.../engine/picker/PieceBudget.kt` | the blocks a torrent may hold for the pieces it has begun, asked before a piece begins and given back when it closes (B-174) |
| `.../engine/runtime/SharedBlockBudget.kt` (jvmMain) | the set's blocks for started pieces, split from the VM's direct memory, with a fair share per torrent holding or asking (B-174) |
| `.../engine/runtime/TorrentRuntime.kt` (jvmMain) | one torrent, wired: every interface above meets its JVM implementation here, and both surfaces call it |
| `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/io/BufferPool.kt` | the capped pool of direct 16 KiB buffers and its `PooledBuffer` handle; a torrent's pool lends from the set's (B-174) |
| `.../engine/io/EngineDispatchers.kt` | the virtual-thread dispatcher every coroutine in the engine runs on |
| `.../engine/io/SocketPeerConnection.kt` | one peer, one blocking `SocketChannel`, one virtual thread; `connect` and `accept`, blocks read straight into pool buffers, and a block the session never took goes back to the pool (B-147) |
| `.../engine/io/PeerListener.kt` | the 6881–6889 probe and the accept loop |
| `.../engine/io/SocketPeerDialer.kt` | the `PeerDialer` the session dials through |
| `.../engine/io/BlockSource.kt` | where a connection serves blocks from — required, `FileStorage` for a torrent and `NoBlocks` for a metadata fetch (B-110) |
| `.../engine/storage/PieceLayout.kt` | piece and block to file spans, by cumulative offsets |
| `.../engine/storage/PieceHasher.kt` | the interface a piece is verified through, before it is written |
| `.../engine/storage/BlockWriter.kt` | the single writer: blocks in, verified pieces out, buffers back to the pool |
| `.../engine/storage/Storage.kt` | where a verified piece goes |
| `.../engine/storage/FileStorage.kt` (jvmMain) | one gathering write per file span, and the `SpanSink` seam that makes the call count assertable |
| `.../engine/picker/Bitfield.kt` | which pieces something has, as a `LongArray` in BEP 3's bit order |
| `.../engine/picker/PiecePicker.kt` | rarest-first with strict priority, the started-piece bound, endgame, and before it an idle peer taking over a slow peer's blocks: at once when it is measurably faster (B-268), after ten seconds when not (B-175) |
| `.../engine/choke/Choker.kt`, `RateMeter.kt` | BEP 3's ten-second pass and optimistic unchoke, over a rolling rate window |
| `.../engine/resume/ResumeRecord.kt` | what survives a restart, bencoded, and the store interface |
| `.../engine/resume/FileResumeStore.kt` (jvmMain) | a temporary sibling and an `ATOMIC_MOVE`; a record left where it used to be kept is read and removed after the first good save (B-150) |
| `.../engine/resume/StartupVerifier.kt` | what is already on the disk, before a peer is dialled |
| `engine/src/jvmTest/kotlin/io/github/youndie/kachok/engine/storage/UploadPathBench.kt` | `transferTo` against a mapped segment on real sockets — research §1.3c |
| `.../engine/choke/TokenBucket.kt` | the upload and download rate limits, spent by bytes and refilled by the timer |
| `.../engine/wire/Message.kt` | the wire's messages, BEP 3's and BEP 6's `suggest` / `have all` / `have none` / `reject` / `allowed fast` |
| `.../engine/wire/MetadataMessage.kt` | BEP 9's dictionary and the block that follows it with nothing in between |
| `.../engine/metainfo/MetadataAssembly.kt` | the info dictionary arriving in blocks, hashed before it is read |
| `.../engine/metainfo/MetadataFetcher.kt` | the session before the session: announce, dial, handshake, ask, verify |
| `.../engine/dht/NodeId.kt` | 160-bit ids, XOR distance, and what a bucket is |
| `.../engine/dht/Krpc.kt` | BEP 5's three message shapes and four queries, on this project's bencode |
| `.../engine/dht/RoutingTable.kt` | buckets by common prefix, eviction by failure |
| `.../engine/dht/Dht.kt` | bootstrap, the walk towards its own id that fills the table, the iterative `get_peers` lookup, `announce_peer` |
| `.../engine/dht/Responder.kt` | the answers to `ping`, `find_node`, `get_peers` and `announce_peer`; tokens and the peers announced here |
| `.../engine/utp/UtpRefuser.kt` | the `ST_RESET` that answers a µTP SYN, and how many a second; there is no µTP here beyond it |
| `.../engine/io/DatagramKrpcTransport.kt` (jvmMain) | one socket for the whole DHT, multiplexed by transaction id, answering the queries that arrive on it |
| `.../engine/wire/PexMessage.kt` | BEP 11's `added` / `dropped` delta |
| `.../engine/peer/CompactPeers.kt` | BEP 23's six bytes, shared by both trackers and by peer exchange |
| `.../engine/wire/ExtensionHandshake.kt` | BEP 10's `m` dictionary: what a peer can do and the id it wants each extension sent under |
| `.../engine/tracker/Tracker.kt`, `TrackerProtocol.kt` | the announce model, the query string and the response parsing — both peer encodings |
| `.../engine/tracker/UdpTrackerProtocol.kt` | BEP 15's two requests, three replies and retransmit schedule, without a socket |
| `.../engine/tracker/TrackerClientByScheme.kt` | which transport a tracker URL goes to |
| `.../engine/tracker/HttpTrackerClient.kt` (jvmMain) | the GET, blocking on a virtual thread |
| `.../engine/tracker/UdpTrackerClient.kt` (jvmMain) | the connect/announce exchange on a `DatagramSocket`, with BEP 15's retransmits |
| `.../engine/session/SessionState.kt` | the state a UI reads, the commands it sends, and every knob with what it trades |
| `.../engine/session/Session.kt` | the orchestrator: peers, tracker loop, writer, one timer, all under one `SupervisorJob` |
| `.../engine/hash/MessageDigestPieceHasher.kt` (jvmMain) | SHA-1 on a bounded dispatcher, with a pool of digests and the `JvmBlock` seam |
| `.../engine/storage/DownloadedFiles.kt` (jvmMain) | a removed torrent's files deleted, and the folders of its own they leave empty — never the folder it was saved into; the window, the MCP server and a move all prune through it (B-191) |
| `.../engine/storage/FileSet.kt` (jvmMain) | the torrent's files, created `CREATE_NEW` + `SPARSE` (the only open that makes a file sparse on Windows, B-146), sized with `setLength`, and kept open for positional writes; what it had made is deleted when it cannot open them all (B-241) |
| `engine/src/commonTest/kotlin/io/github/youndie/kachok/engine/` | 169 tests across every package; the session's nine run entirely on fakes; the fixtures are embedded strings, because a KMP test source set has no resources |

The layout the backlog builds toward, under `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/`
(a directory appears when its first backlog item lands; none of these exist yet):

| Directory | What goes there | Backlog |
|---|---|---|
| `peer/` | one peer's state machine on top of the connection: choke/interest flags, pipeline, rates | [B-17](../backlog/B-17-session-orchestrator.md) |

and under `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/`:

| Directory | What goes there | Backlog |
|---|---|---|
| `storage/` | the `transferTo` read path for uploads, beside the writer already there | [B-20](../backlog/B-20-upload-read-path.md) |
| `tracker/` | trackers reached some other way: BEP 5's DHT is a third transport behind the same interface | [B-35](../backlog/B-35-dht.md) |

## 3. How it is built

Three shapes are decisions rather than accidents; each is argued in the research and only
summarised here.

* **One dispatcher, virtual threads underneath.** The root `CoroutineDispatcher` wraps
  `Executors.newVirtualThreadPerTaskExecutor()`; hashing runs on `limitedParallelism(cores)` of the
  same dispatcher; the writer is one coroutine. Each peer is one coroutine whose reader is a
  blocking loop on a blocking `SocketChannel` — a virtual thread parks on socket I/O, so this scales
  to thousands of peers with no selector code — measured at **8 platform threads for a thousand
  parked connections** (research §1.2a). The reader suspends in exactly one place, taking a pool
  buffer, and that suspension is the back-pressure
  ([D1](../research/research-architecture.md#d1-one-virtual-thread-dispatcher-blocking-io-inside-it-coroutines-above-it)).
* **A block is a pooled direct buffer, from socket to disk.** The `piece` payload is read into a
  16 KiB direct buffer from the pool and that buffer — not a copy — is what the writer hands to
  `FileChannel.write(ByteBuffer[], …)`. A peer that cannot get a buffer stops reading; that is the
  back-pressure ([D3](../research/research-architecture.md#d3-a-pool-of-16-kib-direct-buffers-is-the-unit-of-everything)).
* **Verify, then write, from one writer.** A piece is hashed from its buffers on the hashing
  dispatcher and written only if the hash matches; file I/O blocks a carrier thread (the JDK
  compensates rather than unmounts), so it is confined to one coroutine
  ([D4](../research/research-architecture.md#d4-one-writer-a-queue-of-blocks-and-one-gathering-write-per-piece)).

Session context is a `CoroutineContext.Element`. `ScopedValue` is not used in coroutine code;
research [D2](../research/research-architecture.md#d2-scopedvalue-is-allowed-in-the-blocking-loops-only-deviation-from-the-brief)
says why.

* **A move is a restart somewhere else.** `TorrentSet.move` stops the torrent — the stop flushes and
  writes the resume record — moves every file *and the record* with `Files.move` (a rename on one
  volume, a copy and a delete across two), and opens the torrent again at the new directory with
  its tiers and order as they stand. The start-up check there trusts the record the way it does
  after a restart, so nothing it vouches for is hashed again. It refuses before touching anything
  when a target file exists, another torrent owns the path, or the volume is short of room; a
  failure part-way puts the moved files back and reopens the torrent where it was. The row stays in
  `torrents` for the whole move, stopped. Found on the way: `runtime.paths + path` adds the
  path's *name elements* to the list, because a `Path` is an `Iterable<Path>` — the record was
  silently left behind until it was `+ listOf(path)`
  ([B-134](../backlog/B-134-move-a-torrent-s-data.md)).

## 4. Dependencies

| Kind | Name | What for |
|---|---|---|
| Library | `kotlinx-coroutines-core` 1.11.0 (from the shared `wip` catalog) | dispatchers, `Channel`, `select`, `StateFlow` |
| Library | `kotlin-test`, `kotlinx-coroutines-test` | tests |
| External | HTTP and UDP trackers | announces (BEP 3, BEP 15) |
| External | peers over TCP | the wire protocol |
| JDK | `java.base` (`java.nio.channels`, `java.security.MessageDigest`, `java.lang.foreign` later) and `java.net.http` | the `jvmMain` implementations |

No Ktor, no serialization library, no DI framework in phase 1 — research
[D8](../research/research-architecture.md#d8-http-tracker-announces-use-javanethttp-in-phase-1).

## 5. Infrastructure and deploy

None of its own. The module is consumed by [cli](cli.md) and is not published to a Maven
repository; `sborka.publish` is deliberately not applied.

## 6. Local setup

```bash
./gradlew :engine:jvmTest
```

Nothing else has to be running: `commonTest` is pure Kotlin, and the JVM implementations will be
tested against fakes and local sockets. `./gradlew build` runs the same plus ktlint; the check that
every declared `@Test` actually executed comes from `sborka.test`.

### Replaying download startup

```bash
./gradlew :engine:jvmTest --tests '*SwarmRampTest' --info
./gradlew :engine:swarmBench -PbenchArgs="101 164"
./gradlew :engine:swarmBench -PbenchArgs="101 164 64 32"
```

The benchmark takes the first and last random seeds, then optional limits for simultaneous dials
and requests per peer. It uses no sockets. The real session, connection and piece budgets, picker
and writer run on a virtual clock. Disk, digest, tracker and the remote endpoints are test doubles.
The simulated link charges each request a round trip and serialises arriving blocks at its own rate.
For each shuffled 1,000-address swarm the tracker returns 80 addresses immediately and the rest
arrive ten seconds later. Each `trial` row contains the seed and cumulative completed MiB for
seconds 1 through 60. The intervening rows report connection and queue counts every five seconds.
Compare the same seeds and the same simulated times. Changing limits on the same binary isolates
those limits. A historical comparison requires the historical engine as well.

## 7. Configuration

The products pass the client limits through `SetOptions` and per-torrent choices through
`RuntimeOptions`. `SessionConfig` holds the session defaults. The recommended limits are 200
connections including up to 96 simultaneous outgoing attempts shared across downloads. With a
positive dial limit the set also paces starts with a 30-token bucket refilling at 30 per second.
Retries and completed torrents can start dials only while fewer than 20 attempts are in flight
across the client. Explicitly choosing zero leaves the corresponding cap off. The desktop can set
`autoPortMapping=false` to skip automatic NAT-PMP and UPnP requests for TCP and UDP.

## 8. Quirks

* **The module has one target and says so.** `engine/build.gradle.kts` declares `jvm()` only. The
  Android, iOS and wasmJs targets of later phases are absent, not commented out — a target without
  an implementation is either a compile failure or a stub that lies.
* **`-Xno-param-assertions` and `-Xno-call-assertions` are release-only.** They are added when the
  build runs with `-Pkachok.release`; a plain `./gradlew build` keeps the null checks. Both builds
  are green on 2026-09-05.
* **The listener sets `SO_REUSEADDR`.** Without it a port this client used a minute ago cannot be
  taken again while its old connections sit in `TIME_WAIT`, and a restarted client announces a
  different port than the one peers remember.
* **A blocked `transferTo` is ended by `shutdownOutput`, and by nothing else that is safe.**
  Closing the socket leaves the writer inside it; closing the file channel or interrupting the
  writer hangs the *caller*. Measured the same on macOS and Linux (research §1.3d), which is why
  `SocketPeerConnection.close` shuts the output down first and why the order is not cosmetic.
* **Plaintext uploads normally use `FileChannel.transferTo`.** A zero return on a blocking
  channel switches to a buffered copy for just the unsent part of that span. A short read or
  a socket that makes no progress terminates the upload. The zero-return test checks both the
  offset and that the writer cannot spin.
* **The session confines its own state to one thread, and must.** The peer table, the picker and
  every `PeerLink` are plain mutable structures; the engine's dispatcher runs coroutines on as many
  carriers as the machine has. `Session.start` takes `limitedParallelism(1)` of the caller's
  dispatcher for its own coroutines and does its one blocking call — the dial — elsewhere. A single
  test dispatcher hides the absence of this completely.
* **A collection iterated across a suspension point is racy, single-threaded or not.** Coroutines
  interleave at suspension points exactly as threads interleave anywhere, so every loop that sends
  to each peer iterates a snapshot. The symptom otherwise is an intermittent
  `ConcurrentModificationException` from code that looks sequential.
* **A block owns a pool buffer until somebody releases it, on every path.** The connection's
  incoming queue releases a block whose send was cancelled or met a closed queue, and the session
  drains the events it left unread when a peer's loop ends. A buffer lost on either path is lost
  for the life of the torrent, and a pool that loses them one at a time stops every download of the
  process at once, with peers connected and requests out (B-147). A second copy of a block is
  dropped by the session when the picker says it was received already, not only when its piece is
  verified: the writer may have completed the piece in between, and the copy would start an entry
  nothing completes (B-148).
* **A connection ending is an event, never a thrown exception.** `SocketPeerConnection` reports
  `PeerEvent.Closed` and does not rethrow: under a `SupervisorJob` a throw goes to the platform's
  uncaught-exception path, and the commonest cause is our own `close()`.
* **`catch (Exception)` around a suspending call swallows cancellation.** Every such catch in this
  module rethrows `CancellationException` first; a peer that cannot be cancelled outlives its
  session.
* **A gathering write is aimed by moving the channel's position**, because the JDK has no
  `write(ByteBuffer[], long)`. Correct only while exactly one coroutine writes; a second writer
  would corrupt the file layout, not merely the thread budget.
* **A `ThreadLocal` is not a reuse mechanism under virtual threads.** One per thread means one per
  task when threads are per task; the hasher pools its digests to the dispatcher's parallelism
  instead. Anything else in this engine tempted to cache per thread has the same problem.
* **A file is sized with `setLength`, never by writing past its end.** The two look
  interchangeable; measured on APFS the second allocates the whole file, which is the
  preallocation the design refuses (research §1.3a).
* **An unknown message identifier closes the connection.** `PeerWire.decode` throws on one rather
  than ignoring the frame: a peer should not send what the handshake did not negotiate, and
  ignoring unknown frames would hide a framing bug of ours as "some messages are dropped". The
  interoperability cost is real and is paid deliberately.
* **A `.torrent` is input from a stranger, and `MetainfoParser` treats it as one.** Path
  components that are empty, `.`, `..`, or that contain a separator are refused at parse time, so
  no code below has to remember that a torrent can ask to be written outside its own directory.
* **The client's limits are one budget, not one per torrent** (B-151). Every session spends from its
  own bucket and from the set's `SharedRateLimit` together; a per-torrent limit times the torrents
  running is not a limit. The shared one is locked and refills from the clock, because eleven
  sessions each adding a tick's worth would be eleven times the rate.
* **A dial is a connection from the moment it starts** (B-152). It takes a slot of the client's
  connection cap and one of its dials-in-flight cap; a failed dial gives both back, a successful one
  only the dial slot, and the connection's goes back when it closes. Each transferring torrent's
  share of the cap is sent to it as `Command.Share`; the session keeps the smaller of that and its own
  `maxPeers` and closes the excess at once, choking and slowest peers first. The dials in flight are
  shared out the same way (B-154): the client's cap alone went to whichever session asked first.
* **New senders start with four requests.** With unlimited download speed, the useful rate
  over the last two seconds buys another two seconds of work. It has to be more than a round
  trip, or the window of a distant peer never grows: at half a second a simulated seed one
  second away gave 6 MiB in a minute, at two seconds 41. Both the configured ceiling
  (48 by default) and the peer's advertised positive `reqq` apply. Rate-limited downloads use
  the existing token budget. A nearly finished piece can get one early backup per missing block
  after three seconds, for at most eight blocks and at most one sixteenth of that piece.
* **A torrent's share limits whom it looks for, not who finds it.** A peer that dials us is let in
  by the client's cap alone. Our own dial that finishes into a full table is closed, unless it
  replaces a connection to the same peer: that tie is decided first (B-111).
* **A full table can still try a new address.** Once per optimistic pass the session can trade
  one idle or consistently slow outgoing connection for an untried address. A choked seed gets
  three minutes unless the whole table has been silent over the rate window with no download
  limit. In that case the session can try one replacement after 30 seconds. A sender gets at
  least 30 seconds from its first request and must be slow in both rate windows. The session
  protects the sole source of any missing piece and peers receiving uploads. A pause keeps
  recent productive outgoing addresses in memory for the next resume.
* **The block memory is one budget for the client** (B-174). Each torrent's window is still derived
  from its own peers, but every piece is reserved whole from the set's `SharedBlockBudget` before it
  begins, and every torrent's pool lends from the set's one pool of direct buffers. Both are split
  once from `-XX:MaxDirectMemorySize`: three quarters for blocks, of which a block per connection is
  kept out of the reservations for reads in progress. Without it three torrents' windows summed to
  more than the VM had, and every torrent stood still at 140 MiB on loan of 192 MiB with its pieces
  half in memory. A refused piece is asked for again on the session's tick, because the room comes
  from another torrent.
* **A piece does not wait on its slowest peer until the endgame** (B-175). Under the budget a
  torrent holds few pieces open, and once every block of them is on some peer's queue the rest of
  its peers have nothing to ask for. A peer the picker would give nothing to takes a block whose
  every request is older than `STRAGGLER_MILLIS`, and the slow peer is cancelled when the first copy
  arrives. A cancel takes the request out of the slow peer's `outstanding` at once and is
  remembered, so the copy or reject that may still follow is not counted twice.
* **A fast peer does not wait those ten seconds: it steals** ([B-268](../backlog/B-268-a-fast-peer-steals-from-slow-ones.md)).
  The picker keeps each peer's queue — the blocks it owes, in order, and the rate it gives now
  (`RateMeter.pace`) — so it knows how far off every block is. A peer that would come away short takes
  the blocks that are more than `STEAL_MARGIN_MILLIS` plus twice its own wait away, oldest piece first
  and from its end. One thief per block; the owner is cancelled when the copy arrives. A peer nobody
  has measured steals nothing, and keeps what it owes for three seconds. Stealing only happens when
  the window is full, and stops by itself on a saturated line, where the fast peer's own wait grows.
* **A command that fails is that command's failure.** The loop goes on to the next one and `sessionError` says
  which failed, unless it says something already; a stop ends the session whatever fails in it
  ([B-243](../backlog/B-243-a-torrent-removed-without-its-disk-comes-back.md)). `TorrentSet.remove` with
  `forgetProgress` waits for that stop for ten seconds and then cancels the session, because the record is
  deleted next and nobody may write it after that.
* **Queued is not paused.** The set's queue holds a torrent with `Command.Queue`, which pauses it
  and publishes `queued` rather than `paused`; a person's pause wins over it, a resume does not jump
  it, and a torrent that would have to wait is started held, so it never announces first. Turns go
  in the order torrents were added; a lowered limit holds the newest.
* **A rate limit is applied by not asking, never by reading slowly.** Reading slowly does not stop
  a peer sending — the bytes reach the kernel either way — and writing slowly blocks a virtual
  thread inside a socket write. A block never requested is never sent, and a `request` left
  unanswered costs the peer a timeout and nothing else.
* **The limit is one budget for the session, not one per peer.** A per-peer limit multiplied by
  however many peers happen to be unchoked is not a limit, and an uplink is shared.
* **A throttled download would stall without the timer.** Requests are normally issued when a block
  arrives, and no block arrives while nothing is asked for; the tick that refills the budget is
  also what asks every peer for more.
* **The connection count would fall without the timer too, and for longer.** Every other caller of
  `connectMore` is an event — an announce, a DHT lookup, a `ut_pex` message, a peer disconnecting —
  and none of them fires when a batch of dials simply fails, which on a public swarm is most of
  them. Before [B-95](../backlog/B-95-the-dial-loop-only-runs-when-something-else-happens.md) a
  client that lost forty-five of its first fifty dials stayed on the five that answered until the
  next announce, half an hour later, with hundreds of untried addresses in `known`.
* **Untried addresses precede repeat failures.** With more than 20 addresses the first TCP
  connect gets four seconds. A small swarm or a retry gets ten. The handshake keeps its own
  timeout. DHT lookups use up to three concurrent queries, refill each slot independently
  and feed new addresses to the session on each answer.
  An address that fails waits `reconnectDelay`, and each consecutive failed dial doubles that wait
  up to `maxReconnectDelay`; a handshake clears the streak, so a peer that answered and hung up
  keeps the flat delay. Without it the top-up above is a treadmill — measured at 726 sockets, 342
  of them in `SYN_SENT`, across three torrents that were complete and seeding at 0 B/s
  ([B-118](../backlog/B-118-a-peer-that-never-answers-is-dialled-for-ever.md)).
* **A blocking `SocketChannel` read cannot be given a deadline, and three of the four ways round
  that do not work.** `SO_TIMEOUT` does not reach channel operations; `withTimeout` cannot end a
  read on a virtual thread, which is not at a suspension point while it blocks; a selector would
  work and is what this engine has committed to not having. What is left is the channel's own
  `socket().getInputStream()`, which does honour `SO_TIMEOUT` and — measured on JDK 25.0.2 on Linux
  and macOS — does not read ahead, so the wire reader that follows loses nothing
  ([B-96](../backlog/B-96-the-handshake-read-has-no-deadline.md)).
* **MSE's Diffie-Hellman prime is not RFC 2409's group 1, and reading it as such fails silently
  against every real client and no test.** The two 768-bit numbers agree for 180 of their 192
  hexadecimal digits — both come from π — and differ only in the last twelve: RFC 2409 ends
  `…A63A3620FFFFFFFFFFFFFFFF`, MSE ends `…A63A36210000000000090563`. A client using the wrong one
  derives a shared secret that agrees with any other client that made the same mistake and with no
  mainstream peer, so a handshake that talks to its own other half passes and libtorrent resets the
  connection after the third message. It cost six iterations to find, because only a third party can
  see it; `MseHandshake.PRIME_HEX` now carries the right value and a known-answer test pins it
  ([B-100](../backlog/B-100-protocol-encryption.md)).
* **Every connection names where it serves blocks from, and none has a default.** `SocketPeerConnection`
  took a nullable storage for six milestones that nothing ever passed, and a request it could not
  serve was dropped without a word — so this client uploaded nothing to anybody, on any surface,
  while the choker, the budget and `transferTo` were each tested against a fake and passed. The
  storage is a required `BlockSource` now: the runtime's `FileStorage` for a torrent, and `NoBlocks`
  — which throws — for the one honest case, a metadata fetch that holds no pieces
  ([B-110](../backlog/B-110-this-client-never-uploads-a-block.md)).
* **`uploaded` is one accumulator, read off the connections.** The truthful count of an upload is
  the connection's own, taken after `transferTo` returned; a connection that leaves adds its count
  to the departed total, the live ones are summed on the tick, and the tracker is told the same
  number. Before B-110 the state summed the live links at the moment a block was *queued* and the
  tracker was told a field nothing incremented — both read zero, and both were right.
* **One connection per peer id, and the tie is broken the same way on both machines.** Two clients
  on one segment used to hold two connections to each other — the tracker sent one to dial, local
  discovery sent the other to dial back — and, keyed by address, the picker saw two peers: endgame
  asked the second for everything and a seeder served the file twice
  ([B-111](../backlog/B-111-two-connections-to-the-same-peer.md)). A second handshake carrying a
  peer id the session already holds is now closed at `serve` before it reaches the picker, counted
  as `duplicate peer`; one carrying the session's *own* id is counted as `ourselves`. Which of the
  two survives is not "the first seen": two clients that hear each other at once each see a
  different one first, and "keep the first" leaves both with nothing and a redial after the wait.
  The connection **dialled by the lower peer id** stays, whichever side is asking; two of the same
  kind keep the one already held.
* **What came of a peer's interest is counted, not guessed.** `interestOutcomes` in the state
  says, for every interested peer that left on its own, whether it was served, unchoked and never
  asked, or left choked inside or after one choke pass. Two 200-second public runs filled it with
  one departure, an unchoked one — which is how [B-112](../backlog/B-112-a-peer-interested-for-seconds-is-never-unchoked.md)
  was dropped rather than argued; the counter stays on the `download` summary line for the next
  time somebody suspects the choker.
* **A send to a peer never waits, and a full queue is a dead peer.** The connection's writer is
  a blocking `socket.write` behind a queue of sixty-four; a peer that keeps the socket open and
  reads nothing fills the kernel, then the queue, and `send` used to suspend the caller on the
  sixty-fifth — the timer's keep-alives, the `have` broadcast, the choke pass — and with the timer
  gone nothing expired, dialled or unchoked: a download frozen at 20 MiB/s with peers unchoked and
  requests outstanding for ever, three runs out of three on a reachable machine
  ([B-114](../backlog/B-114-a-peer-that-stops-reading-stops-the-whole-session.md)). `send` is
  `trySend` now; a full queue closes the connection and throws, and the session counts the peer
  under `not reading`. B-19 handled the closed queue; this is the full one.
* **A DHT lookup that leaves the client short is retaken in seconds, not minutes.** The first
  lookup on the public swarm, taken while two bootstrap nodes were not answering, found nothing,
  and the tracker there hands out one peer per announce: one peer for the whole `dhtInterval`,
  twice in a row. A lookup after which `known` is below `maxPeers` is followed by another after
  `dhtStarvedInterval` (30 s), doubling up to `dhtInterval`; the announce keeps its own clock.
  Five bootstrap nodes instead of three (B-114).
* **The resume record is written after a `force()`, and the flush lives in the writing.** The record
  says "these pieces are on the disk", which a piece that has been hashed and handed to the kernel
  is not: `force()` runs on its own interval. `shutDown`, `pause` and `recheck` each flush for
  reasons of their own and so happened to keep the order; the periodic save on the timer had no
  reason of its own and kept nothing, leaving the invariant true at three call sites out of four.
  A record like that survives a host going down and then tells the client — and the Files tab,
  which reads the picker's bitfield — that a file is complete when its bytes are not there. The
  flush now belongs to `saveResume`. The same item added the number whose absence cost the
  diagnosis: a re-check used to learn which claimed pieces the disk could not show and then
  overwrite the claim without saying so, and it now counts them into `claimedNotOnDisk`
  ([B-119](../backlog/B-122-a-file-the-files-tab-calls-complete-is-not.md)).
* **A re-check that fails changes only what it disproved.** A pass that throws puts the pieces back
  into the picker, less those it had read and not found, and a torrent that was transferring goes on.
  The failure is in `sessionError` ([B-267](../backlog/B-267-what-a-failed-re-check-leaves.md)).
* **A file this client writes says where it came from, on Windows.** Every browser puts a
  `Zone.Identifier` alternate data stream on a download, and that is what makes Windows ask its
  "unknown publisher" question before running a binary — so a torrent client that writes an
  executable without it and then opens it on a double-click has taken away a warning the operating
  system would otherwise have given, about a file that came from strangers. `FileSet` marks every
  file it *creates*, not every file it opens: a resumed download's files already carry it. Windows
  only — the same `UserDefinedFileAttributeView` is an extended attribute elsewhere and
  `Zone.Identifier` would mean nothing to anything, macOS having its own idea in
  `com.apple.quarantine` — and a filesystem that cannot carry a stream is reported rather than
  refused, because the download is the point
  ([B-93](../backlog/B-93-opening-a-downloaded-executable.md)).
* **`restore()` does not run on the thread that asked for it.** The start-up check reads every
  piece a resume record does not vouch for and hashes it, which for the torrents somebody actually
  keeps is minutes of blocking I/O. It used to run in the caller's context, and the caller is the
  desktop window's composition — the AWT event thread: the window drew its title bar, never drew
  anything under it, and answered no clicks until the last torrent had been checked, with nothing
  on stderr to say why ([B-115](../backlog/B-115-the-startup-check-runs-on-the-window-s-thread.md)).
  `TorrentRuntime.restore` now wraps the whole check in the engine's own I/O dispatcher. The rule
  it breaks otherwise is this repository's own: a suspend function that blocks is only suspend in
  its signature.
* **An encrypted connection cannot use `transferTo`, and that is the whole cost of MSE.** The
  zero-copy upload path moves a block from the page cache to the socket without it entering this
  process, and there is nowhere in that path to apply RC4. So a connection that negotiated
  encryption is handed an `EncryptingChannel` instead of the socket: its blocks are read into a
  heap array, encrypted, and written. A plaintext connection is untouched and pays nothing
  ([B-100](../backlog/B-100-protocol-encryption.md)). The keystream is a stream — one object per
  direction, touched by the connection's single reader and its single writer and nothing else.
* **A dial that finishes after the stop is a connection nobody owns.** `withContext` throws away
  the value of a block that completed when the job is cancelled, so a dial that returned a live
  socket into a stopping session left its reader parked in a blocking read that no cancellation
  reaches: a client that said `stopping` and never exited. The connection is held outside the
  `withContext` and closed on cancellation; `serve` closes anything that arrives while `stopping`,
  and `shutDown` closes what is left in the command queue. Milliseconds wide while a dial was one
  round trip, seconds wide once it was an encrypted handshake with a fall-back behind it (B-100).
* **A known address has three states and not two.** `connected` and `failed` do not cover an
  address inside a ten-second `connect`, and most of a public swarm's addresses are in exactly that
  state for exactly that long — 22 of 50 in B-19's measurement. Without the third set, `dialling`,
  a second caller dials the same address again, the later link wins `connected[address]`, and the
  earlier one leaks with its coroutine and its picker entry. Dials in flight are also subtracted
  from the room, or a per-tick loop launches a fresh `maxPeers` on top of the outstanding ones.
* **A file's priority is a pool the picker empties first, not an order it follows.** Inside the
  raised pool the rule is still rarest-first (or lowest-first under sequential), and only when a
  peer can give nothing from that pool does the picker look at the rest. A "priority" that became an
  order — lowest raised piece first — would be strict sequential with a smaller scope, and every
  peer asking for the same pieces is the swarm harm B-65 measured and refused. The picker's
  mutation test pins both halves: dropping the pool fails one test, ordering inside it fails
  another ([B-106](../backlog/B-106-per-file-priority.md)). The same call, `prioritise`, changes
  the skip set on a running picker — what is started finishes, what begins next follows the new
  sets — which is the half B-67 left out, done the only honest way.
* **`left` is counted by the picker, in pieces.** It is the length of the wanted pieces not yet
  verified — wanted meaning at least one byte of a non-skipped file, the same straddling rule the
  skip set uses. It used to be the wanted *files'* length minus the verified *pieces'*, and a piece
  on a file boundary holds bytes of the neighbouring file too, so with a neighbour skipped each
  boundary piece took more off than the wanted file owed: a real 10-file torrent with eight files
  skipped finished at `left = -172519321`. Counted in the unit it is paid off in, it reaches 0
  exactly when the picker is complete and never goes below. `applyPriorities` hands the picker both
  sets every time, empty ones included — returning early on "nothing skipped, nothing raised" left a
  running picker with its old skip set after the last file was taken off it
  ([B-132](../backlog/B-132-left-goes-negative-when-files-are-skipped.md)).
* **Sequential is in order except for the two ends of every file, and that exception is the whole
  point of it.** An MP4's `moov` atom, an AVI's `idx1` and an MKV's `Cues` sit at the *end* of the
  file, and a player that cannot read the index will not start a frame — so strict lowest-first
  delivered a file that played only once it was whole, which is the case the tick exists to avoid.
  A **piece-length of bytes at each end** of every wanted file is offered before anything else,
  ascending, and lowest-first decides the rest. A piece-length and not "the first and last piece",
  which is what every other client does: a file ends wherever it ends inside a piece, and the
  fixture's ended 19 KB into its last one while its `moov` was 52 KB, so with the last piece in hand
  `ffprobe` still said `moov atom not found`. It is still not the rarest-first-with-a-window
  compromise — that needs an N nobody here has a player to measure, while the reach is the picker's
  own unit and the ends are the layout the torrent declares. Driven with a control: at 28 % of the
  same torrent the sequential run's partial MP4 decodes and the rarest-first run's does not
  ([B-118](../backlog/B-121-sequential-does-not-serve-a-player.md)).
* **`index in started` on a `Map<Int, _>` boxes the index.** The picker asks it once per piece per
  request, which is where half of the profile's `Integer` allocations came from; a `BooleanArray`
  beside the map answers the same question for nothing. Both mutations of `started` go through one
  pair of methods, because a second copy of a key set is worth nothing if it can drift from it.
* **The info dictionary is served as the bytes it arrived as, never re-encoded.** `Metainfo` keeps
  the slice the parser hashed. A torrent whose keys are not canonically sorted — which BEP 3
  permits and this parser accepts — would re-encode into a dictionary with a *different* hash: well
  formed, and the wrong answer to a question asked by hash.
* **Metadata is served from the moment the torrent is open**, not from the moment it completes. The
  dictionary is whole either way; it is the pieces that are missing.
* **BEP 9 puts bencode and raw bytes in one message with nothing between them.** No length, no
  separator: the block starts at the byte after the dictionary's closing `e`, and the only thing
  that knows where that is is the decoder — which is why `Bencode.decodePrefix` exists and why it
  is the one place trailing bytes are not an error.
* **Metadata is hashed before it is parsed.** All of it came from strangers who were asked by
  identifier, so a mismatch throws the whole assembly away — a single SHA-1 over the whole cannot
  say which peer sent the bad block.
* **`metadata_size` is a number a stranger sends and this client allocates.** It is refused above
  four megabytes, which is far past any torrent in circulation.
* **A magnet announce sends a non-zero `left`.** The torrent's length is in the metadata being
  fetched; zero would announce this client as a seed and bring back leechers only.
* **UPnP is searched for from every routable address, and a router's refusal is checked.** The
  `M-SEARCH` goes out once per up, non-loopback IPv4 address that is not link-local, and unicast to
  the default gateway; one unbound socket let Windows send it through a `169.254` adapter and the
  router was never found. A refused `AddPortMapping` is then checked with
  `GetSpecificPortMappingEntry`, because a netis router answers the first one with 501 and maps the
  port anyway ([B-139](../backlog/B-139-upnp-searches-every-interface.md)). The window it
  listens in opens once every search has left: listing the adapters is on top of it and bounded by
  nothing, because a window that had to cover a slow listing would leave no time to hear the router
  ([B-219](../backlog/B-219-portmappertest-times-the-runners-adapters.md)).
* **A magnet fetch asks every source and keeps dialling.** Every tracker in the link on its own
  coroutine, the DHT when the caller passes one, and at most twenty dials open at once, each one that
  ends replaced by the next peer not yet tried; the trackers are asked again halfway through the
  budget. It used to stop at the first tracker that answered and dial twenty of its peers once, and a
  real rutracker swarm of 689 peers was given up on after twenty that were behind NAT. The failure
  message counts what was tried. Trackers named with `--extra-tracker` are announced to during the
  fetch and dropped from a torrent the metadata says is private (BEP 27)
  ([B-135](../backlog/B-135-the-magnet-fetch-gives-up-too-early.md)).
* **`NodeId` is not a value class**, unlike the torrent's other twenty-byte identifiers. A value
  class around a `ByteArray` inherits the array's equality, which is identity; the routing table
  keys maps by node id, so every lookup would miss and the table would fill with duplicates of the
  same node.
* **BEP 7's `peers6` is a separate field, not a longer `peers`.** A tracker with both sends both;
  a client reading only the first finds no IPv6 peer, and one reading eighteen bytes as six finds
  three peers made of one peer's halves. Same for PEX's `added6`, which is read and never written.
* **The listener binds the wildcard, not `0.0.0.0`.** On a dual-stack JVM that is `::` and accepts
  both families; binding the IPv4 wildcard announces a port no IPv6 peer can reach, and the failure
  is invisible from an IPv4 test.
* **The DHT's `values` is a list of strings and the tracker's `peers` is one string.** They carry
  the same six bytes per peer and are not the same field. `nodes` is a third shape again —
  twenty-six bytes, id first (research §1.6).
* **One socket for the whole DHT, not one per query.** `announce_peer`'s `implied_port` tells a
  node to remember the port a query arrived from, so the port has to be the same one every time or
  the announce points at nothing. That makes the transport a multiplexer, and `t` is what
  multiplexes.
* **The table is filled by walking towards this node's own id, beside the first lookup.** Lookups
  for info hashes only meet nodes far from it, and without the walk the table stalled at about
  thirty nodes; with it, a hundred. It runs beside the first lookup because it takes 30–40 s
  where the bootstrap takes 5, and again after fifteen minutes. A resume wakes the DHT loop, and
  a lookup ends when the eight closest nodes it knows have been asked
  ([B-141](../backlog/B-141-the-dht-table-fills-and-a-resume-looks-at-once.md)).
* **The DHT answers, and a query is not a reason to trust its sender.** All four queries are
  answered (BEP 5 evicts a node that does not); tokens are a hash of the asker's address and a
  secret rotated every five minutes; announced peers are held 30 minutes, 100 per torrent, 1000
  torrents. A node that queries this one is not added to the table — only one that has answered
  ([B-142](../backlog/B-142-the-dht-answers.md)).
* **The DHT shares the listener's port.** With automatic mapping enabled the client also asks
  the router for a UDP lease. An ephemeral port used to change at every start, so only nodes it had
  just written to could reach it. A taken port falls back to an ephemeral one and is reported
  ([B-143](../backlog/B-143-the-dht-port-is-the-listeners-and-forwarded.md)).
* **A µTP dial is refused on that same port.** libtorrent tries µTP before TCP, and silence cost it three
  seconds of timeouts. The reader answers a SYN with an `ST_RESET` before it tries KRPC, and answers no other
  µTP packet. With the DHT off nobody is on the port and the peer waits as it did
  ([B-262](../backlog/B-262-a-utp-syn-is-refused-and-not-ignored.md)).
* **Eviction is by failure, never to make room.** A full bucket of good nodes refuses a new one:
  a known-good node is worth more than an unknown one, and one lost datagram is normal on UDP —
  two failures make a node replaceable.
* **The DHT is off unless asked for.** Joining means contacting three public routers and
  announcing this machine to strangers; nothing in phase 1 needs it, because every torrent this
  client can open names a tracker. Magnets change that.
* **`ut_pex` is a delta, and that is the easy thing to get wrong.** A message repeating the whole
  swarm every minute is still well formed and still parses. Each peer's link remembers what it was
  last told, and an unchanged swarm produces no message at all.
* **A private torrent is not offered `ut_pex`, not merely never sent one.** BEP 27's point is that
  the swarm is the tracker's business, and a peer that sees the name in the handshake will ask.
* **The address advertised for an accepted peer is not the one it dialled from.** That is an
  ephemeral port nothing listens on; the dialable one is BEP 10's `p`, and a peer that gave no
  handshake is not advertised at all. Sending everyone to a dead port is worse than telling them
  about one peer fewer.
* **A peer learned from `ut_pex` is dialled at once.** The alternative — waiting for the next time
  a connection ends — is never, for a client whose peers are all healthy.
* **BEP 6 is worth having for `reject` alone.** Without it a choke leaves both pickers guessing
  which of their outstanding requests died, and the answer arrives as a thirty-second timeout. With
  it the block is free in one round trip, and `PiecePicker.requestRejected` frees exactly the one
  block rather than everything that peer was asked for.
* **`have all` and `have none` are not decoration.** A bitfield for two million pieces is 250 KiB,
  and a client with nothing sends the same 250 KiB of zeros. On a fast connection the first message
  is one of bitfield / have all / have none and is never omitted — which is what a BEP 3 client
  with no pieces does.
* **`allowed fast` is the one message that changes what may be *sent*.** Everything else in the
  protocol changes what is known; this one is why "choked means ask for nothing" has an exception
  in it, and why the picker has `nextFrom`, which asks for blocks of a named piece rather than of
  the piece the ordering rules would have chosen.
* **A suggestion is honoured as a `have` and not as a preference.** BEP 6 says a peer only suggests
  what it has, so that much is free. Putting one peer's hint above rarest-first and above the
  pieces already started needs a rule for two peers suggesting different pieces, and there is no
  measurement here to write one from.
* **An extension id belongs to the peer that published it.** BEP 10's `m` maps a name to the id
  *that peer* wants messages sent under, and the two sides need not agree: `ut_pex` may be 1 here
  and 3 there. A client that hard-codes an id talks only to peers that happen to match it.
* **`m` with an id of `0` means the extension is off**, which is how a peer disables one in a later
  handshake without renumbering the rest. Read as an id it would send every message of that
  extension as another handshake.
* **This client's own `m` is empty, and that is not the same as not speaking BEP 10.** The peer
  learns the handshake happened, this client's version and its listening port, and that nothing
  extended is on offer — which is right until PEX and metadata exchange put names in it.
* **An extended message this client did not ask for is dropped in silence.** BEP 10 works because
  both sides ignore what they do not recognise; a handshake that will not even parse costs the
  peer its extensions and not its connection.
* **A UDP announce uses `DatagramSocket`, not `DatagramChannel`.** BEP 15 is a protocol of
  timeouts, and a channel in blocking mode has no receive timeout — `withTimeout` would cancel the
  coroutine and leave the read blocked underneath it. Measured before choosing: 200 virtual threads
  parked in `DatagramSocket.receive` cost 12 platform threads, so it parks like a socket read.
* **The UDP client connects its socket and still checks the transaction id.** Connecting makes the
  kernel drop datagrams from anyone but the tracker; the transaction id is what survives somebody
  who knows the tracker's address. A datagram that fails either test is a non-event, not a failure,
  and the announce keeps waiting out its window.
* **A tracker URL with an unknown scheme is a `TrackerException`, not an `IllegalArgumentException`.**
  The session catches the first and walks to the next tracker; the second used to end the announce
  loop, which is what a `udp://` entry did before `TrackerClientByScheme` existed.
* **`explicitApi()` and warnings-as-errors come from `sborka.kmp`**, not from this file. A new
  public declaration without a visibility modifier fails the build; that is intended.
