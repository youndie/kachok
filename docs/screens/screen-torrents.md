---
id: screen-torrents
title: "Torrents, on the phone"
type: client_screen
platform: [android]
status: active
entry:
  android: "the start destination when there is a pairing"
parent_feature: feature-remote-control
calls_api: []
source: remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/ListScreen.kt
design:
  canvas: "docs/design/kachok-remote-control/canvas.json, page Torrents"
  references: remote/src/desktopTest/snapshots/design
  states:
    connecting: Torrents_Connecting
    empty: Torrents_Empty
    content: Torrents_Content
    stale: Torrents_Stale
    notpermitted: Torrents_NotPermitted
    lost: Torrents_Lost
    rowactions: Torrents_RowActions
    removedialog: Torrents_RemoveDialog
    refused: Torrents_Refused
---

# Screen: Torrents, on the phone

The computer's list, and what can be done to one of its rows.

## 0a. Code anchors

| What | File |
|---|---|
| The page: header, bands, rows, *Add a torrent* | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/ListScreen.kt` |
| One row, and the words and colours of each state | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/TorrentRow.kt` |
| The sheet and the questions | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/OverTheList.kt` |
| How a figure is written | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/Figures.kt` |
| What can be shown and what can be pressed | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteState.kt` |
| What decides all of it | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` |
| The states below as fixtures | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/ListSheet.kt` |
| Each press, and what is said when | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/RemoteAppTest.kt` |

## 0. Entry point and visibility

- **Entry point:** opening the app.
- **Shown when:** the phone has a pairing. Without one it is [screen-pairing](screen-pairing.md).

## 1. Screen states

A fixture and its golden are `Torrents_<State>`, 390×844. The app is dark only, as the design is.

- [x] **Connecting:** the computer's name, its address, a bar that moves, no rows
- [x] **Empty:** "Nothing here yet", and what *Add a torrent* takes
- [x] **Content:** the name and the two total rates; a row for each torrent and each magnet; *Add a torrent*
- [x] **Stale:** the same rows dimmed and without rates, the address in the place of the totals, "Not connected — trying
  again", and nothing to press that would send something. What the computer said when it refused the connection stands under that line
- [x] **NotPermitted:** the phone does not let the app reach the local network; *Open settings*
- [x] **Lost:** half a minute without an answer; *Pair again*
- [x] **RowActions:** a sheet with the torrent's name and state: *Pause* or *Resume*, *Remove*, *Remove with data*
- [x] **RemoveDialog:** which torrent, how much of it there is, and that its files are deleted from the computer
- [x] **Refused:** the computer's sentence above the list, and a cross

`NotPermitted` and `Lost` stand over a list or, when none ever came, over nothing.

These have a golden and no artboard; the canvas only describes them: `MagnetFailed`, `MagnetNamed`, `PausedActions`,
`RemoveKeeping`, `RemoveMagnet`, `Forgetting`, `Sent`, `Unanswered`, `NotPermittedYet`, `NotReady`.

## 2. API integration

`hello`, then snapshots; `pause`, `resume`, `remove`, `removeWithData`. The messages are [control](../services/control.md) §2;
what is waited for, and for how long, is [remote](../services/remote.md) §2.

## 3. Initialisation

The kept pairing's computer is asked at once. Back in sight the last list is there, undimmed for the first second, without its rates.

## 4. Interactions

- **A row** opens its sheet, by a tap and by a long press. A tap on a torrent will open its page with
  [B-208](../backlog/B-208-one-torrent-on-the-phone.md); a magnet has none.
- ***Pause*, *Resume*** close the sheet, and the row says "Pause sent" in the place of its state until a snapshot shows it.
- ***Remove*, *Remove with data*** ask, in one dialog. For a magnet it says "Nothing of it has been downloaded yet."
- **The system's back, or a press beside it,** closes the sheet or the dialog. It closes by itself when its torrent leaves the list.
- **With the connection gone** the sheet and the dialog stay, and what would send something is disabled.
- **The sliders in the header** ask whether to forget the computer, until there is a page for it
  ([B-210](../backlog/B-210-this-client-its-limits-and-forgetting-it.md)).
- ***Add a torrent*** does nothing until [B-209](../backlog/B-209-adding-from-the-phone.md).

## 5. Quirks

- **The sheet and the dialogs are drawn in the page and are not windows.** Under one, the page is silent to a screen reader.
- **On 360 dp** the words of a state are cut with an ellipsis when two rates stand beside them. The glyph says the state too.
- **A magnet is named by the two ends of its hash** until its link or its metadata gives a name. The whole hash is on its sheet, and so
  is the whole sentence of a fetch that failed.
- **A few states differ from their artboards by more than viddik's 5 %**, `Refused` most, 6.31 %. What differs is the edges of letters
  and a pixel of a baseline, on pages that are all text: at most 0.11 % of the pixels are anywhere else.

## 6. Sample data

What the artboards and the fixtures show, so that the two can be compared. "Today" is 2026-12-23.

| Thing | Value |
|---|---|
| Computer | `study-pc`, `192.168.0.20:6890` |
| Rows | in `ListSheet.kt`, as [B-206](../backlog/B-206-references-for-the-list-and-what-hangs-off-it.md) has them |
| Refusal | `this set already has debian-13.1.0-amd64-DVD-1.iso` |
