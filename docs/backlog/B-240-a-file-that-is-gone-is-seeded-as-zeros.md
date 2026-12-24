---
id: B-240
title: "A torrent whose file was deleted is complete, and seeds zeros"
status: open
priority: P1
size: S
stage: m9-swarm
epic: feature-resume
found_by: walk
---

# B-240 — A torrent whose file was deleted is complete, and seeds zeros

Found on 2026-12-24 in [the walk](B-211-the-walk-through-control.md), and repeated twice by hand on macOS:

1. A torrent of 160 MiB is downloaded. Its SHA-256 is the expected one.
2. It is removed from the list and its file is kept. Then the file is deleted in the file manager.
3. The same `.torrent` is added again. It says *Seeding, 100 %* at once. On the disk is a new file of the full length and
   nothing but zeros in it.

The same happens without a removal: the client is closed, the file is deleted, the client is opened.

The resume record outlives the file and vouches for every piece of it. `FileSet.open` knows which files it has just created
(`fresh`) and tells nobody but the Windows mark; `Session.restore` reads the record and believes it.
[B-24](B-24-startup-verification-of-existing-data.md) decided to trust the record because "a record can only over-claim if it was
written for pieces that were then lost", and took that to be impossible. Somebody who deletes a file does it.

The person believes that they have the file. Peers get blocks that fail their check. *Force re-check* repairs it, if one knows to
press it.

- AC: a piece that lies in a file which was not there when the torrent was opened is not taken from the record. The other pieces are,
  and are not read again.
- AC: a file shorter than its declared length is asked the same question, and the answer is written here.
- AC: the test does what the three steps above do, with a torrent of two files of which one is deleted.
- AC: B-24 says what became of its decision.
- To be looked at first: a download folder on a disk that is not mounted. On Linux its mount point is an empty directory of the
  system's disk. By the code the torrent would be made there from nothing and called complete; nobody has tried it.
- Anchors: `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/storage/FileSet.kt`,
  `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`
