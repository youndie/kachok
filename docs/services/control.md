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
The socket followed in [B-196](../backlog/B-196-the-socket-and-its-backend-move-to-control.md), and
[B-202](../backlog/B-202-the-window-s-section-remote-control.md) gave it its second user: `kachok serve`
opens it, and so does the window.

## 2. API contracts

### The lock: one client per machine, and what a caller may be

A caller connects to the port named in `<config>/instance`, sends the secret on the next line, and
is hung up on if it is wrong. The client answers `kachok`. The caller then sends **one word** that
says what it is:

| Word | Then | Answer |
|---|---|---|
| `open` | one absolute path per line, until it closes | none; the paths appear in the window |
| `mcp` | JSON-RPC frames, one per line, until either end closes | `kachok/mcp`, then frames |
| `remote` | one question as JSON, `RemoteQuestion`: the devices, a new code, or revoke one | one answer as JSON, `RemoteAnswer`, a refusal in words included |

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

The messages and who may connect to `kachok serve` are [cli](cli.md) §2. What belongs here is the cut.
`WebSocketServer` checks `Origin` and speaks RFC 6455; `Backend` owns no socket and is handed each connection
through `Backend.connected`. So one backend stands behind two listeners, and **the listener a connection arrived
at is who it is**: the loopback one is the person at this computer, the network one asks. An address would not do:
a proxy or an emulator on this computer makes every stranger a caller from loopback.

Whoever sends hands over the message and goes on; each connection is written from a thread of its own, and of
snapshots it holds the newest. A client that has not taken what it was sent for five seconds is closed, and so is
one with 64 answers it did not read. Before [B-199](../backlog/B-199-the-listener-refuses-everything-unpaired.md)
one coroutine wrote to all of them in turn, and one asleep held up the rest.

**A magnet is fetched for whoever sends it** ([B-216](../backlog/B-216-the-backend-fetches-a-magnet.md)). Until it is a torrent it is in the snapshot's
`fetching` and not among its torrents: a hash, the link's name for it, and the sentence when it was given up. `Fetches` is
that list.

* **It leaves the list when its torrent is in the other one**, never before.
* **One that was given up stays**, for every client to see, until it is removed or sent again. The swarm takes a minute or more to
  say nothing, and whoever asked may have gone.
* **`remove` and `removeWithData` take it off** and end the fetch. One that has become a torrent meanwhile is removed as one.
* **A torrent of the list that cannot be opened is there too** ([B-242](../backlog/B-242-a-torrent-that-waits-for-its-disk-is-in-no-list.md)), with
  `isRemembered` and the reason, and with "kachok tries again until it can be opened." while that is so. Removed, it is forgotten
  and none of its files is touched, with `removeWithData` as well: which they are is not known without opening it.
* **Refused at once:** what is no magnet, a torrent that is here, a magnet that is being fetched.
* **It is not kept.** A client that closes forgets it.
* **It is one list for one engine** ([B-234](../backlog/B-234-every-fetch-is-in-one-list.md)). A magnet the window, a phone or an agent
  asks for is seen by the other two, any of them takes it off, and the same one twice is one fetch.
* **One hash is one row.** A torrent that came from a file meanwhile hides its magnet, and ends the row of one that was given up.

`added`, with the hash, answers `addTorrent` once the torrent is in the list, and `addMagnet` once the fetch has begun. Only
the client that asked gets it. A removal whose files could not be deleted is one `refused`: the first file, and how many more.

**A snapshot is whole for a phone too**, every file of every torrent: about 140 bytes a file, so 1.4 MB a second for ten thousand of them.
Measured and left so ([B-233](../backlog/B-233-a-snapshot-of-many-files-every-second.md)).

**What the disk refuses is a `refused` in words**, whichever request it was, and a failed `tools/call` for an agent
([B-241](../backlog/B-241-an-add-that-the-disk-refuses-is-not-answered.md)). An addition names the torrent, the folder and the reason, and leaves none of its files.

### The network listener

`RemoteListener` opens a second socket, on every IPv4 address of this computer, for the phones of the home
network. `kachok serve --remote` opens it ([B-200](../backlog/B-200-serve-remote-prints-how-to-pair.md)), and the window
does while its switch *Remote control* is on ([B-202](../backlog/B-202-the-window-s-section-remote-control.md)). `RemoteAccess` is what both use: the
devices, the identity and the code of this user's client, under one directory.

| Message | Direction | Carries | Answered by |
|---|---|---|---|
| `pair` | remote → backend | code, device name, version, the device id it had, if any | `paired`: device id, token, backend name, instance id |
| `hello` | remote → backend | device id, token, version | `welcome`: backend name, version; then snapshots |

* **Until it has said who it is** a connection has five seconds, a request head and messages of 4 KiB, and one of
  eight places; a ninth takes the place of the oldest. It is told one `refused` and closed, whatever it asked. It
  has five seconds again after `paired`.
* **After that** a message may have 4 MiB and 1 KiB, which is a `.torrent` of 3 MiB: about 150,000 pieces. A longer one closes the
  connection with 1009 and the limit in words; the size is checked before anything of that size is allocated.
* **One connection a device.** A newer one closes the older with 4000: a phone that lost its network is back before
  this side has noticed.
* **Revoked is closed at once**, with 1008.
* **A version is checked before the code is spent.** So is whether there is an engine: without one the caller is told
  to try again in a moment, and the code is still good.
* **Refused to a remote**, as `notForRemote`: `recheck`, `announce`, `sequential`, `move`, and a `directory` in
  `addTorrent` or `addMagnet`. They name a place on this computer's disk, or have no control on the phone
  (research D19).
* **No page may connect but its own**: a request with an `Origin` is answered 403. With a page (below) the one exception is
  the `Origin` that is the `Host` that was asked, when that is an IPv4 address or `localhost`. It is asked who it is like everybody.
* **The port is the caller's and never another one.** A taken one is the system's exception. It is not told to
  `PortMapper`, which maps the peers' port and has no way to hear of this one.
* **`close` returns when the port is free**, or after a second. Linux keeps a socket for as long as a thread is inside
  `accept`, so without waiting for that thread off and on again found its own port taken
  ([B-224](../backlog/B-224-a-closed-port-is-taken-a-moment-longer.md)).
* **IPv4 only.** The phone is given IPv4 addresses, and an IPv6 address of this computer may be one the internet
  reaches.
* **The addresses to show** are the private IPv4 ones of the interfaces that are up, a VPN's after the home's
  ([B-231](../backlog/B-231-a-vpn-s-address-stands-before-the-home-s.md)). **The name** is the first label
  of the host name, or "kachok at" and the address when the name is missing, `localhost` or an address.

**The page** ([B-252](../backlog/B-252-the-listener-serves-a-page.md)). `RemoteListener.page` is the files of a directory, `WebPage`, or null.
Nothing sets it yet, and without one a browser is told that this port speaks WebSocket.

* `GET` and `HEAD` of the files that were in the directory when it was opened, looked up by name, so that no path leads out of it.
  `x.gz` beside `x` is `x` for a browser that takes gzip. A browser asks each time whether it has the newest: `ETag`, 304.
* **Under an address and not under a name**, 421 otherwise. Whoever owns a name can point it at this computer, and their page would be of
  the same origin.
* **No other site's frame, and no script but its own**: a content security policy that names this address's socket.
* **Whoever fetches a file is no stranger**: a minute for each and one of twenty-four places, so that a slow browser does not keep a phone out.
  Until the request is read it is one, for a moment.
* **Taken away**, it hangs up on the browsers that are connected, with 1008, and on no phone. They stay devices.

**What the token does not protect against.** Nothing is encrypted. Whoever can read the network's traffic (the
router, or a device that can make itself one) reads the token, the list and every name in it, and may use the token
from anywhere on that network until the device is revoked. Whoever can alter the traffic sends commands, and one of
them deletes files; the page, too, can be altered on its way. A phone has no way to tell this computer from another that took its address, and gives that one
its token. The token keeps out the other devices of the home and nothing more. Anybody on the network can also be a
nuisance: five wrong codes cancel the one on the screen, and somebody who keeps opening connections takes the place
of a phone that has not said `hello` yet.

`version` is `:wire`'s `Version.CURRENT`, 1. It goes up when an older side can no longer be spoken to, not when a field is
added; a version outside `OLDEST..CURRENT` is refused with which of the two has to be updated.

A `refused` carries a `reason` beside its sentence: `codeExpired`, `codeUsed`, `codeWrong`, `notPaired`, `version`,
`notForRemote`, or `other`. A word a client does not know, or none at all, reads as `other`. The loopback socket
sends no other one, and refuses `pair` and `hello` in words.

`SingleInstance.remotes` is the slot a surface that keeps the devices fills, as it fills `agents`, with a `RemoteDesk` of
its listener, or of the devices alone while nothing listens. That one revokes, and says where the switch is to everything
else ([B-218](../backlog/B-218-kachok-remote-lists-revokes-and-shows-a-code.md),
[B-227](../backlog/B-227-a-phone-is-not-thrown-out-while-the-switch-is-off.md)). While the slot is empty the answer is the
same, from what is on the disk.

### Who was let in: a code, a token, a device

`remote/` keeps what a listener has to know, and opens no socket itself ([B-198](../backlog/B-198-the-devices-codes-tokens-and-revoking.md)).
The network listener is what asks it.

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
* **Its last connection** is when its connection ended, written then
  ([B-229](../backlog/B-229-last-connected-is-when-a-phone-came.md)). Its accepted `hello` is
  written too, when it comes, so a computer that is killed with a phone on it has that time.
* **Revoked is deleted**, and a revoked device and one that never was are told the same. If the file cannot be deleted the
  device is out until the next start, and stderr says that it will be back; it is in `undeleted` until then, and to
  revoke it once more is to try the file once more.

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
for ([B-215](../backlog/B-215-what-the-socket-changes-is-kept.md)). `serve --remote` passes the list's keeper since
[B-217](../backlog/B-217-serve-remote-is-the-machine-s-one-client.md); `serve` without it passes none, because it has no list. The window passes the one its own clicks write to.
A new torrent is told before its files are looked at: it is in every snapshot from then on, and a pause that
came first would be written down for a torrent the list does not have.
What is asked about one torrent is carried out in the order it was asked, whichever client asked, and so is what
is asked about the limits (B-237). Requests about different torrents do not wait for each other.

### The torrent list, and who opens it

`store/StoredTorrents.kt` is the list on the disk — a `.torrent` copy and a `.properties` file per
torrent in `<config>/torrents` (B-81). It lives here and not in the window since
[B-136](../backlog/B-136-one-engine-that-remembers.md), because the window and a headless
`kachok mcp` both keep it, and `kachok serve --remote` since
[B-217](../backlog/B-217-serve-remote-is-the-machine-s-one-client.md).

**Exactly one engine opens it**, and the lock decides which. The first `kachok mcp` on a machine
with no window takes the lock, opens the list, and later `kachok mcp` processes attach to it
instead of building engines of their own — on the machine this was found on, every agent session
had started one, eight engines at once, each on its own port and DHT node. A window, when it
starts, calls `claimForWindow`: it says `window` after the secret, and a headless holder (one with
`onYield` set) answers `kachok/yielding`, stops its torrents so their records are written, lets go
of the lock, hangs up on the agents attached to it and exits; the window then takes the lock and opens the
same list, and the agents attach to it
([B-269](../backlog/B-269-an-attached-agent-outlives-its-engine.md)). A holder that is a
window answers `kachok/stay`, and an older one hangs up on a word it does not know; either way the
new window hands its paths over and exits, as before.

**Letting go deletes the file before it closes the port, and taking the file waits out its
readers** ([B-192](../backlog/B-192-a-window-taking-a-yielded-lock-renames-over-an-open-file.md)).
The window reads a port that no longer answers as "gone" and renames its own file over the old one
straight away. On Windows that rename fails with `AccessDeniedException` while any other handle has
the old file open, and the yielding holder used to have it open: it closed the port first and
only then read its secret back and deleted the file. Now everything the holder does to the file is
over before the port goes away. The rename is also retried for up to a second while it is refused, because
other launches, agents and scanners read the file too. Everything else this module and the window keep in a
file is replaced by the same function, `replaceFile`
([B-237](../backlog/B-237-what-a-client-changed-is-lost.md)): the list, the limits, what is kept of the phones,
the window's settings.

**Opening it is one loop, and one torrent's failure is that torrent's**
([B-138](../backlog/B-138-one-missing-drive-does-not-cost-the-list.md)). `reopenStored` opens each
remembered torrent on its own; a refusal from the set is reported, and anything else — a drive that
has not woken up yet — is reported once and tried again every thirty seconds, then every five
minutes, while the torrent is still in the list. One that has a resume record and none of its files is such a failure too, made by
`expectItsFiles`: its folder may be the empty mount point of a disk that did not come up
([B-250](../backlog/B-250-a-disk-that-is-not-mounted-is-downloaded-to-again.md)). It used to stop at the first exception: a client
started before `D:` answered opened none of ten torrents.

## 2a. Code anchors

| File | What is there |
|---|---|
| `control/src/main/kotlin/io/github/youndie/kachok/control/SingleInstance.kt` | the lock, both halves of its handshake, `claimForWindow` and `onYield` |
| `control/src/main/kotlin/io/github/youndie/kachok/control/McpRelay.kt` | the attached session a headless process pumps, and how it follows the engine to the lock's next holder (B-269) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/store/Reopen.kt` | `reopenStored`, the one loop both the window and `kachok mcp` reopen the list with: a failure is that torrent's, and an unreachable one is tried again (B-138) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredTorrents.kt` | the torrent list on the disk, and `StoredTorrentsKeeper`, which writes an agent's changes into it |
| `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpServer.kt` | JSON-RPC 2.0, the twelve tools, the one resource |
| `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocketServer.kt` | one listening socket: `Origin`, the limits of a stranger, a reader and a writer for each connection |
| `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocket.kt` | the frame codec, RFC 6455's server half |
| `control/src/main/kotlin/io/github/youndie/kachok/control/Disk.kt` | what the disk refuses, as a sentence |
| `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt` | what a connection is sent, and what it may ask of the `TorrentSet`; what a remote may not |
| `control/src/test/kotlin/io/github/youndie/kachok/control/socket/` | both against the JDK's own client, the backend over a real download on `:swarm` |
| `control/src/main/kotlin/io/github/youndie/kachok/control/Rates.kt` | a rate as a person writes it — `10 Mbit/s`, `1.5 MB/s`, `off` — and said back in bits and in bytes (B-151) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredLimits.kt` | the client's limits in `limits.properties` beside the torrent list, read by whichever process owns the engine and written on every change (B-151) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpKeeper.kt` | what an agent changed, for a host that keeps a torrent list; the list's is `store/StoredTorrents.kt`'s `StoredTorrentsKeeper` |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/PairingCodes.kt` | the code on the screen, and what is said about one that is not (B-198) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteDevices.kt` | the paired devices: issuing a token, the first `hello`, revoking, one file each |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteIdentity.kt` | the instance id and the port, made once |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteListener.kt` | the network's socket: `pair`, `hello`, one connection a device, revoking (B-199) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteDesk.kt` | the questions and answers of the lock's word `remote`, and who answers them (B-218) |
| `control/src/test/kotlin/io/github/youndie/kachok/control/AskAboutRemotesTest.kt` | that word between two ends that are not of one release |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteAccess.kt` | what one client keeps for its remotes, in one place whichever process it is |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/QrCode.kt` | the QR code: byte mode, level M, versions 1 to 10, which is 213 bytes and eight addresses (B-200) |
| `control/src/main/kotlin/io/github/youndie/kachok/control/remote/HomeNetwork.kt` | which addresses a phone is given, and what this computer is called |
| `control/src/test/kotlin/io/github/youndie/kachok/control/remote/RemoteListenerTest.kt` | everything a stranger may try, by a client that may break the protocol; the paired phone beside it |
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
