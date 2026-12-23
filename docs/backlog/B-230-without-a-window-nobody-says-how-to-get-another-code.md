---
id: B-230
title: "Without a window neither side says how to get another code"
status: done
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: walk
---

# B-230 — Without a window neither side says how to get another code

Found on 2026-12-23 in [the walk](B-205-the-walk-through-pairing.md). `kachok serve --remote` prints one code when it
starts, and its last line is "the code works once and for 120 seconds". Two minutes later the terminal looks the same,
and the code on it opens nothing. The phone then says what the computer answers:

> this code has expired; show a new one

How to show one is `kachok remote code`, and neither the terminal nor the phone says so. The phone's own three steps make
it worse here: "In kachok, open Settings and find Remote control", on a computer that has no window.

- Done looks like: what `serve --remote` prints ends with how to get the next code, and the phone's steps are true for a
  computer without a window as well.
- AC: the last line `serve --remote` prints names `kachok remote code`.
- The steps on the phone are the design's words, so changing them is a change to its sample.
- Anchors: `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/PairingPrint.kt`,
  `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/pairing/PairingScreens.kt`

## What was done

**The terminal's last line** is "the code works once and for 120 seconds; kachok remote code shows another". `kachok remote
code` prints the same, so each code says how to get the one after it.

**The phone's steps have a line under them:** "No window there? Run kachok remote code." The owner chose it on 2026-12-23
over leaving the design's words alone. The design's own file has the line too, and `Pairing_Welcome.png` was drawn again
from it, by the tool whose picture of the file before was the old reference byte for byte. The screen is at 4.94 % of it.

Not done: *Type it instead* still says that the address and the code are "in kachok's *Settings*, under *Remote control*".
Whoever gets there has read the steps.
