---
id: B-208
title: "One torrent's details on the phone"
status: open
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
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`
