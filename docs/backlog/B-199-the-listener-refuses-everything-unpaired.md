---
id: B-199
title: "The network listener refuses everything unpaired"
status: done
priority: P1
size: L
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-196, B-198]
---

# B-199 — The network listener refuses everything unpaired

[B-87](B-87-a-server-with-a-web-face.md) §3 asked for authentication before a bind address, and this is both. What `serve` does today
before a client has said a word was written for programs on this machine: it sends the whole list, gives
the connection a thread, waits for it without end, and allocates up to 16 MiB because a header said so.
The window's heap is 64 MB. Sized L and not the brief's M for that reason.

- **A second socket, and the socket a connection arrived at is its tier.** The network listener asks
  everybody for a token or a code, this computer's own programs included; the loopback one is `serve`'s
  and unchanged. The brief let any connection from loopback in; a proxy or an emulator on the computer
  would then let in everybody.
- **Until it has proved itself** a connection has five seconds, frames and messages of a few kilobytes,
  a small number of its kind at once, and gets nothing but one `Refused`. After it, a message has a limit
  too, the largest `.torrent` worth sending: today only a frame has one.
- **Each connection is written from its own side** and holds the newest snapshot, not a queue; one that
  takes nothing for some seconds is closed. Today one coroutine writes to all of them in turn, and a
  sleeping phone would stop the browser's snapshots.
- One connection per device; the newer closes the older.
- `recheck`, `announce`, `sequential`, `move` and a directory in `addTorrent` are refused to a remote.
- The port is kept and is the same at every start; one that is taken is the system's own error and never
  another port. It is not handed to `PortMapper`. The default is the owner's (research, Open question 7);
  until then it is a constant with that question beside it.
- `:control` says which addresses to show: every private IPv4 address of an interface that is up. And
  what the backend is called: the host name's first label, or "kachok at" and the address when there is
  no name worth showing.

- AC: from an address that is not loopback, a program that sends any request, bad JSON, a frame claiming
  16 MiB, an endless fragmented message, or nothing at all gets no snapshot and at most one `Refused`,
  and is closed within the five seconds; the heap does not grow by what it claimed.
- AC: the same from this computer to the network port.
- AC: with accepting remotes off nothing listens beyond loopback, read from the system's list of
  sockets and not from a field.
- AC: a revoked device's connection is closed at once and its next `hello` is refused with "this device
  is no longer paired".
- AC: a client that never reads and one that does, together: the second gets its snapshot every second,
  and the first is closed.
- AC: what the caller reads: refused, the sentence; when the engine is not there yet or is stopping, a
  sentence too, and not a silence.
- AC: a second `hello` of the same device is let in and the first connection is closed.
- AC: a `pair` with a version this side cannot speak is refused and the code is still good.
- AC: the port is the same after a restart; with it taken, nothing listens and the caller gets the
  system's sentence; the router is asked to forward the peer port and never this one.
- AC: on a computer with two networks both addresses are offered; with none, none is. A host name that is
  `localhost`, missing or an address gives "kachok at" and the address.
- AC: `docs/services/control.md` states what the token does not protect against, checked against this
  code.
- AC: `:control:mutationTest` leaves no survivor in what decides who is let in.
- AC, for the study: `b-199.json` is in the ledger before this merges, with every field of the frozen table; the mutants' fields are filled.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocketServer.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocket.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/nat/PortMapper.kt`

## What was built — 2026-12-23

`RemoteListener` in `:control`, on a second socket, and a guard in `WebSocketServer` for whoever has not said who they are.
Nothing opens it yet: that is [B-200](B-200-serve-remote-prints-how-to-pair.md) and [B-202](B-202-the-window-s-section-remote-control.md).

- **Each connection writes for itself now**, `serve`'s loopback ones too. It holds the newest snapshot and up to 64 answers. One
  that takes nothing for five seconds, or leaves 64 answers unread, is closed.
- **Nine things had no answer in a document.** Seven have one now in [control](../services/control.md) §2: who gives way when there are
  more than eight strangers, the code each close carries, the 4 MiB a paired phone's message may have, the five seconds that
  begin again after `paired`, IPv4 alone, what is said while there is no engine, and what a page of a site gets. Two are only in
  the code: how long a client may take nothing, and that a device revoked while its `hello` is answered is still found.
- **The oldest stranger gives up its place**, not the newest. Eight programs that say nothing would otherwise keep every phone
  out for five seconds at a time.
- **The mutants of the first run**: 253, 56 survivors. Sixteen could change nothing: a buffer's size, a thread's
  name, a boundary that a clock never meets. After twelve more tests: 252 and 29, none of them in what decides who is let
  in. What is left is sizes and times that are one step off, and the names, and the pull request lists them.
- **One survivor was a hole in who is let in**: nothing tested that a stranger is not heard after its refusal, while it is
  being told goodbye. The code was right, and a test holds it now.
