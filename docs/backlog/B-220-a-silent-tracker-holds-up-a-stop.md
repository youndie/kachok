---
id: B-220
title: "A tracker that never answers holds a stop back, and the record waits behind it"
status: open
priority: P2
size: S
stage: m9-swarm
epic: feature-resume
---

# B-220 — A tracker that never answers holds a stop back, and the record waits behind it

Found on 2026-12-23 while verifying [B-219](B-219-portmappertest-times-the-runners-adapters.md). Four
tests of `:engine` fail on the Linux build machine, on a clean `main` (`419e46d`) as much as on a
branch, and pass on `ubuntu-latest`, on `windows-latest` and on a Mac:

- `TorrentSetQueueTest.raisingTheLimitReleasesAndLoweringItHoldsTheNewest`
- `TorrentSetResumeDirectoryTest`, three of them, each in `awaitStopped()` after ten seconds

Their torrent's only tracker is `http://127.0.0.1:1/annc`. That machine is WSL 2, where a connection to
a closed port of the loopback is not refused: `curl` to ports 1, 9, 1234 and 54321 each ran out its
eight seconds. Everywhere else the refusal is instant, and the tests lean on it without saying so.

A fifth, of `:cli`, fails there for some of the time, on `main` (`c641dcd`) too:
`ShutdownTest.anInterruptedDownloadTellsTheTrackerAndLeavesAUsableRecord`, "the client did not stop" in thirty seconds.
Some of the time the port refuses as elsewhere, and all five pass.

**What it shows about the client, read from the code and not measured.** `Session.shutDown` and
`Session.pause` announce `stopped` first and only then close the peers, flush the disk and write the
resume record. `HttpTrackerClient` gives a connection 15 seconds and a request 30, and `announce` asks
the trackers one after another until one answers. So a tracker behind a firewall that drops packets,
which is what a dead tracker often is, holds the flush and the record back for 15 seconds, and three
of them for 45. A system that is shutting down does not wait that long.

- **The decision to take**: whether the record is written before the announce, or the announce of a
  stop has a deadline of its own, or both. The order has a reason of its own, written above
  `shutDown`: the tracker hears `stopped` while the peers are still up.
- **The tests then say which tracker they mean**: one that refuses, or one that is silent. A port
  nobody listens on is a different thing on different machines.
- Not covered: the `started` and the periodic announce, which hold nothing back but themselves.

- AC: with every tracker silent, a stop writes the record within a time the item names, and a test
  with a tracker that accepts and never answers holds it.
- AC: `./gradlew :engine:jvmTest` passes on the Linux build machine.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/tracker/HttpTrackerClient.kt`,
  `engine/src/jvmTest/kotlin/io/github/youndie/kachok/engine/runtime/TorrentSetResumeDirectoryTest.kt`,
  `engine/src/jvmTest/kotlin/io/github/youndie/kachok/engine/runtime/TorrentSetQueueTest.kt`
