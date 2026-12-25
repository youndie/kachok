---
id: B-259
title: "A magnet is saved to the settings' folder, not to the one its dialog said"
status: done
priority: P1
size: S
stage: phase-2-ui
epic: feature-ui
found_by: user
---

# B-259 — A magnet is saved to the settings' folder, not to the one its dialog said

Reported on 2026-12-25 against v0.1.248 as [issue 243](https://github.com/youndie/kachok/issues/243): *Save to* in the add dialog is
ignored, and changing the folder in the settings is what helps. The report also finds the settings' own row confusing: beside the
chosen folder stands `default …nikita/Downloads`, whose hint shows a path that is not the one in use.

- AC: a file and a magnet are both saved where their dialog said, with another folder in the settings.
- AC: the settings do not show a second path beside a folder somebody chose.
- Anchors: `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/ClientModel.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/App.kt`,
  `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/Settings.kt`

## What was done

- **The folder.** In v0.1.248 a file obeyed its dialog and a magnet did not: when the metainfo came, `ClientModel` built a new dialog state
  from the settings' folder and opened the torrent with that. [B-234](B-234-every-fetch-is-in-one-list.md) replaced that code after
  the release and the folder has been right on `main` since, without anybody having known that it was wrong. No test would have
  noticed it going wrong again: every test of the window had one folder for both. `SaveToTest` has two.
- **The dialog's note** was wrong on `main` too. It says *Default: the folder from Settings* and named the folder of the last torrent,
  because the two came in one parameter. They are two now.
- **The settings' row** draws the default folder only while it is the one in use. This narrows the design's rule that a default is
  printed beside every field: a number's default is a measurement and worth seeing beside another number, a folder's is not advice.
  What [B-179](B-179-a-long-default-squeezes-the-settings-label.md) decided about a long default holds while it is drawn.
