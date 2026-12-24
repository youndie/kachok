---
id: B-240
title: "A torrent whose file was deleted is complete, and seeds zeros"
status: done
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

## What was done

`FileSet.open` keeps the length each file had before it gives it the full one, and nothing for a file it has made. A piece is taken from the
record only if all of its place was within that. `Session.restore` takes the others out and saves the record before the check begins:
the files have their length back by then, and the next start would see nothing wrong. Between the opening and that save there is a
moment in which a killed client would still leave the old record.

- **A deleted file:** its pieces go, one that it shares with a neighbour too. The neighbour's own are kept and not read.
- **A file shorter than it should be** is asked the same question: what ends before the cut is kept, what reaches past it is not. The test
  has both sides of the byte.
- **A file that was changed and has its length** is believed as before. B-24's decision stands for it.

**A disk that is not mounted** was looked at by the code and not tried. Where the mount point is left as an empty directory, on Linux with a disk of
`/etc/fstab`, the torrent is opened there, its files are made, and it was called complete. Now it has nothing and is downloaded again, onto the
wrong disk. That is honest and still not what the person wants: [B-250](B-250-a-disk-that-is-not-mounted-is-downloaded-to-again.md). Where the directory goes with the disk, as on macOS and Windows, it
cannot be opened and is tried again ([B-138](B-138-one-missing-drive-does-not-cost-the-list.md)). When the disk is back, the record has no pieces and all of them are read: slow, and nothing is lost.

**Mutation testing** of the changed lines, on a Mac with OpenJDK. Of 26 mutants 21 were killed and five lived:

- Four were the two defaults of the interfaces. A sink has none now and must say what it found; that a storage which says nothing leaves the record
  alone has a test, `SessionTest#aStorageThatKnowsNothingLeavesTheRecord`.
- `resume?.save` as `resume!!.save` is the same: the record came from that store.

The mutants of `Crypto.jvm.kt`, which the run renames to get past a fault of the tool, are not of this change and are not counted.
