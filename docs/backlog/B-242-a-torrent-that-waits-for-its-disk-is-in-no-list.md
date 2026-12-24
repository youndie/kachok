---
id: B-242
title: "A torrent that waits for its disk is in no list"
status: done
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

## What was done

- **A row on every surface.** The list of rows without a torrent, which had the magnets, has these too. The window, a phone and an agent read it already, so
  the row is there with its reason, and *Remove* works on it. A phone with an older kachok shows it as well, as something that failed.
- **The reason** ends with "kachok tries again until it can be opened." The row goes when the torrent is open.
- **One that is refused and not tried again**, because its files are another torrent's say, has a row without that sentence. Only the standard error knew of it.
- **Removed, it is forgotten** and nothing is deleted. The window's dialog says so and has no checkbox, the phone's says "Its files stay on" and the
  computer's name.
- **`kachok mcp` and `kachok serve --remote`** open the same list the same way.

**Not done:** one whose `.torrent` is damaged is still [B-235](B-235-a-torrent-that-cannot-be-opened-cannot-be-removed.md). And one that is removed in the
moment in which it is being opened, which a disk that wakes up can make long, is opened after all, and has to be removed once more.

**Checked** by tests with a folder in the file's place. No disk was pulled out for it, and it was not looked at on a phone.

**Mutation testing** of the changed lines, on a Mac with OpenJDK: 49 mutants in `:control`, 46 killed and three timed out, and one in `:remote`, which lived. It was a default in
the phone's row that no row needed. The row says whether it has files now, and a test asks it of each kind of row. The window has no mutation testing: four changes were made by
hand, all caught.
