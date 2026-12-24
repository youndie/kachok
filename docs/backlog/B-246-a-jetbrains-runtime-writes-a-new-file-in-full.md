---
id: B-246
title: "On a JetBrains Runtime a new torrent's files are written out in full"
status: done
priority: P3
size: S
stage: m9-swarm
epic: feature-remote-control
found_by: development
---

# B-246 — On a JetBrains Runtime a new torrent's files are written out in full

Found on 2026-12-24 while fixing [B-241](B-241-an-add-that-the-disk-refuses-is-not-answered.md). `FileSet` sets a new file's length with `RandomAccessFile.setLength` and counts on
the file being sparse (B-12, B-146). On JetBrains Runtime 25 it is not: the runtime writes zeros to the end.

A file of 100 MiB, `setLength` alone:

| Runtime | On the disk |
|---|---|
| JetBrains Runtime 25.0.4.1, macOS | 100 MiB, in about 0.1 s |
| JetBrains Runtime 25, Linux | 100 MiB, in 0.7 s |
| the same with `-Djbr.java.io.use.nio=false` | nothing |
| Temurin and OpenJDK 25 | nothing |

The installed package of the release has Temurin in it, so no release does this. A window started from the sources does, and so
would a package built with that runtime. There a torrent of 50 GiB is 50 GiB of writing before its first block, and it is refused when the
disk has less.

- AC: a decision: the property in the launchers, a refusal to build a package on such a runtime, or a way to set the length that no
  runtime changes. `FileChannel` cannot lengthen a file; a byte written at the end can, and what each file system makes of that is
  to be measured.
- AC: `FileSetTest.aFreshFileIsSparseRatherThanPreallocated` passes on that runtime. It fails there now, and nothing runs it there: the
  build takes whichever Java 25 it finds, and on the computer of this item that was the JetBrains one.
- Anchors: `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/storage/FileSet.kt`, `ui/build.gradle.kts`

## What was decided

**The property goes into the launchers**: the window's and the client's, `-Djbr.java.io.use.nio=false`, and into the tests of `:engine` and `:ui`. Another runtime does
not know it. It is one line for each, and it is in whatever is packaged, with any runtime.

Measured before that, on APFS with both runtimes, files of 1 to 300 MiB:

| How a file gets its length | On the disk |
|---|---|
| a byte at the last position | all of it up to 16 MiB, 16 KiB from 32 MiB on |
| a byte after the last position, cut off again | nothing |

The second needs no property and was not taken. On a disk that cannot leave a hole, as with exFAT, a byte far behind the end is every zero before it, on every
runtime, and those are the disks a large torrent is put on. This was reasoned, not measured.

**Checked** on JetBrains Runtime 25.0.4.1, macOS: `FileSetTest` passes, and the built client, given a torrent of 100 MiB nobody has, made a file that takes 0 KiB. With the property
turned back it took 102400 KiB. Not checked on Linux with that runtime. A window started from an IDE and not by Gradle does not get the property.
