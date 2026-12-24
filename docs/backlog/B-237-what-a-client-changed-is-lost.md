---
id: B-237
title: "What a client of the socket changed can be lost"
status: done
priority: P1
size: S
stage: m3-storage
---

# B-237 — What a client of the socket changed can be lost

`BackendTest.whatAClientAddedPausedAndOrderedIsSoAfterARestart` failed once on the Windows job of
[kachok#211](https://github.com/youndie/kachok/pull/211), which changes nothing it touches: *not within ten seconds: resumed*. The torrent
was resumed and the list kept it as paused. There are two ways to get there, and both were in the code.

- **Two requests changed places.** Each was carried out in a coroutine of its own, on a pool. A client that sent `pause` and `resume` one
  after the other left the torrent paused in 99 of 200 tries on a Mac, in the engine's list and on the disk. So with two limits, or an order
  switched on and off.
- **On Windows a file somebody reads cannot be renamed over.** [B-192](B-192-a-window-taking-a-yielded-lock-renames-over-an-open-file.md)
  measured that and waits the reader out, for the lock file. The list of torrents, the limits, the phones' secrets and the window's settings
  took the first refusal as final and said so on stderr, where nobody looks.

Which of the two it was in that run is not known: the message on stderr is in the job's report and not in its log. The test reads the list in
a loop while it is being written, so the second is the likelier.

## What was decided

- What is asked about one torrent is carried out in the order it was asked, whoever asked. So is what is asked about the limits. Requests
  about different torrents do not wait for each other, and one that adds a torrent waits for nothing: a move takes as long as the copying.
- One function replaces a file, `replaceFile`, and the five places use it.

- AC: the last of what was asked about a torrent, or about the limits, is what is so. **Automated:**
  `BackendTest.whatIsAskedAboutOneTorrentIsDoneInTheOrderItWasAsked`, `BackendTest.theLimitsAreTheOnesAskedForLast`. Both fail in the first
  round when a request does not wait for the one before it.
- AC: a refused rename is tried again for a second, and a refusal that lasts is said. **Automated:** `ReplaceTest`. Its tests with a reader
  bite on Windows alone.
- Not this item: a window and a phone that change the same torrent in the same millisecond still read and write its entry past each other;
  and `FileResumeStore`, which writes its record again within seconds.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/Replace.kt`
