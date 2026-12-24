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
- AC: a magnet's row has one action, Remove, and no page. A tap opens its sheet, as a long press does, with its hash and the whole sentence
  of a fetch that failed.
- AC: a request on its way changes the row's state in words and nothing else in it.
- AC: the phone's JetBrains Mono has no contextual alternates, as the canvas has: they redraw `://`, `::` and `:?`. The pairing pictures were
  drawn with them, so their parity is measured again. Cyrillic is in Onest.
- AC: parity for every `Torrents_*`, and goldens for what the canvas only describes ([B-206](B-206-references-for-the-list-and-what-hangs-off-it.md)); the page that stood in for the list is gone, its fixtures too.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/ClientScreen.kt`,
  `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`
