---
id: B-250
title: "With its disk not mounted, a torrent is downloaded again into the empty mount point"
status: done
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

## What was done

**Tried** on Linux on 2026-12-24, in a namespace of its own, with a bind mount for the disk and `kachok mcp`. A torrent of 4 MiB was at 100 %. With the disk not mounted and the client started
again it was at 0 % and downloading, and there was a new file of 4 MiB in the mount point.

A torrent of the list that has a resume record and none of its files is not opened now. It waits as one whose disk refuses does
([B-138](B-138-one-missing-drive-does-not-cost-the-list.md)), with a row in the window, on the phone and for an agent
([B-242](B-242-a-torrent-that-waits-for-its-disk-is-in-no-list.md)). In the same trial: nothing in the mount point, and 100 % when the disk was back.

- **To look again** nobody has to do anything: every thirty seconds for five minutes, then every five minutes.
- **To download again** is to remove the torrent and add it anew, and the row says so. A button for it would be a command on three surfaces for the rarer of the two cases. Whoever
  added the torrent asks for the download, so an addition does not look for the files.
- **A record without any pieces counts too.** Such a torrent loses nothing by being opened in the wrong place, but it would fill that disk.
- **One file of several** that is gone is downloaded as before: tried as well, 75 % stayed.

**Not covered:** a client that ended before it wrote the first record, and `kachok download`, whose record is beside the files. A disk that goes while the client runs is another matter.

**Mutation testing** of the changed lines of `:engine`, on a Mac with OpenJDK: 11 mutants, all killed. The rest was broken by hand four ways, all caught.
