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

How something outside this process reaches the client running inside it. Three things, and from a
distance they are one thing:

* **the single-instance lock** — a loopback socket and a secret in the user's configuration
  directory, which is how a second launch hands its `.torrent` to the client that is already
  running rather than becoming a second one;
* **the MCP server** — the Model Context Protocol surface an agent drives, over the same eleven
  task-shaped tools whichever process is holding the engine;
* **the `:wire` socket** — the WebSocket `kachok serve` opens, and the backend that sends its clients
  the state and carries out what they ask.

It owns no engine and starts nothing. Every entry point here is handed a `TorrentSet` that some
surface already built, which is what lets the same code answer an agent from inside the window and
from inside a headless process.

**Why it is a module and not part of a surface.** Until
[B-117](../backlog/B-117-one-client-for-the-window-and-the-agent.md) the MCP server lived in `:cli`
and the lock lived in `:ui`, which was right while each was used by one surface. After it, each is
used by both — the window has to *answer* MCP, the headless process has to *speak* the lock's
handshake — and `:ui` may not depend on `:cli` ([cli](cli.md) §1: the UI must be able to replace
that module). Two copies of a handshake is how the two halves of one protocol come to disagree.
The socket followed in [B-196](../backlog/B-196-the-socket-and-its-backend-move-to-control.md), ahead of
its second user: only `kachok serve` opens it so far.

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

### The `:wire` socket

The messages and who may connect are [cli](cli.md) §2: they are the contract of `kachok serve`, the one
thing that opens it. What belongs here is the cut. `WebSocketServer` binds the loopback address, checks
`Origin` and speaks RFC 6455; `Backend` owns no socket and is handed each connection through
`Backend.connected`, so a second listener needs no second backend.

**`:wire` has the words for a caller that is not on this machine, and nothing here says them yet**
([B-197](../backlog/B-197-wire-pair-hello-and-why-a-refusal.md)). The loopback socket refuses both requests in
words; the listener that answers them is [B-199](../backlog/B-199-the-listener-refuses-everything-unpaired.md)'s.

| Message | Direction | Carries | Answered by |
|---|---|---|---|
| `pair` | remote → backend | code, device name, version, the device id it had, if any | `paired`: device id, token, backend name, instance id |
| `hello` | remote → backend | device id, token, version | `welcome`: backend name, version |

`version` is `:wire`'s `Version.CURRENT`, 1. It goes up when an older side can no longer be spoken to, not when a field is
added; a version outside `OLDEST..CURRENT` is refused with which of the two has to be updated.

A `refused` carries a `reason` beside its sentence: `codeExpired`, `codeUsed`, `codeWrong`, `notPaired`, `version`,
`notForRemote`, or `other`. A word a client does not know, or none at all, reads as `other`. Every refusal the
backend sends today is `other`.

### Who was let in: a code, a token, a device

`remote/` keeps what a listener has to know, and opens no socket itself ([B-198](../backlog/B-198-the-devices-codes-tokens-and-revoking.md)).
Nothing uses it yet.

* **A code** is eight characters of an alphabet without look-alikes; case, spaces and dashes are ignored. One at a
  time, for two minutes by the monotonic clock, used once: checking and spending it are one step under one lock. It is
  in memory and nowhere else.
* **A refused code says which it was.** `codeExpired` for one that ran out, was replaced or was cancelled because nobody
  could see it any more; `codeUsed`; `codeWrong` for one that was not on the screen lately. The last sixteen are
  remembered for this, and presenting one of them is not counted as a guess.
* **Five wrong ones cancel the code that is shown.** It then says that too many were tried, with the reason
  `codeExpired`, because what the phone does about it is the same. Anybody on the network can do this to a code.
* **A token** is 256 random bits, said once. The disk has its SHA-256, compared in constant time.
* **A phone is a device from its first `hello`**, which has five seconds from the answer to `pair`. A device it says it
  was is replaced then and not before, so a phone that never got the answer still has its old pairing. The id it names
  is not proved: whoever holds a good code and knows another device's id can take that device's place in the list.
* **Its name** is a stranger's text: 64 characters, without control characters, line breaks and marks that turn the text
  around; "a phone" when nothing is left.
* **Its last connection** is the last `hello` that was accepted, written then. When a connection ends the record is
  written again only if the disk had refused it.
* **Revoked is deleted**, and a revoked device and one that never was are told the same. If the file cannot be deleted the
  device is out until the next start, and stderr says that it will be back.

On the disk, under a directory of its own that only this user may read:

| File | What is in it |
|---|---|
| `devices/<id>.properties` | name, when it was paired, its last connection, the SHA-256 of its token |
| `instance.properties` | the id phones know this client by, and its port; made once |

One that cannot be read is said once on stderr. A device's costs that device its pairing and nobody else's; the
instance's makes this client a new one to phones that pair from then on.

On Windows there are no permissions to give: the files have those of the directory they are in, and a test reads that they name neither
`Everyone` nor `Users`.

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

`Backend` is handed one too and tells it the same changes, but for the tiers, which `:wire` has no request
for ([B-215](../backlog/B-215-what-the-socket-changes-is-kept.md)). `serve` passes none, because it has no list.
A new torrent is told before its files are looked at: it is in every snapshot from then on, and a pause that
came first would be written down for a torrent the list does not have.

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
| `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocketServer.kt` | the listener: loopback, `Origin`, one thread a connection |
| `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocket.kt` | the frame codec, RFC 6455's server half |
| `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt` | what a connection is sent, and what it may ask of the `TorrentSet` |
| `control/src/test/kotlin/io/github/youndie/kachok/control/socket/` | both against the JDK's own client, the backend over a real download on `:swarm` |
| `control/src/main/kotlin/io/github/youndie/kachok/control/Rates.kt` | a rate as a person writes it — `10 Mbit/s`, `1.5 MB/s`, `off` — and said back in bits and in bytes (B-151) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredLimits.kt` | the client's limits in `limits.properties` beside the torrent list, read by whichever process owns the engine and written on every change (B-151) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpKeeper.kt` | what an agent changed, for a host that keeps a torrent list; the list's is `store/StoredTorrents.kt`'s `StoredTorrentsKeeper` |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/PairingCodes.kt` | the code on the screen, and what is said about one that is not (B-198) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteDevices.kt` | the paired devices: issuing a token, the first `hello`, revoking, one file each |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteIdentity.kt` | the instance id and the port, made once |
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
