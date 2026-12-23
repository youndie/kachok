---
id: control
title: control (the ways in that are not a window)
type: service
module: control
tech_stack: [Kotlin 2.4 JVM, JDK 25, Gradle]
owner: unassigned
depends_on:
  - engine
  - wire
publishes:
  - "nothing of its own; it is linked into :cli and :ui"
---

# control

## 1. Responsibility

How something outside this process reaches the client running inside it. Two things, and from a
distance they are one thing:

* **the single-instance lock** — a loopback socket and a secret in the user's configuration
  directory, which is how a second launch hands its `.torrent` to the client that is already
  running rather than becoming a second one;
* **the MCP server** — the Model Context Protocol surface an agent drives, over the same eleven
  task-shaped tools whichever process is holding the engine.

It owns no engine and starts nothing. Every entry point here is handed a `TorrentSet` that some
surface already built, which is what lets the same code answer an agent from inside the window and
from inside a headless process.

**Why it is a module and not part of a surface.** Until
[B-117](../backlog/B-117-one-client-for-the-window-and-the-agent.md) the MCP server lived in `:cli`
and the lock lived in `:ui`, which was right while each was used by one surface. After it, each is
used by both — the window has to *answer* MCP, the headless process has to *speak* the lock's
handshake — and `:ui` may not depend on `:cli` ([cli](cli.md) §1: the UI must be able to replace
that module). Two copies of a handshake is how the two halves of one protocol come to disagree.

## 2. API contracts

### The lock: one client per machine, and what a caller may be

A caller connects to the port named in `<config>/instance`, sends the secret on the next line, and
is hung up on if it is wrong. The client answers `kachok`. The caller then sends **one word** that
says what it is:

| Word | Then | Answer |
|---|---|---|
| `open` | one absolute path per line, until it closes | none; the paths appear in the window |
| `mcp` | JSON-RPC frames, one per line, until either end closes | `kachok/mcp`, then frames |

A client that is up but has no engine yet — a window between binding the lock in `main` and
building its `TorrentSet` on the composition — answers `kachok/no-engine` and closes. That is a
different answer from *nobody is listening*, and the difference is the point: the caller can say
which happened instead of guessing.

A word this client does not know is answered by hanging up. An older one does not do the same with a
newer launch's vocabulary — it has no vocabulary, and reads the word as a path; §8 has what that
looks like.

**Security.** The secret is 128 bits from `SecureRandom`, rewritten on every bind, in a file in the
user's own configuration directory; the socket is bound on the loopback address and no other. The
surface is therefore *anyone who can read this user's files*, which is where the torrents are. It is
the same sentence [cli](cli.md) §2 carries for the WebSocket, with the secret narrowing it from
"anyone who can run a program as this user".

**A socket and not a lock file**, because a file cannot tell a running process from a crashed one,
and every scheme for noticing that — a pid, a heartbeat — is a new way to be wrong. A bound port
disappears when the process does.

### The socket a remote connects to *(target — nothing here is built)*

*Drafted 2026-12-23 for the phone remote. Today this socket is `kachok serve`'s, in `:cli`, on
loopback only ([cli](cli.md) §2). It moves here so that the window can host it too (research
[D17](../research/research-architecture.md#d17-a-phone-is-a-client-of-wire-and-the-socket-moves-to-control)),
and learns to ask who is calling ([feature-remote-pairing](../features/feature-remote-pairing.md)).*

One WebSocket, `:wire`'s JSON, and a tier: who the connection has proved to be.

| Message | Direction | Tier | Carries | Answer | Refused when | State |
|---|---|---|---|---|---|---|
| `pair` | remote → backend | anyone who can reach the port | code, device name, protocol version, the device id it had | `paired`: device id, token, backend name and instance id | the code expired, was used or is not the one shown; a version this backend cannot speak, before the code is spent | new |
| `hello` | remote → backend | anyone who can reach the port | device id, token, protocol version | `welcome`: backend name, protocol version; then snapshots | no longer paired, which is also what a device that never was is told; a version this backend cannot speak | new |
| `snapshot` | backend → remote | paired device; loopback, with an allowed origin for a page | `Snapshot`, once a second and once on welcome | — | — | exists |
| `pause`, `resume` | remote → backend | paired device; loopback | info hash | the next snapshot | unknown torrent | exists |
| `remove`, `removeWithData` | remote → backend | paired device; loopback | info hash | the next snapshot | unknown torrent | exists |
| `addTorrent` | remote → backend | paired device; loopback | the bytes as base64; a remote names no directory | the next snapshot | already in the list; not a torrent | exists |
| `addMagnet` | remote → backend | paired device; loopback | the link; no directory | the next snapshot | already in the list; not a magnet | in the contract, always refused today |
| `setLimits` | remote → backend | paired device; loopback | the limits; null leaves one as it is | the next snapshot | a negative value | exists |
| `recheck`, `announce`, `sequential`, `move` | remote → backend | loopback only | as today | as today | from a paired device: "not available to a remote" | exists, newly restricted |

* A refusal is `Reply.Refused`: the request's name, a sentence for the person, and a reason a program
  can branch on. Never silence.
* A connection that has said neither `pair` nor `hello` within five seconds is closed.
* **Two listeners, and the one a connection arrived at is its tier.** The network one asks everybody
  for a token or a code. The loopback one is `serve`'s, as it is today: `--origin` for a page, no
  token. The window has no loopback one.
* The network listener's port is kept beside the instance id and is the same at every start. It is
  never handed to the port mapper.
* The devices, one record each with the SHA-256 of a token and not the token, the instance id and the
  port are kept in a directory of their own under the configuration directory, readable by the user
  alone. A pairing code is kept nowhere but in memory.
* The backend's name is the first label of the host name; when that is missing, `localhost` or an
  address, it is "kachok at" and the address shown.

### The MCP server

The tool set, the resource and the rules of the transport are [cli](cli.md) §2, which is where a
reader looks for them: they are the contract of the `kachok mcp` command whichever engine is
underneath. What belongs here is the one thing that is not visible from the command line — the
server is constructed per connected agent, over a `TorrentSet` it does not own, and writes its
frames through a function the caller supplies. That is what makes a relayed session and a spawned
one the same code: stdout in one case, a socket in the other.

It is also handed an `McpKeeper`, and tells it every change an agent makes — an add, a removal, a
pause, a tier, the order, a move — after the engine has been asked. The window's is `StoredTorrentsKeeper`,
which writes the same list its own clicks write, so a torrent an agent added to a running window is
still there after the window restarts; before, it was in the engine and nowhere else
([B-133](../backlog/B-133-sequential-over-mcp-and-the-wire.md)). A headless `kachok mcp` that holds
the lock passes the same keeper over the same list since B-136; one started with `--standalone`
passes none, because two engines on one list would open the same files twice.

### The torrent list, and who opens it

`store/StoredTorrents.kt` is the list on the disk — a `.torrent` copy and a `.properties` file per
torrent in `<config>/torrents` (B-81). It lives here and not in the window since
[B-136](../backlog/B-136-one-engine-that-remembers.md), because the window and a headless
`kachok mcp` both keep it.

**Exactly one engine opens it**, and the lock decides which. The first `kachok mcp` on a machine
with no window takes the lock, opens the list, and later `kachok mcp` processes attach to it
instead of building engines of their own — on the machine this was found on, every agent session
had started one, eight engines at once, each on its own port and DHT node. A window, when it
starts, calls `claimForWindow`: it says `window` after the secret, and a headless holder (one with
`onYield` set) answers `kachok/yielding`, stops its torrents so their records are written, lets go
of the lock and exits; the window then takes the lock and opens the same list. A holder that is a
window answers `kachok/stay`, and an older one hangs up on a word it does not know; either way the
new window hands its paths over and exits, as before.

**Letting go deletes the file before it closes the port, and taking the file waits out its
readers** ([B-192](../backlog/B-192-a-window-taking-a-yielded-lock-renames-over-an-open-file.md)).
The window reads a port that no longer answers as "gone" and renames its own file over the old one
straight away. On Windows that rename fails with `AccessDeniedException` while any other handle has
the old file open, and the yielding holder used to have it open: it closed the port first and
only then read its secret back and deleted the file. Now everything the holder does to the file is
over before the port goes away. The rename in `writeLock` is also retried for up to a second while
it is refused, because other launches, agents and scanners read the file too.

**Opening it is one loop, and one torrent's failure is that torrent's**
([B-138](../backlog/B-138-one-missing-drive-does-not-cost-the-list.md)). `reopenStored` opens each
remembered torrent on its own; a refusal from the set is reported, and anything else — a drive that
has not woken up yet — is reported once and tried again every thirty seconds, then every five
minutes, while the torrent is still in the list. It used to stop at the first exception: a client
started before `D:` answered opened none of ten torrents.

## 2a. Code anchors

| File | What is there |
|---|---|
| `control/src/main/kotlin/io/github/youndie/kachok/control/SingleInstance.kt` | the lock, both halves of its handshake, `claimForWindow` and `onYield`, and `McpRelay` — the attached session a headless process pumps |
| `control/src/main/kotlin/io/github/youndie/kachok/control/store/Reopen.kt` | `reopenStored`, the one loop both the window and `kachok mcp` reopen the list with: a failure is that torrent's, and an unreachable one is tried again (B-138) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredTorrents.kt` | the torrent list on the disk, and `StoredTorrentsKeeper`, which writes an agent's changes into it |
| `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpServer.kt` | JSON-RPC 2.0, the twelve tools, the one resource |
| `control/src/main/kotlin/io/github/youndie/kachok/control/Rates.kt` | a rate as a person writes it — `10 Mbit/s`, `1.5 MB/s`, `off` — and said back in bits and in bytes (B-151) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredLimits.kt` | the client's limits in `limits.properties` beside the torrent list, read by whichever process owns the engine and written on every change (B-151) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpKeeper.kt` | what an agent changed, for a host that keeps a torrent list; the list's is `store/StoredTorrents.kt`'s `StoredTorrentsKeeper` |
| `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt` | the engine's state as `:wire`'s, shared by the socket and the MCP resource so the two cannot drift |
| `control/src/main/kotlin/io/github/youndie/kachok/control/ConfigDirectory.kt` | where this user's kachok keeps things, on each platform |
| `control/src/test/kotlin/io/github/youndie/kachok/control/SingleInstanceTest.kt` | a stale file, a stranger on the port, a wrong secret, a holder that yields, a reader holding the file during a takeover |
| `control/src/test/kotlin/io/github/youndie/kachok/control/mcp/McpServerTest.kt` | the tools against a real download on `:swarm` |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/mcp/AttachTest.kt` | the two halves as two real things: what the window holds is what the agent lists |
| `cli/src/test/kotlin/io/github/youndie/kachok/cli/mcp/RememberTest.kt` | a headless `kachok mcp` remembers across a restart, a second one attaches, and a window is given the engine |

## 3. How it is built

Nothing here constructs an engine, a dispatcher or a socket for peers. `McpServer` takes the
`TorrentSet`, the scope, the directory a torrent goes to when a call names none, the dispatchers and
a `write`; `SingleInstance` takes a configuration directory. Everything that decides how this client
behaves on the network was decided by whoever built the set.

`SingleInstance.agents` is the seam for the window: a `@Volatile` slot the surface fills once it has
an engine, and clears before it closes it. A connection that arrives while it is empty is told so.

## 4. Dependencies

| Kind | Name | What for |
|---|---|---|
| Module | [engine](engine.md) | the `TorrentSet` every surface hands over |
| Module | wire | `Snapshot` and the state types the resource serialises |
| Library | `kotlinx-serialization-json` | JSON-RPC frames, and the snapshot resource |
| Library | `kotlinx-coroutines-core` | tool calls run on the engine's scope |

## 5. Infrastructure and deploy

None of its own. It is a library linked into `:cli` and `:ui`, and ships inside whatever they ship.

## 6. Local setup

```bash
./gradlew :control:test
```

The MCP tools are exercised against `:swarm` — a tracker and a seeding peer on loopback — so the
claims are measured against a real download rather than a mock of one.

## 7. Configuration

None. The configuration directory is a parameter everywhere it is used, with the platform's real
answer as its default, so a test never writes into the developer's own.

## 8. Quirks

* **A connected agent gets a thread, and it is not the accept thread.** Handing three paths over
  takes microseconds, so the lock used to answer a caller on the thread that accepted it. An MCP
  session lasts as long as the agent does and `wait_for_completion` blocks for up to an hour, so a
  second agent would have waited for the first to go away.
* **The read timeout is cleared for `mcp` and not for `open`.** Two seconds is right for a launch
  handing over a path and wrong for a session that sits idle between tool calls. Zero means "until
  the other end closes", which is what the pipe an attached session stands in for does.
* **The mode word is new, and an older client does not know it — it reads it as a path.** Before
  B-117 everything after the acknowledgement was a path, so a client that has been running across
  an upgrade takes `open` or `mcp` for one and tries to open a torrent by that name, which fails
  where the file does not exist. The newer side is not left hanging: `kachok mcp` waits two seconds
  for `kachok/mcp`, does not get it, and builds an engine of its own. A window that has been up
  across an upgrade is the only place this happens, and restarting it is the whole fix.
* **`agents` is cleared before the set is closed, not after.** An agent connecting in between is
  told there is no engine, which is true, rather than handed one that is being torn down.
* **A goodbye is drained on both sides, and the two waits are one number.** `initialize` is answered
  inside `receive` and is already written when the pipe closes; a `tools/call` is answered from the
  engine's threads and is not. So the client waits for the calls it still owes before letting the
  socket go (`McpServer.finish`), and the spawned process waits for those answers to arrive. A tool
  call runs on a scope of the session's own — **a torrent does not**, and goes on downloading after
  the session that asked for it has gone, which is the point of attaching to a running client.
* **An agent's stdin reaching EOF half-closes the relay's socket; it does not close it.** Goodbye
  and *"I am no longer owed anything"* are different statements, and an agent that closes its pipe
  straight after a request is still owed that answer — the client is mid-call on its own threads and
  would finish into a socket that is no longer there. Shutting down the outgoing direction alone is
  the EOF the client needs to finish; it closes the other direction itself, and the wait for that is
  bounded, because the wait is politeness rather than correctness.
