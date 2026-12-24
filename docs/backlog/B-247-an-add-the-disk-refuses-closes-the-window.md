---
id: B-247
title: "Adding a torrent that the disk refuses closes the window"
status: done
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

## What was done

- **The dialog comes back** with the sentence of `addOrSayWhy`, as it was filled in, and *Add* can be pressed again: the reason may be gone by
  then. Another folder takes the sentence away. A dialog somebody has open meanwhile is not taken from them: the failed one waits until it is
  closed, and several come one after another.
- **The set's own refusal** goes the same way. That it closed the window too was seen in the code: the dialog asks beforehand, and an agent or a phone can
  add the same torrent before *Add* is pressed.
- **A `.torrent` kachok was started with** gets a dialog too when it cannot be opened. It said nothing before, and one that is no torrent still
  says so in standard error only.
- **A torrent whose files cannot be read** during the check after *Add* is taken out of the set again, so that the next try is not refused as a second one.
  Nothing tests that one: a disk that fails between the two is not made easily.
- **A magnet** never closed the window. Its row said what Java says, which can be a path and nothing else; now it has the same sentence.

**Checked** by tests that run the window's whole content with its engine, with a folder in the file's place. The application itself was not started for it.

**Broken by hand:** `:ui` has no mutation testing. Seven changes were made one at a time: each of the two refusals let through, the dialog taken from
somebody, the start's failure dropped, Java's words for a magnet, the sentence kept with another folder, a refused torrent remembered. Six
were caught at once, and the third after its test was made to wait for one more round of the loop.
