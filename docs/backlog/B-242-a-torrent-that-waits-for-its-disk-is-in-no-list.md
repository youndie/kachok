---
id: B-242
title: "A torrent that waits for its disk is in no list"
status: open
priority: P2
size: S
stage: m9-swarm
epic: feature-ui
found_by: walk
---

# B-242 — A torrent that waits for its disk is in no list

Found on 2026-12-24 in [the walk](B-211-the-walk-through-control.md). The window was started while the file of one of its two torrents could not be opened. That torrent was in the
list of neither the window nor the phone. Only the standard error said:

> kachok: payload.bin cannot be opened yet (… (Permission denied)); trying again

When the file could be opened again, the torrent was back within half a minute, as
[B-138](B-138-one-missing-drive-does-not-cost-the-list.md) promises. Until then a person with a disk that is not plugged in sees a list
without its torrents, and may add them again.

- AC: a remembered torrent that cannot be opened yet has a row, in the window and in a snapshot, with the reason and that it is tried again.
- AC: it can be removed, as in [B-235](B-235-a-torrent-that-cannot-be-opened-cannot-be-removed.md), which is the same row for one
  that will never open.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/store/Reopen.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/ClientModel.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt`
