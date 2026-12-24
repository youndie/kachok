---
id: B-206
title: "References for `Torrents_*`, `TorrentDetails_*`, `AddTorrent_*`, `RemoteClient_*`"
status: done
priority: P1
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-205]
---

# B-206 — References for `Torrents_*`, `TorrentDetails_*`, `AddTorrent_*`, `RemoteClient_*`

The analysis of the feature is done (2026-12-23, [research D21](../research/research-architecture.md)); this list is what it left.
One picture per state, at 390×844, named `<Screen>_<State>`.

| Screen | States |
|---|---|
| `Torrents` | `Connecting`, `Empty`, `Content`, `Stale`, `NotPermitted`, `Lost`, `RowActions`, `RemoveDialog`, `Refused` |
| `TorrentDetails` | `Files`, `Peers`, `Trackers`, `Error`, `Gone` |
| `AddTorrent` | `Empty`, `Magnet`, `File`, `Invalid`, `Refused` |
| `RemoteClient` | `Content`, `Editing`, `ForgetDialog` |

What the analysis changed in the design's brief:

- **`Torrents_NotPermitted` and `Torrents_Lost` are new.** They stand in the place of `Stale`'s banner. The first is "This phone may
  not reach the local network" and *Open settings*; the second is "study-pc has not answered for a while. Its address may have
  changed." and *Pair again*. Both can also be over a list that never came.
- **`Torrents_Content` has an eighth row, queued:** `ubuntu-26.10-desktop-amd64.iso`, 6.1 GiB, 0 %, waiting for its turn. The window
  has that state since [B-151](B-151-one-limit-for-the-whole-client.md), with an hourglass.
- **`Torrents_Content` has a magnet that failed** beside the one being fetched: its hash, and "no peer answered with the metadata".
- **`Torrents_Stale` shows no rates and no totals.** They are of now.
- **`Torrents_RemoveDialog` is for the removal with data.** Remove without data asks in the same dialog, with other words.
- **`TorrentDetails_Files` is of the seeding torrent, with three files,** one of them not wanted: "Not wanted" where its share would be.
- **`RemoteClient_Editing` takes KiB/s,** as the window's settings do: 5120.
- **The refusal** in both `Refused` is the set's own: "this set already has debian-13.1.0-amd64-DVD-1.iso".

What the brief of 2026-12-24 changed in the sample data, since the code cannot show it otherwise:

- **The rows are by name**, as the phone sorts them, and a magnet without a name is `e4f2…6f08`, the two ends of four.
- **Sizes and rates have three significant figures**, as in the window: 4.30 MiB/s, 819 KiB/s. The total up is 1.89 MiB/s, the sum of the rows.
- **The seeding torrent is at 66 %.** One of its three files is not wanted, and the percentage is of the whole torrent.
- **A failed magnet's sentence is a long one**: "no peer answered with the metadata within 1m: …", with what was tried.
- **A tracker that works has no "31 peers"**: the contract has its status and its message, and a count is neither.
- **What is wrong with a link** is the contract's sentence: "This is not a magnet link. One begins with magnet:?"
- **A queued row is coloured as a paused one**, as in the window; `design-tokens.md` §5 has no line for it.

- AC: twenty-two PNGs, named after their states, at that size, where the parity check reads them. A document's `design:` block lands
  with the document, as [B-201](B-201-references-for-the-pairing-screens.md)'s did: `main` refuses a draft.

## What was done — 2026-12-24

The canvas "kachok: the list on a phone" is in [docs/design/kachok-remote-control](../design/kachok-remote-control/canvas.json): twenty-two
artboards, a page for each screen, and the notes beside them. A designer drew it from the owner's brief. The pictures are in
`remote/src/desktopTest/snapshots/design/`, rendered by the `canvas-references.mjs` of kotlin-fullstack 0.11.3 with no warning;
`manifest-remote-control.json` there says from what.

- **Every state and every row of the sample data is there**, and nothing is cut that the notes do not say is cut.
- **Every colour but one is one the tokens or the pairing canvas have.** `#2A1A18`, the ground of a band in the error colours, is
  the window's.
- **Families**: Archivo, JetBrains Mono, Source Serif 4, and Onest for Cyrillic, which the app does not carry yet.

## What the design settled

- **A magnet's row opens the sheet by a tap too**, since a failed magnet's whole sentence is read there and nowhere else. "Opens nothing"
  in [B-207](B-207-the-list-on-the-phone.md) was meant as "has no page", and says so now.
- **A request that is on its way** changes the state in words alone: "Pause sent", "Resume sent", "Removal sent". A button that sent something reads
  "Sending" and is disabled.
- **The address takes the place of the totals** while the list is not of now.
- **"Not connected" is neutral, "may not reach" and "has not answered" are in the error colours**: only there a person has something to do.
- **A limit is typed in a sheet** that stands on the keyboard.

## What has no picture

The canvas describes these in its notes. The parity check cannot hold them, so each item holds its own with goldens and tests:

- [B-207](B-207-the-list-on-the-phone.md): a magnet's sheet, the dialog for removing without data, *Resume*, a request on its way, *NotPermitted* and
  *Lost* when no list ever came, "The computer did not answer."
- [B-208](B-208-one-torrent-on-the-phone.md): the bands over a torrent's page, no peers, *Resume* and a request on its way.
- [B-209](B-209-adding-from-the-phone.md): sending, a file that is too large, the bands over the page.
- [B-210](B-210-this-client-its-limits-and-forgetting-it.md): the sheet of the number of downloads, sending, a refused value, the bands over the page.
