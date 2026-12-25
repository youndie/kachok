---
id: B-252
title: "The listener serves a page, and lets that page connect"
status: done
priority: P1
size: M
stage: remote-4-web
---

# B-252 — The listener serves a page, and lets that page connect

The remotes' port speaks WebSocket and nothing else: a browser that opens it is told so, and a page that connects to it is
refused, because `RemoteListener` allows no `Origin` at all. Both are right without a page and in the way of one
([D22](../research/research-architecture.md#d22-the-remote-is-also-a-page-and-the-client-serves-it)).

- **The decision and its reason.** `WebSocketServer` answers `GET` and `HEAD` with the files of a directory it was given. It
  is written here, like the socket, because the run-time images are measured and a server library is not in them. It reads a
  file as it sends it: the page is megabytes and the window's heap is 64 MB.
- **A page may connect when its `Origin` is the `Host` it asked, and that is an IPv4 address or `localhost`.** A name is refused
  for the page and for the socket: whoever owns a name can point it at this computer, and their page would then be of the
  same origin.
- **Fetching the page is not being a stranger who says nothing.** A stranger has five seconds and one place of eight; a page
  of several files on a slow network needs longer, and must not push out a phone that is saying hello. The files get places
  and a deadline of their own.
- Rejected: Ktor's server, or the JDK's `jdk.httpserver`: a second listener or a second port, and a module in two images.
- Not covered: the page itself, and the switch. Without a directory the port behaves as today.

- AC: with a directory, its files come with their types, compressed where a compressed one lies beside it, and are not sent
  again to a browser that has them. A path out of the directory, a file that is not there and a method that is not `GET` or
  `HEAD` are refused.
- AC: a page from that port connects and is asked who it is like everybody. One from any other origin, and one under a name,
  is refused.
- AC: a page cannot be put into a frame of another site, and can run no script but its own.
- AC: eight slow readers of the page do not keep a phone from connecting, and a reader that stops reading is hung up on.
- AC: without a directory everything on that port is as before.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebSocketServer.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteListener.kt`

## What was done

`WebPage` is the files and the answers, a class of its own beside the socket; `WebSocketServer` asks for it at each request, so that it can come
and go while phones are connected. Each criterion is a test of `ListenersPageTest`, asked over a plain socket.

- **The place among the strangers is held until the request was read**, so a page of six files can, for a moment, take a phone's that is
  connecting. The phone asks again a second later.
- **A request head has 4 KiB**, as before. A browser sends the cookies of an address to every port of it, so at `localhost`, where many
  programs set them, it may be longer, and is hung up on.
- **Outside the item:** `WebSocketServerTest` asked the first interface that is up whether somebody listens there. A VPN's answers yes at
  any port, so the test failed wherever one is on; it asks another interface now.

**Mutants** of the changed lines of `:control`: 192, of which 177 are killed, 2 run into the time limit and 13 live. The first run left 31; one of
them was a file that was sent and kept its place, for which there is a test now. What lives changes nothing that can be seen: a `flush` before
the socket is closed (3), the size of a buffer and when its reading ends (6), how many bytes of the hash are in a tag (2), a limit that
no text of digits reaches, and a field that is written before it is read.
