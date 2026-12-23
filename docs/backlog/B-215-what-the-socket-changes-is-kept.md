---
id: B-215
title: "What a socket's client changes is kept, and what it deletes is gone"
status: done
priority: P1
size: S
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-196]
found_by: research
---

# B-215 — What a socket's client changes is kept, and what it deletes is gone

`Backend` changes the engine and tells nobody. In `serve` that is hidden, because `serve` remembers
nothing. Hosted in the window it is a defect a person sees: a torrent added or paused from a phone is
back to what it was after the next restart, because the window's list is written by the window's own
clicks. Agents had the same one, and [B-133](B-133-sequential-over-mcp-and-the-wire.md) gave them the `McpKeeper`.

- **The backend tells the same keeper**, on an add, a removal, a pause, a resume, the order and a move,
  after the engine was asked. Not a second interface: the two callers change the same list.
- **Remove with data removes the folders too**, by the rule of [B-191](B-191-remove-with-data-leaves-the-torrents-empty-folder.md) the window and the agents follow.
  The socket deletes the files and leaves the folders.
- In this stage and not the next although it is about the list: a paired phone may send every one of
  these requests from the day the window hosts the listener.
- Rejected: the window watching the set for changes. It would write what the engine did by itself as if
  a person had asked for it.

- AC: over the socket, with a keeper: a torrent added, paused or moved is so after the set is built again
  from the list; a removed one is not there.
- AC: remove with data leaves no folder of the torrent's own, and leaves one that has somebody else's
  file in it.
- AC: a file that cannot be deleted is a `Refused` naming it, and the torrent is still off the list.
- AC: with no keeper, which is `serve` as it is today, nothing changes.
- AC, for the study: `b-215.json` is in the ledger before this merges, with every field of the frozen table; the mutants' fields are filled.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpKeeper.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredTorrents.kt`

## What was found — 2026-12-23

- **A torrent is written down before its files are looked at.** Checking what is on the disk can take minutes, and
  the torrent is in every snapshot meanwhile; a pause that arrived then would have been kept for a torrent the list
  did not have yet, which is to say lost.
- **A move that failed is not written down.** The torrent stays where it was, in the engine and in the list.
- The tiers have no request in `:wire`, so the keeper hears of everything else and not of those.
- **The mutants of the changed lines: 21, of which 5 killed, 14 timed out and 2 survived at the first run.** The two were
  the word `move` in the refusal of a move that failed half-way, which no test reached, and the order a new torrent is
  written down with. Both have a test now, and the second run has no survivor: 17 killed, 4 timed out. Ten of the
  fourteen turned from timed out to killed because the tests wait ten seconds now and not thirty, which is how long the
  tool waits for a test to end (`docs/research/study-remote-pipeline/raw/b-215/`).
