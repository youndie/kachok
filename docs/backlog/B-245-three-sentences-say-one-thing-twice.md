---
id: B-245
title: "Three sentences on the phone say one thing twice"
status: open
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
