---
id: B-206
title: "References for `Torrents_*`, `TorrentDetails_*`, `AddTorrent_*`, `RemoteClient_*`"
status: question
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

- AC: twenty-two PNGs, named after their states, at that size, where the parity check reads them, and a
  `design:` block in each document.

## The question

**A designer draws these, from a brief** the owner asked for on 2026-12-24. Nothing of them is in the repository yet. Needed: the
`.dc.html` files with their `canvas.json`, as for pairing. [B-207](B-207-the-list-on-the-phone.md) to [B-210](B-210-this-client-its-limits-and-forgetting-it.md)
wait for them. [B-232](B-232-what-the-phone-knows-and-says.md), [B-216](B-216-the-backend-fetches-a-magnet.md) and
[B-234](B-234-every-fetch-is-in-one-list.md) do not.
