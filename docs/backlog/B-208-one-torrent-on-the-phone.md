---
id: B-208
title: "One torrent's details on the phone"
status: done
priority: P2
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-207]
---

# B-208 — One torrent's details on the phone

- AC: files, peers and trackers are the snapshot's. A file that is not wanted says so in the place of its share.
  Peers are by rate and then by address, so that they do not change places every second.
- AC: a torrent removed elsewhere closes the page with a sentence, and the page stays closed if it is added again.
- AC: a refused pause shows the backend's sentence; with the backend down the page is marked as not
  current and its commands are disabled.
- AC: parity for every `TorrentDetails_*`, and goldens for what the canvas only describes ([B-206](B-206-references-for-the-list-and-what-hangs-off-it.md)).
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/details/DetailsScreen.kt`,
  `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`

## What was done

The page is [screen-torrent-details](../screens/screen-torrent-details.md). A tap on a torrent opens it, and a long press the sheet.

**Decided while drawing it**, because neither the canvas nor D21 says it:

- A torrent that is being checked has pieces in the place of its sizes; one without trackers says "It names no trackers."
- With the connection gone the rates' line stays empty and keeps its height, so that the tabs do not move.
- Under a band the name stands 16 dp from it, not the 4 dp it has from the arrow.
- A long name or sentence scrolls inside the header, which takes at most six tenths of the page.
- A tracker's state that the app does not know is shown as it came.
- An empty file is at 100 %.
- *Back* on the list itself does nothing in the model. It used to run what *Cancel* of the last pairing would, which no page could ask
  for, but two quick presses on a torrent's page might have.

**Parity:** `Files` 2.16, `Trackers` 2.57, `Error` 1.90, `Gone` 1.13 %. `Peers` is 5.24, over viddik's 5, because this item asks for an order
the canvas does not have; with the peers in the canvas's order it is 4.51.

**Mutants:** 64 on the first run, 57 killed. Of the 7, two were one hole in the tests, a third was the *Back* above, and four are
the size of the page's title, which the goldens hold. On the second run 54 of 59, and the fifth is a list that is not there when a row of it
is pressed.

**The live run**, on an emulator with Android 16 against `kachok serve --remote` and a swarm of one seed:

- The three tabs had the torrent's file, its one peer and its tracker, and *Pause* on the page showed as paused at the first look.
- With `serve` stopped the band came within four seconds and the rates went, the tabs could still be changed, and the page
  recovered when it went on.
- Removed by a client on the computer, the torrent's page said so; added again, the page still did, and the list had the torrent.
- Not tried live: a torrent in error, a file that is not wanted, a refused pause. Tests and goldens hold them.

**Seen and filed:** a tracker that refuses the connection is "unreachable: null" ([B-239](B-239-a-tracker-that-is-unreachable-null.md)).
