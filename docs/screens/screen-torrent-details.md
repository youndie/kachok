---
id: screen-torrent-details
title: "One torrent, on the phone"
type: client_screen
platform: [android]
status: active
entry:
  android: "a tap on a torrent's row in screen-torrents"
parent_feature: feature-remote-control
calls_api: []
source: remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/details/DetailsScreen.kt
design:
  canvas: "docs/design/kachok-remote-control/canvas.json, page TorrentDetails"
  references: remote/src/desktopTest/snapshots/design
  states:
    files: TorrentDetails_Files
    peers: TorrentDetails_Peers
    trackers: TorrentDetails_Trackers
    error: TorrentDetails_Error
    gone: TorrentDetails_Gone
---

# Screen: One torrent, on the phone

What a torrent is made of and who it is exchanged with. Nothing is chosen here but the tab, and nothing is sent but a pause.

## 0a. Code anchors

| What | File |
|---|---|
| The page: the way back, the header, the tabs, *Gone* | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/details/DetailsScreen.kt` |
| What is under each tab, and the order of the peers | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/details/Tabs.kt` |
| When it opens, and when it is *Gone* | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` |
| The states below as fixtures | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/DetailsSheet.kt` |
| Each press, and what is said when | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/RemoteAppTest.kt` |

## 0. Entry point and visibility

- **Entry point:** a tap on a torrent in [screen-torrents](screen-torrents.md).
- **Shown when:** the torrent was in the list when it was tapped. A magnet that is being fetched has no page.

## 1. Screen states

A fixture and its golden are `TorrentDetails_<State>`, 390×844.

- [x] **Files:** the name, state, share, sizes and rates; each file's path, length and share, or "Not wanted"
- [x] **Peers:** the same header; how many, then each one's address, client and rate, the fastest first
- [x] **Trackers:** the same header; each one's address, state and message
- [x] **Error:** the header in the colour of an error, with the torrent's whole sentence
- [x] **Gone:** "This torrent was removed", and a way back to the list

These have a golden and no artboard; the canvas only describes them: `Stale`, `Lost`, `Refused`, `NoPeers`, `Paused`, `Sent`. It
does not have `Checking` or `NoTrackers`. The bands are those of [screen-torrents](screen-torrents.md) §1.

## 2. API integration

Snapshots; `pause`, `resume`. The messages are [control](../services/control.md) §2.

## 3. Initialisation

It opens on *Files*, from the snapshot that is there. A new opening does not remember the tab.

## 4. Interactions

- ***Pause*, *Resume*** say "Pause sent" and cannot be pressed until a snapshot shows it.
- **A tab** is chosen by a press on it, with the connection gone too.
- **The arrow, and the system's back,** lead to the list.
- **Its torrent leaves the list:** the page becomes *Gone*, whoever removed it, and stays so if the torrent is added again.

## 5. Quirks

- **A torrent's share can be above its only file's**, by a per cent or two while it downloads: the header counts what has arrived, and a
  file what has been verified. The window has both numbers too.
- **The header scrolls by itself** when a long name or sentence would take more than six tenths of the page.
- **A torrent that is being checked** has pieces in the place of its sizes, as its row has. It can be paused
  while that is the check at start-up, and not during a re-check, which holds the transfers itself.
- **`Peers` differs from its artboard by 5.24 %**, over viddik's 5: the canvas draws the peers of no rate in no order, and here they are by
  address. Drawn in the canvas's order it is 4.51 %.

## 6. Sample data

What the artboards and the fixtures show, so that the two can be compared. All of it is in `DetailsSheet.kt`, as
[B-206](../backlog/B-206-references-for-the-list-and-what-hangs-off-it.md) has it.
