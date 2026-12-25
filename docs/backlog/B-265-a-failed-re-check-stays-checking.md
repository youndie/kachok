---
id: B-265
title: "A re-check that fails leaves the torrent checking for good"
status: done
priority: P2
size: S
stage: phase-2-ui
epic: feature-ui
found_by: review
blocked_by: [B-264]
---

# B-265 — A re-check that fails leaves the torrent checking for good

[B-264](B-264-show-the-disk-check.md) publishes zero of the full piece count before the flush, and a row that has
no error reads *Checking* off those counters, ahead of *Paused*. Nothing put them back when the pass threw. The
error hid it until something else cleared the sentence, and then the row said *Checking* with *Pause*, *Resume* and
*Force re-check* disabled. Two ways there, both on a disk whose flush fails for a while:

1. A paused torrent, *Force re-check*. The periodic flush fails too and takes the sentence over, the disk recovers,
   and the next flush takes the sentence off.
2. A pause that fails, *Force re-check*, a second pause. That one has nothing to do, so it works and clears "pause:".

- **The decision.** A pass that fails, at the flush or at a read, puts back the counters of the pass before it. The
  failure is reported as it was, "check: …", and a cancellation is rethrown.
- Rejected: counting the failed pass as finished in the UI. The window and the phone read the same two numbers, and
  both would need a third to tell a pass that failed from one that runs.
- Not covered, and older than B-264: a torrent that was running when the pass failed stays paused, and *Resume* works.
  A pass that failed at a read leaves the picker empty, so a resume after it may fetch pieces that are on the disk;
  another *Force re-check* finds them.

- AC: after either road above the torrent is paused, with no error and no unfinished check. **Automated:**
  `SessionTest#aRecheckThatCannotFlushIsNotStillChecking`, `SessionTest#aRecheckAfterAPauseThatFailedIsNotStillChecking`.
- AC: a pass that fails at a read leaves no unfinished check either. **Automated:**
  `SessionTest#aRecheckThatStopsHalfwayIsNotStillChecking`.
- AC: a session cancelled during a pass ends without an error. **Automated:**
  `SessionTest#aRecheckThatIsCancelledIsNotAFailure`.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`,
  `engine/src/commonTest/kotlin/io/github/youndie/kachok/engine/session/SessionTest.kt`
