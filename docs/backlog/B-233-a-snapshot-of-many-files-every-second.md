---
id: B-233
title: "A snapshot carries every file of every torrent, every second, to a phone"
status: open
priority: P3
size: S
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-207]
found_by: analysis
---

# B-233 — A snapshot carries every file of every torrent, every second, to a phone

The snapshot is the whole state, which was decided for loopback: "a few kilobytes of JSON once a second". It has a line for
each file, of about a hundred bytes, so a torrent of ten thousand files would be about a megabyte a second over Wi-Fi, parsed by
the phone each time. That is arithmetic and was not measured.

- AC: measured with one torrent of ten thousand files and with two hundred of fifty: bytes a second, the phone's time to parse
  one, and whether the list still scrolls.
- AC: then a decision: leave it, or send a remote the files, peers and trackers only of the torrent it has open.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`
