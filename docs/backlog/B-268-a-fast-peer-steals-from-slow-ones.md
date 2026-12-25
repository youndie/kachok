---
id: B-268
title: "A fast peer is held to the pace of the slow ones around it"
status: done
priority: P1
size: M
stage: m9-swarm
epic: feature-download
found_by: user
blocked_by: []
---

# B-268 — A fast peer is held to the pace of the slow ones around it

Reported on 2026-12-25: a peer on the user's own network, holding the whole torrent, gave 2–3 Mbit/s,
the same as every stranger in the swarm, where the network between them would carry far more.

- **It is not the request queue.** Forty-eight blocks out is 768 KiB, which at a few milliseconds is
  tens of megabytes a second. Beside 40 slow peers, with room in the window, a real peer gave
  34 to 75 MiB/s.
- **It is the window of open pieces.** Memory bounds it: about 35 pieces of 4 MiB, 17 of 8. Enough
  slow peers hold a block of every open piece between them, so no new piece may begin. A fast peer
  drains what is free in a moment and then waits ten seconds for a straggler
  ([B-175](B-175-a-piece-waits-on-its-slowest-peer-outside-the-endgame.md)).
- **The decision: work stealing.** The picker keeps every peer's queue, the blocks it owes and the
  rate it gives, so it knows how far off each block is. A peer that would come away short takes
  blocks from the tail of a slower one's queue, if they are more than a second further off than it
  needs. The owner keeps its request until the copy arrives and is cancelled then.
- **Rejected: a larger window.** It moves the number of slow peers that fill it and costs memory on
  every machine.
- **Rejected: the arrival time written down when a block is asked for.** The first version. After one
  theft whatever stood behind the stolen block comes sooner than its date says, and was stolen on
  the wire: 12 % of the blocks came twice.
- **Rejected: letting a peer nobody has measured steal its probing requests**, so that one joining a
  full window gets a rate sooner. Written, measured and taken out: a fast peer that joined after ten
  seconds gave 218 MiB in 30 s with it and 216 without.

A real session on a virtual clock, 180 slow peers of 16 to 530 KiB/s and one good for 15.6 MiB/s,
MiB/s over 40 s
([raw](../research/measurements-2026-12-25/raw/fast-peer-simulated.txt)):

| Pieces | Fast, before | Fast, after | Slow together, before | After | Came twice, after |
|---|---:|---:|---:|---:|---:|
| 4 MiB | 10.0 | 13.3 | 30.0 | 30.0 | 0.7 % |
| 8 MiB | 1.7 | 13.2 | 27.8 | 30.0 | 1.4 % |
| 16 MiB | 0.8 | 13.1 | 20.5 | 29.9 | 1.9 % |

Real clients, 40 libtorrent peers at 300 KiB/s and one at 40 MiB/s, window narrowed to ten pieces of
4 MiB ([raw](../research/measurements-2026-12-25/raw/fast-peer.jsonl), `scripts/fast_peer.py`):
512 MiB took 39 s before and 28 s after, medians of three; the fast peer gave 2.9 MiB/s and then
14.3; 0.6 % of the bytes came twice before and 4 % after. With everybody behind one 100 Mbit/s line
nothing changed, in time or in waste: the fast peer's own wait grows and it stops stealing.

**What it does not show.** The user's own case was not reproduced number for number, and a neighbour
with an upload limit would look the same from here. The run beside 200 real peers with the default
window was dropped: that many libtorrent sessions starved the build machine, and both versions read
zero in the same rounds. The simulator took its place.

- AC: a fast peer among many slow ones gives at least half of what it can, and at most one block in
  twenty comes twice. **Automated:** `SwarmRampTest#aFastPeerIsNotHeldToThePaceOfSlowOnes`.
- AC: a fast peer that joins a full window gets up to speed. **Automated:**
  `SwarmRampTest#aFastPeerThatJoinsAFullWindowGetsUpToSpeed`.
- AC: a block about to arrive is left alone, a block has one thief, and an unmeasured peer has time
  to earn a rate. **Automated:** `PiecePickerTest#aBlockAboutToArriveIsNotStolen`,
  `aStolenBlockIsNotStolenAgain`, `anUnmeasuredPeerNeitherStealsNorIsRobbedAtOnce`.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/picker/PiecePicker.kt`,
  `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/choke/RateMeter.kt`,
  `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`,
  `engine/src/jvmTest/kotlin/io/github/youndie/kachok/engine/runtime/SwarmRampTest.kt`.
