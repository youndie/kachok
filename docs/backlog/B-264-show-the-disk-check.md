---
id: B-264
title: "Show the disk check while transfers are paused"
status: done
priority: P2
size: S
stage: phase-2-ui
epic: feature-ui
found_by: user
---

# B-264 — Show the disk check while transfers are paused

On a torrent with 2 153 pieces and 41% downloaded, *Force re-check* left the row saying
*Paused* at 41%. The counter in the details panel went from 36 to 589. A second press
could queue another pass. The engine pauses transfers during a check ([B-59](B-59-force-re-check.md)).

- AC: the session publishes zero of the full piece count before flushing. A paused torrent
  stays paused afterwards. Covered by `SessionTest#aRecheckLeavesAPausedTorrentPaused`.
- AC: the window and the phone show *Checking* during the pass, ahead of *Paused* and
  *Queued*. Both read the same cases from `wire/src/tables/resources/torrent-states.tsv`
  ([B-232](B-232-what-the-phone-knows-and-says.md)). The window uses the same fraction
  for the bar and the percentage. Covered by `SessionRowTest#aCheckingRowCountsPiecesAndNotBytes`
  and `TorrentListTest`.
- AC: the desktop toolbar explains why the three transfer buttons are disabled while the
  check runs. The phone also prevents a pause or resume during the pass. Covered by
  `ToolbarStateTest#theCheckExplainsWhyTheTransportButtonsAreDisabled` and
  `RemoteAppTest#ofATorrentThatIsBeingCheckedItSaysThePieces`.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`,
  `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/session/SessionRow.kt`,
  `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/TorrentList.kt`.
