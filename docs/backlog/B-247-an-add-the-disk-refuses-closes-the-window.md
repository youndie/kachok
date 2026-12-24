---
id: B-247
title: "Adding a torrent that the disk refuses closes the window"
status: open
priority: P1
size: S
stage: m9-swarm
epic: feature-remote-control
found_by: development
---

# B-247 — Adding a torrent that the disk refuses closes the window

Found on 2026-12-24 while fixing [B-241](B-241-an-add-that-the-disk-refuses-is-not-answered.md), and tried once: a torrent of one file, `payload.bin`, and in the folder where it is
to be saved a folder with that name. *Add* in the window's dialog, and kachok is gone: no window, no process, no message.

`ClientModel.run` opens an accepted torrent in its own loop and catches nothing. The exception ends the loop, whose `finally` closes the
set and calls `onStopped`, and that is `exitApplication`. Every other torrent stops with it. The trace is in standard error, where nobody
who started an application looks.

Any `IOException` of the disk does it: a folder that may not be written, a volume that is gone since the dialog was opened. A full disk
does not in the released package, where a new file takes no space
([B-246](B-246-a-jetbrains-runtime-writes-a-new-file-in-full.md)).

- AC: the window stays and says which torrent, which folder and why. `addOrSayWhy` of `:control` has the sentence.
- AC: a torrent the set itself refuses, by `IllegalArgumentException`, is looked at too: the dialog asks before, and what happens when
  the answer has changed since was not tried.
- AC: a magnet whose torrent the disk refuses says so in its row, as it does for a phone.
- Anchors: `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/ClientModel.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/App.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/Disk.kt`
