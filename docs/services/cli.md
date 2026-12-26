---
id: cli
title: cli (headless JVM application)
type: service
module: cli
tech_stack: [Kotlin 2.4 JVM, JDK 25, Gradle application plugin]
owner: unassigned
depends_on:
  - engine
  - control
publishes:
  - "a jlink run-time image + jars + launcher + AOT cache (phase 1 distribution; not built yet)"
---

# cli

## 1. Responsibility

The phase-1 surface of kachok: a headless command-line client. It parses arguments, builds the
JVM implementations of the engine's I/O interfaces, starts a session, renders the session's
`StateFlow` as progress output, and shuts the session down cleanly on `SIGINT`. It is also where
the JVM flags the research settled on are pinned, so that `./gradlew :cli:run` runs the same VM
a distribution will.

It deliberately does **not** contain protocol logic, piece selection or storage code — all of that
is [engine](engine.md). A second surface (the phase-2 Compose UI) must be able to replace this
module without touching the engine.

## 2. API contracts

Two: the command line, and — since `serve` — a WebSocket.

### `kachok serve`: the engine with a socket instead of a window

```
kachok serve [--dir <path>] [--ws-port <n>] [--port <n>] [--origin <url>]… [--no-dht] [--remote]
```

A browser cannot be a BitTorrent peer — no TCP, no UDP, research Risk 4 — so the browser build of
the Compose UI is a *client* of this process while the desktop build runs the same engine
in-process ([B-40](../backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md)).

* **Transport:** a WebSocket, RFC 6455, text frames, on `127.0.0.1` and no other interface.
* **Payload:** JSON, `kotlinx.serialization`, of `:wire`'s `Reply` and `Request`. `encodeDefaults`
  is on: without it an empty list is an *absent* key, which a JavaScript client reads as
  `undefined`.
* **Requests:** pause, resume, recheck, announce, `sequential` (on or off, and `TorrentState.sequential`
  says which a torrent is — [B-133](../backlog/B-133-sequential-over-mcp-and-the-wire.md)), `move`
  to another directory ([B-134](../backlog/B-134-move-a-torrent-s-data.md)), remove,
  remove with data, add a `.torrent` or a magnet; what was added is answered with `Added`. A refused one is
  answered with `Refused`: a sentence, and a `reason` a program can branch on ([control](control.md) §2). Remove with data takes the files the torrent wrote and
  the folders of its own they leave empty, as the window does (B-191). The first file that cannot be deleted is
  named in a `Refused`, with the number of the others, and the torrent is off the list all the same.
* **Nothing is remembered** without `--remote`. What a client adds or changes lasts as long as `serve` does,
  and it may run beside a window, as an engine of its own.
* **Cadence:** the whole state once a second, plus one immediately on connect. Not a delta — a
  delta protocol's failure mode is a client whose numbers drift instead of one briefly behind.
* **Ordering:** `Snapshot.sequence` counts, and is not a timestamp; two machines' clocks need not
  agree and a counter needs no agreement.

**Security, and what it does not cover.** No authentication, by decision: the socket is on loopback
and the client is the person. `--origin` is what makes that mean something — a WebSocket is *not*
subject to the same-origin rule, so without it a page on any site somebody visits could open
`ws://127.0.0.1:<port>` and remove their torrents with their data. Origins are opt-in and there is
no default; a client that sends no `Origin` at all is not a page and is allowed. Anyone who can run
a program as this user can drive this socket, and that is the decision, not an oversight.

The socket and its backend are [control](control.md)'s code since
[B-196](../backlog/B-196-the-socket-and-its-backend-move-to-control.md); this module opens it and prints where.

**`--remote` lets the phones of the home network in as well** ([B-200](../backlog/B-200-serve-remote-prints-how-to-pair.md)),
through a second socket that asks everybody who they are; what it asks, and what it does not protect against, is
[control](control.md) §2. The loopback socket stays as it is. On the terminal are every address a phone could reach this
computer at, a code that works once and for two minutes, and the same as a QR code. A phone paired once is let in after a
restart, at the same port.

```
kachok: remotes may connect to 192.168.0.20:6890 or 10.0.0.7:6890
kachok: to pair a phone, point it at this, or type the address and the code K7Q2-M4XD
kachok: the code works once and for 120 seconds; kachok remote code shows another
```

* **One code a run.** Another one, for a second phone or for somebody who took longer than two minutes, is
  `kachok remote code`, below.
* **The QR code** is drawn with half blocks, black on white with its white border, both colours said outright, because a
  terminal may write either way round. Into a file or a journal it goes without colours, light modules drawn. Where
  `stdout` cannot encode a block, as in a container with no locale, the picture is written as UTF-8 all the same.
* **What it carries** is `:wire`'s `PairingLink`: `kachok://pair?host=…&host=…&port=…&code=…`, a `host` for each of
  the first eight addresses. More than that is a machine with containers on it, and the text has them all.
* **On no network** it says so, shows no code and serves on: the loopback socket has its clients still.
* **Exit code 1** when the port is taken, with the port and the system's sentence on stderr. It never takes another one,
  because the phones know this one.

**With `--remote` it is this machine's one client, and it remembers**
([B-217](../backlog/B-217-serve-remote-is-the-machine-s-one-client.md)), as a `kachok mcp` that found nobody running
does: a phone is still paired after a restart, so its torrents and its limits have to be there too.

* It takes the single-instance lock, opens the torrent list and the limits the window has, and writes what a client
  changes into them. Progress is recorded under `<config>/resume`, not in the download folder.
* **Beside a running client** it ends with exit code 1 and a sentence that says where that client's switch is. Nothing
  of the other one is touched, and it is not asked to give way.
* **A window that is opened takes over.** This command stops its torrents, prints a line and ends with exit code 0; the
  window has the same list. The devices, the instance id and the port are the machine's, so a phone finds the window
  where it left `serve`, once the window's own switch is on. Neither turns the other's on.
* **An agent** that starts `kachok mcp` meanwhile is attached to it, and both see one list.
* **`SIGINT` and `SIGTERM`** stop the torrents first, for up to ten seconds, so each writes how far it had got.

### `kachok remote`: the phones that are let in

```
kachok remote              3f2a91c0  Pixel 9, paired 2026-12-23 14:02, connected now
kachok remote code         a new code and QR code, printed as `serve --remote` prints the first
kachok remote revoke 3f2a  kachok: Pixel 9 is not let in any more
```

A second process ([B-218](../backlog/B-218-kachok-remote-lists-revokes-and-shows-a-code.md)), because `serve` runs where
nobody sits at its terminal. It asks the client that is running, through the single-instance lock, and while there is one
does nothing itself: a record deleted from the disk would leave the phone connected. Whichever client that is answers the
same way. `revoke` needs no phone to be able to connect: it works while the window's switch is off, and with nothing
running it deletes the record ([B-227](../backlog/B-227-a-phone-is-not-thrown-out-while-the-switch-is-off.md)).
The owner confirmed this form on 2026-12-23.

* A device is named by the beginning of its id, as much of it as names one. Eight characters are printed, or more where
  eight are not enough.
* Revoking closes the phone's connection at once. A new code replaces the one before it.
* **Exit code 1**, with a sentence on stderr: no device or more than one begins with that id; the running client lets no
  remotes in, and where its switch is; it is older than this command; none is running. In the last three the devices the
  disk has are listed all the same, and nothing is changed.

### `kachok mcp`: the engine on stdin/stdout, for an agent

```
kachok mcp [--standalone] [--dir <path>] [--port <n>] [--no-dht] [--extra-tracker <url>]…
```

The third way in, and the one built for a program rather than a person
([B-108](../backlog/B-108-an-mcp-server-for-agents.md)): a Model Context Protocol server on the
pipe an agent runtime opened when it launched this process. **A third protocol adapter on the same
engine, not a second backend** — every tool is one of the calls the WebSocket already makes on the
same `TorrentSet`, and the one resource is the socket's snapshot.

**Which engine is underneath it depends on what is already running**
([B-117](../backlog/B-117-one-client-for-the-window-and-the-agent.md)). Before asking for one of
its own, this command asks the single-instance lock ([control](control.md) §2) whether a client is
up on this machine — a window, usually. If one is, the frames are relayed into *that* process and
its answers come back: the agent and the person hold one torrent list, and what the agent adds goes
on downloading after the conversation ends, because the process holding it is the window's. If
there is none, this process builds the engine and stops it when the pipe closes, which is the
headless case and is what this command did everywhere before B-117.

**And the headless engine is the machine's**
([B-136](../backlog/B-136-one-engine-that-remembers.md)). It takes the single-instance lock, so
the next `kachok mcp` attaches to it rather than building a second engine, and it keeps the same
torrent list the window keeps (`<config>/torrents`): opened at the start, written as agents change
it, and each torrent stopped on the way out so its record is current. A restart of the agent
runtime used to lose every torrent; now the next process reopens them where they were. When a
window starts it is given the engine — this process stops, lets go of the lock and exits — and
opens the same list.

**An attached process follows the engine**
([B-269](../backlog/B-269-an-attached-agent-outlives-its-engine.md)). When the client it is attached to
goes, it looks for the lock's new holder for ten seconds and carries on there, on the same pipe; what the
agent asks meanwhile waits. A tool call that was in flight is answered with `isError` and a sentence saying
that whether it was done is not known, and is not sent again. With nobody to attach to the process exits.

* **Transport:** stdio, JSON-RPC 2.0, one message per line. Stdout carries frames and nothing
  else; every human-readable line goes to stderr. The process runs until stdin closes, which is how
  a client says goodbye — and then stops the engine the way `download` does, or, attached, drops
  the socket and leaves the client that owns it running. **Frames are UTF-8 whatever the platform
  says**: `System.out` encodes with the console's code page on Windows, so `main`'s stdout is
  wrapped in a UTF-8 writer for this command, and a torrent named in Cyrillic no longer reaches the
  agent as `???????` ([B-137](../backlog/B-137-mcp-frames-are-utf8.md)).
* **Why stdio and not the socket that exists:** the socket is guarded against pages and by nothing
  against programs; a pipe is held only by the process that opened it, which is the right shape for
  a tool an agent spawns and the shape every MCP client expects by default. No authentication, and
  none needed: whoever launched the process already runs as this user.
* `--standalone` is the second path asked for by name, on a machine where a window is running. It
  is how a test drives an engine that is not the developer's own, and it neither takes the lock nor
  keeps the list: two engines on one list would open the same files twice.
* `--extra-tracker <url>`, repeatable, adds a tracker to every magnet this server fetches: it is
  announced to while the metadata is fetched and kept on the torrent only when the torrent is not
  private — BEP 27, and whether it is private is in the metadata being fetched. Off unless named
  ([B-135](../backlog/B-135-the-magnet-fetch-gives-up-too-early.md)).
* `--dir`, `--port`, `--no-dht` and `--extra-tracker` are the engine's, and an attached session has no engine of its
  own: they are **named on stderr as ignored**, and the server still starts. Refusing would make
  the one line of configuration in an agent runtime work only on the days nobody opened the window.
* **Tools**, task-shaped rather than one-for-one with the socket's requests, because an agent wants
  "add this and wait", not a request type and a sequence number to poll:

  | Tool | Does |
  |---|---|
  | `add_torrent` | a `.torrent` path or a magnet link → started; answers with the info hash every other tool takes; `sequential: true` starts it in order |
  | `list_torrents` | one line per torrent: hash, name, state, percentage, rates, peers |
  | `network_status` | listen port, whether the router forwards it and why not, DHT nodes and whether its UDP port is forwarded, the client's limits and its download queue, the block memory on loan and reserved by started pieces, peers held (B-140, B-143, B-151, B-174) |
  | `torrent_status` | one torrent in detail, files with their tier and the order included, and how many pool buffers are on loan (B-147) |
  | `wait_for_completion` | **blocks** until done, failed, or `timeout_seconds` (default 600, at most 3600); says which |
  | `pause_torrent`, `resume_torrent` | as the toolbar's |
  | `remove_torrent` | off the list; `delete_data: true` deletes the files it wrote and the folders of its own they leave empty, as the window does (B-191) |
  | `set_file_priority` | one file to `skip`, `normal` or `high` on a running torrent (B-106) |
  | `set_sequential` | a running torrent in order or rarest first, both ways (B-89, B-133) |
  | `move_torrent` | the files and the resume record to another directory, progress, tiers and order kept; refused with nothing touched when the target holds its files or lacks room (B-134) |
  | `set_limits` | the whole client's `download` and `upload` limits as text in bits or bytes, `max_active_downloads`, and `max_connections` / `max_dials` — peer connections and attempts in flight across every torrent, 200 and 96 on a first run; a field left out is kept, the result is read back in both units and kept in `limits.properties` beside the torrent list (B-151, B-152) |

  Both `sequential` descriptions say what the order is *not*: it follows the files as the torrent
  lists them, which is often by size or name, so "episode 1 before episode 2" is a job for
  `set_file_priority`. An agent that read "sequential" as "in the order I mean" would promise a
  person something the client does not do — which is how this was found.

* **Resource:** `kachok://snapshot`, `application/json` — the `Snapshot` the socket sends once a
  second, read on demand, with the magnets of every client in its `fetching`.
* **A magnet is in the list while `add_torrent` waits for its torrent** ([B-234](../backlog/B-234-every-fetch-is-in-one-list.md)).
  `list_torrents` says so in a line of its own, `remove_torrent` takes it off, and the call then answers that it was taken off. One
  the swarm had nothing for stays, with the sentence the call was refused with.
* **Every refusal is a sentence**, with `isError` set: which torrent, which path, what was wrong.
  The thing on the other end shows the words to a person and has nowhere to look up a code. A
  method the server does not know is a JSON-RPC error frame, and a line that is not JSON is too;
  neither is silence, because a client that hears nothing waits for ever.

### `kachok download`: the command line and the exit codes

```
kachok download <file.torrent | magnet:?xt=urn:btih:…> [--dir <path>] [--port <n>]
                [--peers <n>] [--pipeline <n>] [--seed] [--up <KiB/s>] [--down <KiB/s>]
                [--high <n>]… [--sequential] [--dht]
                [--encryption plaintext|preferred|required]
```

`--sequential` asks for pieces in order — a piece-length of bytes at each end of every file first,
so a player can read the header and the index, then lowest-first. It is worse for the swarm and off
by default, and it is on the command line at all because it is the one engine setting whose result
can only be seen from outside the process: a file that opens in a player while the middle is still
arriving ([B-118](../backlog/B-121-sequential-does-not-serve-a-player.md)).

`--encryption` is `preferred` by default: dial encrypted, dial again in the clear if the peer will
not have it, and accept either ([B-100](../backlog/B-100-protocol-encryption.md)). `plaintext` is
what this client did before that and is the control the item's measurement compares against;
`required` is for a network that shapes what it recognises. The progress line counts the peers
that are actually encrypted, which is the connection's own answer and not the setting's.

| Exit | Meaning |
|---|---|
| `0` | the download completed and every piece verified |
| `1` | it failed; the reason is the last line on stderr |
| `2` | the command line does not parse; usage follows on stderr |

## 2a. Code anchors

| File | What is there |
|---|---|
| `cli/build.gradle.kts` | `application` main class, the JVM flags of research D6 and §1.2d, the module set of §1.3b, and the `runtimeImage`, `collectorBench` and `swarmHost` tasks |
| `scripts/verify_runtime_image.sh` | the image downloading a torrent in a container with no JDK |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/SwarmHost.kt` | the swarm that script points the container at |
| `cli/src/main/kotlin/io/github/youndie/kachok/cli/Main.kt` | the entry point and the exit codes; takes its streams so a test can read them |
| `.../cli/Arguments.kt` | the hand-written parser and the usage text |
| `cli/src/main/kotlin/io/github/youndie/kachok/cli/Remembered.kt` | what `kachok mcp` and `serve --remote` read at the start and write as they go: the list, the limits, the progress (B-217) |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/serve/ServeRemembersTest.kt` | `serve --remote` restarted, refused beside a client, taken over by a window, and stopped by a signal |
| `cli/src/main/kotlin/io/github/youndie/kachok/cli/Remote.kt` | `remote`: asks the running client and prints what it says (B-218) |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/RemoteTest.kt` | `remote` against a `serve --remote` with phones on it, against a client that lets none in, and with nobody running |
| `.../cli/serve/Serve.kt` | `serve`: builds the set, opens the socket and prints where. The socket and what it answers are [control](control.md)'s |
| `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/PairingPrint.kt` | how to pair a phone, as a terminal shows it, the QR code included |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/serve/ServeRemoteTest.kt` | `serve --remote` by what it prints: the picture is read by another decoder and a client pairs with what it said |
| `.../cli/mcp/Mcp.kt` | which engine `mcp` ends up on: the running client's, or one built here |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/mcp/AttachTest.kt` | a window and an agent as two real things, and the torrent list they share |
| `.../cli/Download.kt` | what makes this a command: the rendering, the exit codes, the shutdown hook. The wiring itself is the engine's `runtime/TorrentRuntime.kt`, which the desktop window builds too |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/ShutdownTest.kt` | a real subprocess, a real `SIGINT`, and the record it leaves behind |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/DownloadTest.kt` | the end-to-end download against a local tracker and a real seeding peer |
| `swarm/src/main/kotlin/io/github/youndie/kachok/swarm/` | that tracker and that peer, in the module both surfaces test against |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/CollectorBench.kt` | the collector comparison of research §1.2d, and the only way to redo it |

## 3. How it is built

`main` is short on purpose: parse, construct, run, render. The construction step is the one
place in phase 1 that names concrete JVM classes — `BufferPool`, the virtual-thread transport,
`FileChannel` storage, the `MessageDigest` hasher, the `java.net.http` tracker client — and hands
them to the engine as interfaces. There is no DI container; a hand-written factory is the entire
wiring and is the thing phase 2 duplicates for the UI.

Progress rendering reads the engine's `StateFlow` and prints on a timer; it never observes
per-message events, which is what conflation is for.

## 4. Dependencies

| Kind | Name | What for |
|---|---|---|
| Module | [engine](engine.md) | everything |
| Library | `kotlinx-coroutines-core` | `runBlocking` at the top, the render timer |
| JDK | `java.base`, `java.instrument`, `java.net.http`, `jdk.unsupported`, `jdk.jfr` | the run-time image module set, measured in research §1.3b |

## 5. Infrastructure and deploy

* **Artefact (research D10):** `./gradlew :cli:runtimeImage` writes `cli/build/kachok` — the
  `jlink`ed run-time image, the jars, a launcher fixing the JVM flags, and an `image.properties`
  naming the module set and those flags. 35 MB on macOS/aarch64, 47 MB for `linux/amd64`.
  `./gradlew :cli:aotCache` adds `kachok.aot`, trained on a real download and proved to be mapped
  — 27.9 MB, which takes the distribution to 63 MB and start-up from 103 ms to 51 ms
  (research §1.2a2). `./scripts/verify_runtime_image.sh` does all of it in a `debian:stable-slim`
  container with no `java` in it (research §1.3b).
* **Also:** `./gradlew :cli:installDist` produces the ordinary Gradle application layout, which
  expects a JDK on the machine. No installer in phase 1, and none needed for a headless CLI.
* **CI:** `.github/workflows/ci.yml` builds and tests on `ubuntu-latest`; the documentation gate is
  `.github/workflows/check.yaml`.

## 6. Local setup

```bash
./gradlew :cli:run --args="download example.torrent"
```

Runs with the JVM flags from `cli/build.gradle.kts`
(`-XX:+UseG1GC -XX:+UseCompactObjectHeaders -Xmx128m`), each of them measured in research §1.2d.
JDK 25 is resolved by the toolchain (foojay resolver in `settings.gradle.kts`), so a machine
without it downloads one.

```bash
./gradlew :cli:collectorBench
```

Re-runs that measurement: the same 1 GB local-swarm download under G1 and ZGC, with and without
compact headers, at three heap sizes. It takes a few minutes and it measures the machine as much as
the code, which is why nothing in `build` calls it.

## 7. Configuration

Flags only. There is no configuration file in phase 1 and nothing is read from the environment.
`--peers` defaults to 250 and `--pipeline` caps per-peer requests at 48 by default. `--up`
and `--down` are its rate limits, given in kibibytes a second here and stored as bytes a second
there, with no limit — not a limit of zero — as the default; `--port`
defaults to the first of BEP 3's 6881–6889 (the probe itself arrives with
[B-09](../backlog/B-09-incoming-connections.md), which is what will need the range).

## 8. Quirks

* **A cache the VM refuses is not an error.** It is a warning line and a completely normal, slower
  start, so `:cli:aotCache` fails the build unless `-Xlog:aot=info` says `Using AOT-linked
  classes: true`, and on any `[error` from `aot`. Not `Opened AOT cache`: the VM prints that and
  then refuses a cache whose jars changed (research §1.3h, B-163).
  "It ran" proves nothing here.
* **`KACHOK_JVM_OPTS` is how anything reaches the VM through the launcher rather than around it.**
  The training run and the smoke run both use it; measuring or training a VM the launcher would not
  run is the thing this whole layout exists to prevent.
* **The class path in the launcher is an explicit sorted list, not `lib/*`.** An AOT cache is
  refused unless the class path matches the one it was trained on, and a wildcard's expansion order
  is the JVM's business rather than a promise (JEP 483).
* **The JVM flags and the module set live in `cli/build.gradle.kts` and nowhere else.** `run`,
  `installDist`'s start scripts, the run-time image's launcher and the verification script all
  read them from there — the script through the generated `image.properties`, so it cannot drift
  into checking an image the build would not produce.
* **A magnet link is fetched before anything is opened.** It names a torrent and carries none of
  it, so `Download` calls the engine's `fetchMetainfo` first and only then knows what files to
  create — the same function the window uses, where the fetch is a row rather than a wait. A magnet
  with no trackers has nowhere to look unless `--dht` is on.
* **A second `SIGINT` is not special-cased.** Doing it properly needs internal API; the ten-second
  bound on the clean stop already guarantees the process ends.

* **A signal is a request to stop, not a reason to lose progress.** The handler asks the session
  to stop the way the command does — tracker, peers, flush, record — and waits for it, bounded.
* **A download gives up only when there is nothing to wait for**: every tracker refused *and* no
  peer arrived from anywhere else. Deliberately not "no progress for a while" — a slow swarm is not
  a failed download, and a client that gives up on one is worse than a client that waits.
* **`-XX:+UseG1GC` is redundant today and is there anyway.** G1 is this JDK's default; the flag
  exists because an AOT cache built under one collector is refused under another without an error
  anyone sees (research §1.2), so the collector this cache is built with may not be inherited.
* **`-XX:AOTCache` is asked for, not passed unconditionally.** The launcher adds it only when the
  file is beside it, because pointing it at a missing file is a warning on every start — and
  `:cli:runtimeImage` alone, without `:cli:aotCache`, is a working distribution.
* **Windows is not tested** (research Risk 6). Nothing here is Unix-specific by intent, and
  nothing here has been run on Windows.
