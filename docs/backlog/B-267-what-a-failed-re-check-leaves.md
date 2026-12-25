---
id: B-267
title: "A failed re-check stops the torrent and forgets its pieces, and the check at start-up cannot be paused"
status: done
priority: P2
size: S
stage: phase-2-ui
epic: feature-ui
found_by: review
blocked_by: [B-265]
---

# B-267 — What a failed re-check leaves, and a pause during the check at start-up

Three leftovers of [B-264](B-264-show-the-disk-check.md) and [B-265](B-265-a-failed-re-check-stays-checking.md):

1. A torrent that was transferring stayed paused after a re-check that failed. Nobody had paused it.
2. A re-check that stopped at a read left the picker empty while the state still counted the pieces. A resume fetched
   from the swarm what was on the disk, and the next record vouched for nothing.
3. *Pause* was disabled during the check at start-up, on the window and on the phone. Until B-264 it was taken: the
   session keeps the command and reads it when it begins, which is when the check ends.

- **The decision for the failed pass.** It is over, and the session goes on as after one that worked: the same lines
  bring the peers back. The error is published after that. A torrent that was paused or queued stays so.
- **The pieces it had go back into the picker, less those the pass had read and not found.** What it had not come to is
  neither proved nor disproved. The four figures of the state are counted from the picker, and the record is written
  at once where the disk allows it: the old one may vouch for a piece just found missing.
- **The check at start-up is told from a re-check by what the session says already**: a re-check holds the transfers
  and reports *paused* or *queued*, the one at start-up neither. No new field on the wire, so an older phone is not
  affected. During a re-check *Pause* stays disabled, as B-264 has it.
- Not covered, and as before B-264: nothing says that the press was taken. The window's row goes on saying *Checking*.
  The phone says "Pause sent" for five seconds and then "The computer did not answer.", which is not so: the pause is
  written down at once and carried out when the check ends.

- AC: after a re-check that failed, a torrent that was transferring dials its peers again and is not paused, and a
  queued one is still queued. **Automated:** `SessionTest#aRunningTorrentGoesOnAfterARecheckThatFailed`.
- AC: of three pieces, one gone, one sound and one that cannot be read, the last two are kept: in the state, in the
  picker and in the record. **Automated:** `SessionTest#aRecheckThatStopsHalfwayKeepsWhatItDidNotDisprove`,
  `StartupVerifierTest#theCheckNamesWhatItDidNotFind`.
- AC: a pause during the check at start-up is offered and carried out at its end. **Automated:**
  `SessionTest#aPauseBeforeTheStartIsCarriedOutAtTheStart`, `ToolbarStateTest#aTorrentCheckedAtStartUpCanBePaused`,
  `SessionRowTest#aRowTellsARecheckFromTheCheckAtStartUp`,
  `RemoteAppTest#aTorrentCheckedAtStartUpCanBePausedAndARecheckedOneCannot`.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`,
  `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/resume/StartupVerifier.kt`,
  `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/main/Toolbar.kt`,
  `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/TorrentList.kt`
