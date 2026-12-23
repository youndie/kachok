---
id: B-209
title: "Adding a magnet and a `.torrent` from the phone"
status: open
priority: P1
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-207, B-216]
---

# B-209 — Adding a magnet and a `.torrent` from the phone

**Provisional.** The analysis of `feature-remote-control` has not been done. It is done just before this
stage starts, after [B-205](B-205-the-walk-through-pairing.md), and it may change, split or drop this item; the acceptance below is the brief's.


The brief counted `addMagnet` among the requests that exist. It is in the contract and the backend
refuses it always; [B-216](B-216-the-backend-fetches-a-magnet.md) changes that. Whether a link or a file opened on the phone leads here is the
owner's question (research, Open question 8) and is in no line below.

- AC: a magnet and a `.torrent` both reach the backend's default directory and both lists.
- AC: text that is not a magnet is not sent, and the phone says what is wrong with it.
- AC: a duplicate shows the backend's sentence and keeps the input; so does a backend that does not
  answer.
- AC: the check of a link has no surviving mutant.
- AC: parity for every `AddTorrent_*`.
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`
