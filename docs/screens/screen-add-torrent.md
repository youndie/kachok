---
id: screen-add-torrent
title: "Add a torrent, on the phone"
type: client_screen
platform: [android]
status: active
entry:
  android: "*Add a torrent* in screen-torrents, a magnet link or a .torrent opened elsewhere on the phone"
parent_feature: feature-remote-control
calls_api: []
source: remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/adding/AddScreen.kt
design:
  canvas: "docs/design/kachok-remote-control/canvas.json, page AddTorrent"
  references: remote/src/desktopTest/snapshots/design
  states:
    empty: AddTorrent_Empty
    magnet: AddTorrent_Magnet
    file: AddTorrent_File
    invalid: AddTorrent_Invalid
    refused: AddTorrent_Refused
---

# Screen: Add a torrent, on the phone

A magnet link or a `.torrent`, for the computer to download into its own directory.

## 0a. Code anchors

| What | File |
|---|---|
| The page | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/adding/AddScreen.kt` |
| The link or the file, never both, and what *Add* sends | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/adding/Adding.kt` |
| A file, and what is wrong with it | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/adding/TorrentFile.kt` |
| How Android reads one | `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/adding/ReadTorrentFile.kt` |
| The field, where a browser edits it | `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/adding/BrowserLine.kt` |
| Whether a link can be sent | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/MagnetCheck.kt` |
| When the page opens and closes | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` |
| Which links and files Android offers it for | `remote-android/src/main/AndroidManifest.xml` |
| The states below as fixtures | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/AddSheet.kt` |

## 0. Entry point and visibility

- **Entry point:** *Add a torrent* in [screen-torrents](screen-torrents.md). A `magnet:` link in a browser and a `.torrent` in a file manager lead
  here too, over whatever the app was showing.
- **A phone that is not paired** pairs first, and the link or the file is on the page after that.

## 1. Screen states

A fixture and its golden are `AddTorrent_<State>`, 390×844.

- [x] **Empty:** a field for a magnet link, "Choose a .torrent file", *Add* disabled
- [x] **Magnet:** a link in the field, its info hash below it, *Add* enabled
- [x] **File:** the file's name and size and a cross, *Add* enabled
- [x] **Invalid:** what is not a magnet link, what is wrong with it, *Add* disabled
- [x] **Refused:** the computer's sentence as it came, the input kept, *Add* enabled

These have a golden and no artboard; the canvas only describes them: `Sending`, `Unanswered`, `TooLarge`, `Unreadable`, `Stale`, `Lost`. It does
not have `NoHash`. The bands are those of [screen-torrents](screen-torrents.md) §1.

## 2. API integration

`addMagnet`, `addTorrent`; `added` or `refused` comes back. The messages are [control](../services/control.md) §2.

## 3. Initialisation

Empty. In a new run of an app that Android had closed while the page was open, it is open again with the link that was in the field.

## 4. Interactions

- **A link takes the place of the file**, and a file that of the link. A press on the cross takes the file back.
- **What is wrong with a link** is said when something is pasted or the field is left, and not over a link that is being typed.
- ***Add*** reads "Sending", and nothing can be changed, until the computer says `added`; then the page leads to the list. After five
  seconds, or a refusal, everything is still there and can be sent again.
- **The arrow, and the system's back,** lead to the list. What was sent goes on, and a refusal of it is said over the list.

## 5. Quirks

- **An `added` that comes late** closes the page too, unless something in it was changed after it was sent.
- **The file picker shows every file**, because not every app that keeps files knows what a `.torrent` is. What is none is refused by the computer.
- **What is opened elsewhere takes the place of what was on the page**, and is not sent: any page in a browser can open a link.
- **The file itself is not kept** when Android closes the app: only a link is.

## 6. Sample data

What the artboards and the fixtures show, so that the two can be compared. All of it is in `AddSheet.kt`, as
[B-206](../backlog/B-206-references-for-the-list-and-what-hangs-off-it.md) has it.
