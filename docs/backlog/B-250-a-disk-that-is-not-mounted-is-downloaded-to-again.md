---
id: B-250
title: "With its disk not mounted, a torrent is downloaded again into the empty mount point"
status: open
priority: P2
size: S
stage: m9-swarm
epic: feature-resume
found_by: development
---

# B-250 — With its disk not mounted, a torrent is downloaded again into the empty mount point

Seen in the code on 2026-12-24 while fixing [B-240](B-240-a-file-that-is-gone-is-seeded-as-zeros.md), and not tried. A disk of `/etc/fstab` that did not come up leaves its mount point, an
empty directory of the system's disk. kachok opens the torrent there, finds no file and makes them all. It called them complete before
B-240; since then it downloads them again and may fill the system's disk. The old files are untouched: they are
back when the disk is.

A folder somebody emptied on purpose looks the same.

- AC: tried on Linux, in a mount namespace of its own if not on a real disk.
- AC: a remembered torrent that had pieces and has none of its files is not started. It is in the list, says that its files are gone, and
  offers what there is to do: look again, or download again.
- AC: one file of several that is gone is downloaded as now.
- Anchors: `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/storage/FileSet.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/store/Reopen.kt`
