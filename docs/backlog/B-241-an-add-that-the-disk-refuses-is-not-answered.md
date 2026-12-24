---
id: B-241
title: "A torrent that the disk refuses is not answered"
status: open
priority: P1
size: S
stage: remote-2-control
epic: feature-remote-control
found_by: walk
---

# B-241 — A torrent that the disk refuses is not answered

Found on 2026-12-24 in [the walk](B-211-the-walk-through-control.md). A torrent of 160 MiB was sent from the phone to a computer whose disk had 58 MiB left. After ten seconds the
phone said:

> The computer did not answer.

It did not, though it was there: `Backend.open` threw `IOException: No space left on device`, `add` catches only
`IllegalArgumentException`, and the exception ended in the client's standard error. The same with a file that may not be
written. A person with this sentence looks at the Wi-Fi.

What had been created stays: a file of 57 MiB of a torrent that is in no list, on a disk that is now full.

- AC: an addition that the disk refuses is refused, with the system's reason and the folder, over the socket and to an agent.
- AC: no other request can end without an answer because of an exception of the disk. The list of requests is gone through, and what each
  does is written here.
- AC: files that the refused addition created are deleted. One that was there before is not touched.
- The window's own *Add* goes the same way through `open` and catches nothing either. That was read and not tried.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/storage/FileSet.kt`
