---
id: B-222
title: "Closing the client while local discovery is starting throws, and the rest is not closed"
status: done
priority: P2
size: S
stage: m9-swarm
found_by: ci
---

# B-222 — Closing the client while local discovery is starting throws, and the rest is not closed

`RememberTest.whatWasAddedIsThereAfterARestart` failed once in CI on 2026-12-23 (run 51344838338, `build` on
`ubuntu-latest`), and `kachok mcp` had ended by an exception:

```
java.util.ConcurrentModificationException
  at java.util.ArrayList$Itr.next
  at io.github.youndie.kachok.engine.nat.LsdSocket.close(LsdSocket.kt:188)
  at io.github.youndie.kachok.engine.runtime.TorrentSet.close(TorrentSet.kt:879)
```

`LsdSocket.jobs` is a plain list. `start` adds two jobs to it from a coroutine of the set, and `close` walks and
clears it from whoever closes the client, with nothing between them. An agent that starts `kachok mcp`, adds one torrent
and hangs up closes it within that time. The same sixty times in a row on the Linux build machine passed, so it is rare.

**What it costs is more than a stack trace.** `TorrentSet.close` stops at that line: the listener, the DHT's socket and
the torrents after it are not closed, and `Mcp.engine` does not let go of the single-instance lock. The process ends, so
the system takes back the sockets; a window that closes its engine and goes on would keep them.

There is a second way through the same gap, read from the code and not seen: a `close` that comes before `start` has
opened its socket closes nothing, and the socket opened a moment later stays, with two jobs nobody cancels.

- Not this item: what each of the other closes in `TorrentSet.close` does when one before it throws, unless the fix
  makes that question go away.

- AC: a test closes an `LsdSocket` while it is being started, many times over, and neither throws nor leaves the socket
  open; it fails on the code as it is.
- AC: `close` before `start` leaves nothing open.
- Anchors: `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/nat/LsdSocket.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/runtime/TorrentSet.kt`,
  `cli/src/test/kotlin/io/github/youndie/kachok/cli/mcp/RememberTest.kt`

## What was built — 2026-12-23

`LsdSocket` keeps its socket, its two jobs and whether it is closed behind one lock. A `start` that finds itself closed when
its socket is open closes that socket and says "closed before it was open", which `TorrentSet.localDiscovery` then carries.
`close` is for good: nothing starts the same `LsdSocket` twice.

- **The second way was the common one.** On the class as it was, two hundred closes at moments spread over a start left the
  socket open in the first round, every time it was tried. The exception CI saw needs `close` inside the few instructions that add
  the jobs.
- **Whether a socket is open is asked of the port**: a second socket that does not offer to share it cannot be bound.
- **Left as it was**: a socket that cannot be bound is not closed by `start` either. It holds a descriptor and no port.
- **Two of the mutants became tests.** A `start` that refuses for no reason passed for a machine without multicast. And a closed
  `LsdSocket` could leave its announcer running: with nothing to announce it never touches the socket, so only the cancel in
  `close` ends it.
- **The first counts of the mutants were false, and the positive control showed it.** The tests had one fixed port, six runs of
  them went at a time, and each took the others' open socket for its own: mutants that change nothing were killed. Each run
  has a port of its own now. After the tests: 19 mutants on the changed lines, 15 killed. The other four change nothing: a buffer
  one byte longer or shorter than any announcement, and two that forget what is already closed.
