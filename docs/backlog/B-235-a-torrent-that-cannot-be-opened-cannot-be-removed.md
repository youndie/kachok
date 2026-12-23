---
id: B-235
title: "A remembered torrent that cannot be opened cannot be removed"
status: open
priority: P2
size: S
stage: m9-swarm
epic: feature-ui
found_by: development
---

# B-235 — A remembered torrent that cannot be opened cannot be removed

A torrent of the list whose `.torrent` is damaged or whose folder is refused is a row in the *Error* state, with the reason in the
banner. *Remove…* is offered for it and does nothing: the button looks for a running torrent, and there is none. The row comes back
at every start, until somebody deletes its two files by hand.

- AC: *Remove…* takes the row off and its record with it, and the next start does not show it.
- AC: nothing the torrent downloaded is deleted, and the dialog does not offer it: what it wrote is not known.
- Anchors: `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/App.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredTorrents.kt`
