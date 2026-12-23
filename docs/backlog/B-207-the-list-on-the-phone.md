---
id: B-207
title: "The list on the phone: rows, totals, the stale state, row actions"
status: open
priority: P1
size: L
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-205, B-206, B-215]
---

# B-207 — The list on the phone: rows, totals, the stale state, row actions

**Provisional.** The analysis of `feature-remote-control` has not been done. It is done just before this
stage starts, after [B-205](B-205-the-walk-through-pairing.md), and it may change, split or drop this item; the acceptance below is the brief's.


What is known already: a snapshot's number starts again when the backend does, so it orders one
connection and nothing longer; and "stale within five seconds" needs the phone to count from the last
snapshot, since a connection that died tells nobody.

- AC: the list follows a real download from `:swarm`, within two seconds of the window's.
- AC: pause, resume, remove and remove with data reach the window; remove with data asks first and
  leaves no empty folder.
- AC: the backend stopped, the list is marked as not current within five seconds, commands are disabled,
  and it recovers by itself.
- AC: a refused command shows the backend's sentence until it is dismissed.
- AC: the function from a torrent to its row's state has no surviving mutant.
- AC: parity for every `Torrents_*`; the page that stood in for the list is gone.
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`
