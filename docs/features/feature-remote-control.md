---
id: feature-remote-control
title: The list, in a pocket
type: feature
status: active
owner: unassigned
involved_services:
  - control
  - remote
client_entries:
  - screen-torrents
  - screen-torrent-details
api: []
tags: [phone-remote]
---

# The list, in a pocket

`api: []` because this product has a socket and not a REST surface: the messages are
[control](../services/control.md) §2. What was decided before it was drawn is research
[D21](../research/research-architecture.md#d21-what-the-phones-list-is-decided-before-it-is-drawn).

## 1. Overview

A paired phone shows the computer's list, one snapshot a second, and pauses, resumes and removes. It downloads nothing
itself (research D17).

Adding is [B-209](../backlog/B-209-adding-from-the-phone.md), and the limits are
[B-210](../backlog/B-210-this-client-its-limits-and-forgetting-it.md).

## 2. Business rules

How the app keeps them is [remote](../services/remote.md) §2.

* The phone draws only what a snapshot says. A row's state is the window's, with the window's precedence.
* A press changes the words of its row, "Pause sent", and nothing else in it, until the computer shows that it was done.
* A request the computer refuses is shown with its sentence, unedited, until somebody dismisses it.
* Both removals ask first. Without data the files stay on the computer.
* When the connection is lost the last list stays, without its rates and marked as not current. Nothing can be sent until there is
  a newer one.
* A magnet that is still being fetched has a row, and can only be removed.
* A torrent's page says when its torrent was removed, and does not come back to life if the same one is added again.

## 3. Code anchors

| Module | Code |
|---|---|
| wire | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` — the snapshot, and every request the phone sends |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt` — where a snapshot is made |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` — what the phone shows and what follows from a press |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/` — the rows, the requests that wait, and how both are drawn |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/details/` — one torrent's page |

## 4. Scenarios (BDD / test cases)

The class of a test is named once with its module; the package follows from the anchors above. *By hand* is an emulator with
Android 16 and `kachok serve --remote`, 2026-12-24 ([B-207](../backlog/B-207-the-list-on-the-phone.md), [B-208](../backlog/B-208-one-torrent-on-the-phone.md)).

### Scenario: The list follows a real download
* **Given:** a torrent downloading from `:swarm`.
* **When:** the phone is connected.
* **Then:** its row's percentage and rates change within two seconds of what a client on the computer is told.
* **Automated:** the row, by `remote TorrentListTest#aRowSaysWhatTheWindowsRowSays`. That it keeps up is by hand.

### Scenario: Pause from the phone is seen in the window
* **Given:** a downloading torrent.
* **When:** the person pauses it on the phone.
* **Then:** the row says "Pause sent", and is paused in every client with the next snapshot.
* **Automated:** `remote RemoteAppTest#aRequestOnItsWayIsSaidInThePlaceOfTheState` and
  `remote RemoteModelTest#aRequestIsWaitedForUntilASnapshotShowsIt`

### Scenario: Remove with data deletes after a confirmation
* **Given:** a torrent with files.
* **When:** the person chooses *Remove with data* and confirms.
* **Then:** the row leaves every list, the files are gone, and so is the torrent's own folder. Cancelled, nothing changes.
* **Automated:** in halves, `remote RemoteModelTest#whatIsOverTheListClosesWithBackAndWithWhatItAskedFor` and
  `control BackendTest#removeWithDataTakesTheTorrentsOwnFolderAndNotTheOneItWasSavedInto`

### Scenario: A refusal is said in the computer's words
* **Given:** a torrent that somebody else has just removed.
* **When:** the person pauses it on the phone.
* **Then:** the computer's sentence stands above the list until it is dismissed, or a newer one takes its place.
* **Automated:** `remote RemoteModelTest#aRefusalEndsTheWaitWithTheComputersSentence`

### Scenario: The torrent leaves while something is asked about it
* **Given:** its sheet or its question is open.
* **When:** it leaves the list.
* **Then:** the sheet or the question closes.
* **Automated:** `remote RemoteModelTest#itClosesWhenItsTorrentLeavesTheListAndNotWhenAnotherDoes`

### Scenario: The torrent is removed while its page is open
* **Given:** its page on the phone.
* **When:** another client removes it, and adds it again.
* **Then:** the page says that it was removed, and goes on saying so until the person returns to the list, where the torrent is.
* **Automated:** `remote RemoteModelTest#aPageWhoseTorrentIsRemovedSaysSoUntilItIsLeft`

### Scenario: A torrent's files, peers and trackers
* **Given:** a torrent with a file that is not wanted and a tracker that failed.
* **When:** the person opens its page and goes through the tabs.
* **Then:** the file says "Not wanted" in the place of its share, the tracker has its message, and the peers do not change places while
  their rates are equal.
* **Automated:** `remote RemoteAppTest#theTabsAreTheSnapshots` and `#theFastestPeerIsFirstAndEqualOnesAreByAddress`

### Scenario: The network goes away
* **Given:** the phone showing the list.
* **When:** the computer stops answering.
* **Then:** within five seconds the list is marked as not current, has no rates, and nothing can be pressed that would send something. A question
  that is open stays and cannot be confirmed. With the computer back, all of it recovers by itself.
* **Automated:** `remote RemoteModelTest#fiveSecondsWithoutASnapshotTheListIsNotOfNow` and
  `#withTheConnectionGoneItStaysAndCannotBeConfirmed`

## 5. Out of scope

* Choosing where a torrent is saved, and moving one: the directory is in the computer's file system.
* File priorities and piece order.
* A notification when a download completes.
* A tablet layout, a browser page, the app in a store.
