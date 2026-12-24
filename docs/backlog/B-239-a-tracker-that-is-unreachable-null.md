---
id: B-239
title: "A tracker that refuses the connection is \"unreachable: null\""
status: open
priority: P3
size: S
stage: m9-swarm
---

# B-239 — A tracker that refuses the connection is "unreachable: null"

Seen on the phone in [B-208](B-208-one-torrent-on-the-phone.md)'s live run: a torrent whose tracker is `http://127.0.0.1:1/annc`, where
nothing listens, says "tracker http://127.0.0.1:1/annc is unreachable: null". The message is the exception's, and the JDK's HTTP client
throws a `ConnectException` that has none.

- AC: a tracker that refuses the connection, one whose name does not resolve and one that does not answer in time each say which it was.
- AC: no message of a tracker ends in "null", over HTTP or UDP.
- AC: a test per case against a real socket.
- Anchors: `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/tracker/HttpTrackerClient.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/tracker/UdpTrackerClient.kt`
