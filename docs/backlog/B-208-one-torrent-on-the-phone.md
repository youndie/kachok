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

**Provisional.** The analysis of `feature-remote-control` has not been done. It is done just before this
stage starts, after [B-205](B-205-the-walk-through-pairing.md), and it may change, split or drop this item; the acceptance below is the brief's.


- AC: files, peers and trackers are the snapshot's.
- AC: a torrent removed elsewhere closes the page with a sentence.
- AC: a refused pause shows the backend's sentence; with the backend down the page is marked as not
  current and its commands are disabled.
- AC: parity for every `TorrentDetails_*`.
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`
