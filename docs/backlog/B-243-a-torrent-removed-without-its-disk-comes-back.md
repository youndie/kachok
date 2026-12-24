---
id: B-243
title: "A torrent paused and removed without its disk comes back"
status: done
priority: P2
size: S
stage: m9-swarm
epic: feature-remote-control
found_by: walk
---

# B-243 — A torrent paused and removed without its disk comes back

Found on 2026-12-24 in [the walk](B-211-the-walk-through-control.md), three steps, done twice:

1. The disk goes while a torrent is downloading. The torrent is in *Error*, "writer: Input/output error".
2. *Pause*, on the phone. Nothing changes but the sentence, which is now "commands: Bad file descriptor".
3. *Remove with data*. The row leaves both lists. The torrent's record stays, and at the next start the torrent is back.

Without step 2 the record is deleted.

By the code: the pause flushes, the flush throws, and the session's `commands` loop ends with it. The stop that a removal sends is read by
nobody, `TorrentSet.remove` waits for it when the progress is to be forgotten (`awaitStopped`), and `keeper.removed` is after that. The
window's commands go through one loop with the same call in it. That one waiting would stop every later command of the window; it was
not tried.

- AC: a command that fails is that command's failure: the next one is carried out, a stop above all.
- AC: a removal does not wait for ever, and a torrent that has left the list does not come back.
- AC: a test with a storage whose flush throws does the three steps.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/runtime/TorrentSet.kt`

## What was done

- **A command that fails is that command's failure.** The loop goes on to the next one, and the session says "pause: Bad file descriptor". What it
  said before stays: a writer that lost its disk is why the pause failed too, and in the walk the second sentence replaced the first. The
  mark goes when a command of the same kind works again.
- **A stop ends the session** whatever fails in it.
- **A removal with the data** waits ten seconds for the session to end by itself, then cancels it and waits as long again. What is left undone is the word to the
  tracker. This is needed without any broken disk: a tracker that takes a connection and says nothing holds a stop for thirty seconds. The
  stop itself still waits that long, which is [B-220](B-220-a-silent-tracker-holds-up-a-stop.md).

**Checked** with a storage whose flush throws, for the pause and the stop. A set makes its own storage, so the three steps were done once with a real one: an image of
a disk detached by force under a running torrent on macOS. The pause said "pause: Bad file descriptor", the removal took 5 ms, and no record was there.
That one is not kept as a test. With the silent tracker there is a test of the whole set.

@@MUT@@
