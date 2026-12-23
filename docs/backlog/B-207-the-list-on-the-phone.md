---
id: B-207
title: "The list on the phone: rows, totals, the stale state, row actions"
status: open
priority: P1
size: L
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-206, B-232]
---

# B-207 — The list on the phone: rows, totals, the stale state, row actions

The states and the rules are [B-232](B-232-what-the-phone-knows-and-says.md)'s; this item draws them.

- AC: the list follows a real download from `:swarm`, within two seconds of the window's.
- AC: pause, resume, remove and remove with data reach the window; remove with data leaves no empty folder.
- AC: both removals ask first, in one dialog: with data "its files are deleted", without "its files stay on the computer".
- AC: the sheet and the dialog close when their torrent leaves the list. With the connection gone they stay and cannot be confirmed.
- AC: the backend stopped, the list is marked as not current within five seconds, its rates are gone, commands are disabled,
  and it recovers by itself. The permission and "lost, pair again" are pages of their own, over a list and over none.
- AC: a refused command shows the backend's sentence until it is dismissed; a newer one takes its place.
- AC: a magnet's row has one action, Remove, and opens nothing.
- AC: parity for every `Torrents_*`; the page that stood in for the list is gone, its fixtures too.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/ClientScreen.kt`,
  `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`
