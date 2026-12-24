---
id: B-243
title: "A torrent paused and removed without its disk comes back"
status: open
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
