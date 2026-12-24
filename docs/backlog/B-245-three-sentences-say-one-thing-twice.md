---
id: B-245
title: "Three sentences on the phone say one thing twice"
status: done
priority: P3
size: S
stage: remote-2-control
epic: feature-remote-control
found_by: walk
---

# B-245 — Three sentences on the phone say one thing twice

Found on 2026-12-24 in [the walk](B-211-the-walk-through-control.md):

- the sheet of a limit, under 700: "700 KiB/s = 700 KiB/s". The second half is there to turn 5120 into 5.00 MiB/s, and below 1024 it turns
  nothing;
- a file that could not be deleted: "/home/…/payload.bin was not deleted: /home/…/payload.bin". The exception's message is the path alone, and
  the reason, that access was denied, is in its class;
- the row of a magnet being fetched is "Getting the metadata" twice to somebody who listens to it: once for the bar and once for the words.

- AC: the sheet says the other unit only where it is another one.
- AC: the refusal names the path once and the reason. One the system does not explain has no colon.
- AC: the row is read once. A test asks the semantics.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/client/LimitSheet.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`,
  `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/TorrentRow.kt`

## What was done

- **The sheet** has the other unit from 1024 up. Under that the line is empty and keeps its place, so nothing moves at the fourth digit.
- **The refusal** is "X was not deleted: access denied". `IOException.why()` of `Disk.kt` is the reason without the file. Of what a deletion meets it knows
  two that Java leaves without words: a refused access, and a folder in the file's place. An agent reads the same reason, in brackets.
- **The row** has a bar without a name, since the words are beside it. The same bar is on the torrent's page. Where a bar stands alone,
  "Connecting", it still says so.

**Seen live** in the emulator against `kachok serve --remote`: 700 with nothing under it and 7005 with "7005 KiB/s = 6.84 MiB/s"; a torrent of ten thousand
files, one of whose folders was made read-only, removed with its data: "….part00000.bin was not deleted: access denied; and 499 more". The row of a
magnet was asked by a test and not listened to.

**Mutants:** 20 of `:control`, 14 killed on the first run. The other six were in the two sentences: an agent's was in no test, and has one since. On the last
run 18. The two that are left would fail for a file whose deletion Java refuses without any reason, and no test can make one do that; what `why()`
says of it is tested. In `:remote` none of the lines changed has a mutant.
