---
id: feature-remote-control
title: The list and the toolbar, in a pocket
type: feature
status: draft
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

# The list and the toolbar, in a pocket

> **Target, and provisional.** Nothing here is built, and this feature's analysis has not been done:
> docs-bootstrap does it for one feature at a time, just before its work starts, and it is allowed to
> change what is below. The items are the `remote-2-control` stage of
> [the backlog](../../backlog.md).

## 1. Overview

A paired phone shows what the client shows — the list, a torrent's details — at the cadence the
socket already has, one snapshot a second, and sends the requests the desktop toolbar sends. The
phone downloads nothing itself (research D17).

## 2. Business rules

* The phone draws only what a snapshot says; it computes no state of its own. A row's state is a pure
  function of `wire.TorrentState`, and it is the same function for the list and the details.
* Totals — the two rates in the header — are the sum over the snapshot's torrents, computed in one
  place.
* A snapshot older than the newest one seen **on the same connection** (`Snapshot.sequence`) is
  dropped. The brief said "than the newest one seen"; the count starts again when the backend does
  (research §1.7), and the phone would have dropped everything after a restart.
* When the connection is lost the last snapshot stays on screen, marked as not current, and no
  command can be sent until a newer snapshot arrives.
* A request the backend refuses is shown with the backend's sentence, unedited.
* Remove with data always asks first; remove without data does not delete files.
* A magnet link is checked on the phone before it is sent; a `.torrent` is sent as its bytes.
* A torrent that leaves the snapshot while its details are open closes the details with a sentence,
  not an empty page.
* A limit of zero is no limit, as in `Request.SetLimits`.

## 3. Code anchors

| Module | Code |
|---|---|
| wire | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` — the snapshot and every request the phone sends |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt` — where a snapshot is made |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpKeeper.kt` — what a change from a remote has to be told to |
| cli | `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/Backend.kt` — the requests as they are carried out today, `addMagnet`'s refusal included |

## 4. Scenarios (BDD / test cases)

All of them are *target*.

### Scenario: The list follows a real download
* **Given:** a torrent downloading from `:swarm`.
* **When:** the phone is connected.
* **Then:** its row's percentage and rates change within two seconds of the window's, and the row
  becomes seeding when the window's does.

### Scenario: Pause from the phone is seen in the window
* **Given:** a downloading torrent.
* **When:** the person pauses it on the phone.
* **Then:** the window's row is paused on the next snapshot.

### Scenario: A magnet is added from the phone
* **Given:** a valid magnet link pasted on the phone.
* **When:** it is sent.
* **Then:** the torrent appears in both lists, saved to the backend's default directory.

### Scenario: A duplicate is refused in the backend's words
* **Given:** a torrent already in the list.
* **When:** the same `.torrent` is added from the phone.
* **Then:** the phone shows the backend's `Refused` sentence and the list is unchanged.

### Scenario: Remove with data deletes after a confirmation
* **Given:** a completed torrent.
* **When:** the person chooses remove with data and confirms.
* **Then:** the row leaves both lists and the files are gone; when they cancel, nothing changes.

### Scenario: The network goes away
* **Given:** the phone showing the list.
* **When:** the backend is stopped.
* **Then:** within five seconds the phone marks the list as not current, disables the commands, and
  recovers by itself when the backend is back.

### Scenario: A limit set on the phone is the client's limit
* **Given:** no limits.
* **When:** the person sets the download limit to 1 MiB/s on the phone.
* **Then:** the window's settings show it and the total rate stays under it.

### Scenario: Something that is not a magnet is not sent
* **Given:** text that is not a magnet link.
* **When:** the person tries to add it.
* **Then:** the phone says what is wrong and sends nothing.

## 5. Out of scope

* Choosing where a torrent is saved, and moving one: the directory is in the backend's filesystem.
* File priorities and piece order.
* A notification when a download completes.
* A tablet layout, a browser page, the app in a store.
