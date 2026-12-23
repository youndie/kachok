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

- AC: twenty-two PNGs, named after their states, at that size, where the parity check reads them, and a
  `design:` block in each document.

## The question

**Whoever draws these is the owner's to say**, and nothing of them is in the repository. Needed: the `.dc.html` files with their
`canvas.json`, as for pairing. [B-207](B-207-the-list-on-the-phone.md) to [B-210](B-210-this-client-its-limits-and-forgetting-it.md)
wait for them. [B-232](B-232-what-the-phone-knows-and-says.md), [B-216](B-216-the-backend-fetches-a-magnet.md) and
[B-234](B-234-every-fetch-is-in-one-list.md) do not.
