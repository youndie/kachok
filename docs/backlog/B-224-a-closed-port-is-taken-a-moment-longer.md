---
id: B-224
title: "A port the client has just closed is taken for a moment longer, and off and on again says so"
status: done
priority: P1
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: ci
---

# B-224 — A port the client has just closed is taken for a moment longer, and off and on again says so

Two tests of `RemoteControlTest` failed in one CI run on 2026-12-23 (run 51427929585, `build` on
`ubuntu-latest`), and a third, of `serve --remote`, in the next one (51431219816). All three had closed the listener and
opened its port again:

```
whenItEndsThePortIsFree           java.net.BindException: Address already in use
aQuestionDoesNotOutliveTheScreen  not in time: the phones; there is RemoteBody$BindFailed
aPhoneIsLetInWithWhatWasPrinted…  remotes cannot connect to port 32803: Address already in use
```

Nobody else had the port of the first two: `freePort` takes it from below the range the systems hand out. It is still
the client's own. (The third took its port from that range, so there somebody else is possible too, and its `freePort`
now does as the window's.) `WebSocketServer.close` closes the socket while `kachok-ws-accept` is blocked in `accept`, and on
Linux the kernel keeps the socket for as long as that call lasts. `close` wakes the thread and does not wait for
it, so the port is free when the thread has next been given a processor.

Measured without kachok: a server socket, a thread in `accept`, `close`, and `bind` to the same port at once, 400
times on two cores of the Linux build machine with eight busy loops on them (JDK 25.0.5.1).

| | taken | longest |
|---|---|---|
| `close`, `bind` | 11 of 400, and 5 of 400 the second time | 20 ms |
| `close`, wait for the accepting thread, `bind` | 0 of 400 | |
| `close`, `bind`, on the Mac, 2 000 times, not loaded | 0 | |

The same with kachok's own `WebSocketServer`, 400 times, twice in turn with the change and without:

| | taken | the longest `close` |
|---|---|---|
| before | 14 of 400, and 14 | 0.8 ms |
| after | 0 of 400, and 0 | 15 ms |

**A person sees it too.** Off and on again on a busy Linux computer can say that the port is taken when the
only one who had it was this window, and off and on is what the section offers against a taken port.

- Done looks like: `WebSocketServer.close` returns when the accepting thread has ended, or after a second.
- AC: a test in which that thread is slow to leave fails without the wait, and so does one in which it never leaves and
  `close` has no bound.
- AC: on Linux, under load, closing and opening the listener's port fails without the change and does not with it.
- AC: closing with a connection open takes no longer than it did.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocketServer.kt`,
  `ui/src/desktopTest/kotlin/io/github/youndie/kachok/ui/session/RemoteControlTest.kt`
