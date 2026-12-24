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
  - screen-add-torrent
  - screen-remote-client
api: []
tags: [phone-remote]
---

# The list, in a pocket

`api: []` because this product has a socket and not a REST surface: the messages are
[control](../services/control.md) §2. What was decided before it was drawn is research
[D21](../research/research-architecture.md#d21-what-the-phones-list-is-decided-before-it-is-drawn).

## 1. Overview

A paired phone shows the computer's list, one snapshot a second, and adds, pauses, resumes and removes, and sets
the computer's limits. It downloads nothing itself (research D17).

## 2. Business rules

How the app keeps them is [remote](../services/remote.md) §2.

* The phone draws only what a snapshot says. A row's state is the window's, with the window's precedence.
* A press changes the words of its row, "Pause sent", and nothing else in it, until the computer shows that it was done.
* A request the computer refuses is shown with its sentence, unedited, until somebody dismisses it.
* Both removals ask first. Without data the files stay on the computer.
* When the connection is lost the last list stays, without its rates and marked as not current. Nothing can be sent until there is
  a newer one.
* A magnet that is still being fetched has a row, and can only be removed.
* A torrent is added from a link or a file. It is saved in the computer's own directory, and the phone says so.
* A link or a file opened elsewhere on the phone is put into the page of adding. Only the person sends it.
* What was typed or chosen stays until the computer says that it was added.
* A limit is the computer's, over all its torrents. Zero is no limit, and is said in words.
* The phone can forget the computer at any time, connected or not. The computer lists the phone until it is revoked there.
* A torrent's page says when its torrent was removed, and does not come back to life if the same one is added again.

## 3. Code anchors

| Module | Code |
|---|---|
| wire | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` — the snapshot, and every request the phone sends |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt` — where a snapshot is made |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` — what the phone shows and what follows from a press |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/` — the rows, the requests that wait, and how both are drawn |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/details/` — one torrent's page |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/adding/` — a link or a file on its way to the computer |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/client/` — the computer's limits, and forgetting it |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredLimits.kt` — the limits, kept between the computer's runs |

## 4. Scenarios (BDD / test cases)

The class of a test is named once with its module; the package follows from the anchors above. *By hand* is an emulator with
Android 16 and `kachok serve --remote`, 2026-12-24 ([B-207](../backlog/B-207-the-list-on-the-phone.md), [B-208](../backlog/B-208-one-torrent-on-the-phone.md),
[B-209](../backlog/B-209-adding-from-the-phone.md), [B-238](../backlog/B-238-a-link-or-a-file-opened-on-the-phone.md)).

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

### Scenario: A link is added from the phone
* **Given:** a magnet link in the phone's clipboard.
* **When:** the person pastes it and presses *Add*.
* **Then:** the button says "Sending", and once the computer has added it the phone shows the list, with it. The computer saves it in its own
  directory.
* **Automated:** `remote RemoteModelTest#aLinkIsSentAndThePageLeadsToTheListWhenItIsAdded`. The directory is by hand.

### Scenario: A link in a browser
* **Given:** a page with a magnet link, open on the phone.
* **When:** the person taps the link.
* **Then:** the app shows the page of adding with the link in it. Nothing is sent. A second link takes the place of the first. On a phone
  that is not paired the pairing comes before that page.
* **Automated:** `remote RemoteModelTest#aLinkOpenedElsewhereIsOnThePageAndNotSent`, `#theSecondOneTakesThePlaceOfTheFirst` and
  `#aLinkWaitsForThePairing`. That Android offers the app is by hand.

### Scenario: What cannot be added is not sent
* **Given:** a web address, a link without a hash, or a file of more than three mebibytes.
* **When:** it is pasted or chosen.
* **Then:** the page says what is wrong with it, and *Add* cannot be pressed.
* **Automated:** `remote RemoteAppTest#whatIsWrongIsSaidOverTheButton` and `remote RemoteModelTest#aFileThatIsTooLargeOrUnreadableIsNotSent`

### Scenario: The computer has it already
* **Given:** a `.torrent` that is in the list.
* **When:** the person adds it again.
* **Then:** the page says so in the computer's words, and the file is still chosen.
* **Automated:** `remote RemoteModelTest#aRefusalIsOfWhatWasSentAndGoesWithIt`

### Scenario: Android closes the app behind the file picker
* **Given:** the page of adding, with a link in it or without.
* **When:** the person goes to choose a file, and Android closes the app meanwhile.
* **Then:** the file that was chosen is on the page. Without one, the link is where it was.
* **Automated:** `remote RemoteModelTest#whatWasTypedIsThereInTheNextRunOfTheApp`. The picker is by hand.

### Scenario: A limit is set from the phone
* **Given:** no limit on the computer.
* **When:** the person opens the computer's page, presses *Download limit*, types 5120 and presses *Set*.
* **Then:** the sheet closes when the computer has done it, and the page says "5.00 MiB/s". The window's settings say 5120 KiB/s. Both say so
  after the computer was started again. The other limits are as they were.
* **Automated:** `remote RemoteModelTest#onlyTheLimitThatWasTypedIsSentAndTheSheetStaysUntilItIsSo`,
  `ui SettingsFromTest#aLimitThatSomebodyElseSetIsWhatTheRowsShow`, `cli ServeRemembersTest`. The whole way is by hand.

### Scenario: The phone forgets the computer
* **Given:** a paired phone, and a computer that does not answer.
* **When:** the person presses *Forget this client* and confirms it.
* **Then:** the pairing is deleted from the phone, and the app asks for a new one.
* **Automated:** `remote RemoteModelTest#forgettingAsksFirst`

### Scenario: The network goes away
* **Given:** the phone showing the list.
* **When:** the computer stops answering.
* **Then:** within five seconds the list is marked as not current, has no rates, and nothing can be pressed that would send something. A question
  that is open stays and cannot be confirmed. With the computer back, all of it recovers by itself.
* **Automated:** `remote RemoteModelTest#fiveSecondsWithoutASnapshotTheListIsNotOfNow` and
  `#withTheConnectionGoneItStaysAndCannotBeConfirmed`

## 5. Known gaps

What [the walk](../backlog/B-211-the-walk-through-control.md) of 2026-12-24 found and nobody has fixed yet:

* An addition that the computer's disk refuses, for want of space or of permission, is not answered. The phone says "The computer did not
  answer." ([B-241](../backlog/B-241-an-add-that-the-disk-refuses-is-not-answered.md)).
* A torrent that waits for a disk that is not there is not in the list ([B-242](../backlog/B-242-a-torrent-that-waits-for-its-disk-is-in-no-list.md)).
* One that failed because its disk went, was paused and then removed with its data comes back when the computer's kachok is started again
  ([B-243](../backlog/B-243-a-torrent-removed-without-its-disk-comes-back.md)).

## 6. Out of scope

* Choosing where a torrent is saved, and moving one: the directory is in the computer's file system.
* File priorities and piece order.
* A notification when a download completes.
* A tablet layout, a browser page, the app in a store.
