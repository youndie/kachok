---
id: B-232
title: "What the phone knows and says: requests, rows and rules, with nothing drawn"
status: done
priority: P1
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-215]
found_by: analysis
---

# B-232 — What the phone knows and says: requests, rows and rules, with nothing drawn

The app's connection says `hello` and reads snapshots. It has no way to send a request, and a refusal that comes later is
dropped. All of that was inside [B-207](B-207-the-list-on-the-phone.md), which waits for a design that none of it needs.

Decided in [research D21](../research/research-architecture.md):

- AC: a request sent over a connection reaches the computer, and a refusal after `hello` reaches the page with its sentence.
- AC: a request that was sent is waited for until a snapshot shows its effect, a refusal comes or five seconds pass; then, and when
  the connection ends, the page says that the computer did not answer. Nothing is sent again by itself.
- AC: a row's state is one function, with the window's precedence: error, paused, queued, checking, seeding, downloading. A
  table that both sides' tests read holds them together.
- AC: the percentage is the window's: rounded down, and of pieces while checking.
- AC: rows are by name, as in the window. Totals are the sum over the torrents.
- AC: five seconds without a snapshot is "not current": no rates, no totals, no commands. A phone that comes back into sight has its
  list at once, waits with its commands, and says "not connected" after a second without a snapshot.
- AC: the check of a link is in the contract's module, and gives the hash or a sentence. One table goes through it and through
  the engine's parser. So does the largest `.torrent`, three mebibytes.
- AC: no surviving mutant in these functions.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/net/BackendClient.kt`,
  `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt`,
  `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/session/SessionRow.kt`,
  `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/metainfo/MagnetParser.kt`

## What was done

`remote/list/` has the rules: `TorrentList` makes rows and totals of a snapshot, `Asked` holds the requests that wait. `RemoteModel`
puts both into the page's state, and the page draws none of it yet.

**A torrent of three mebibytes did not fit.** In base64 it is four mebibytes to the byte, and that was the limit for the whole
message, request around it included. The listener's limit is now made of `AddTorrent.MAX_BYTES` and a kibibyte more.

**A refusal had two spellings of its request.** "No torrent here" said `Pause`, the class, where every other one said `pause`,
the contract. A client can only tell by that name which request it is about, so the name is the contract's module's now, and there is one.

**Two requests of one torrent do not wait at once.** The second would be judged by the snapshot that answers the first.

**"Did not answer" can be wrong**, and then it goes: the phone was put away, or the computer was slow, and a later snapshot shows
that it was done.
