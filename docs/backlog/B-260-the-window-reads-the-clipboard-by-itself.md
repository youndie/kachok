---
id: B-260
title: "The window does not read the clipboard by itself"
status: done
priority: P2
size: S
stage: phase-2-ui
epic: feature-ui
found_by: user
---

# B-260 — The window does not read the clipboard by itself

Decided by the owner on 2026-12-25. Since [B-73](B-73-drop-and-paste.md) the window read the clipboard whenever it came back into focus and offered
the magnet it found there. To find one it looked at whatever had been copied.

- AC: the clipboard is read when somebody pastes, with the toolbar's button or the keys, and at no other time.
- AC: the offer is gone, with its state and its picture.
- Anchors: `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/App.kt`,
  `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/main/MainWindow.kt`

## What was done

The effect that waited for the focus, the prompt, the two fields of `ClientModel` behind it and their tests are removed. Pasting is what it was,
but for one thing: a clipboard that another process holds is now caught there too. Only the removed code caught it.

That nothing reads the clipboard on focus has no test: what is left is one function that reads it, called from the button and from the keys.
