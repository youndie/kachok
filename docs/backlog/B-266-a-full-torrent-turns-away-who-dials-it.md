---
id: B-266
title: "A torrent at its share turns away the peers that dial it"
status: done
priority: P1
size: S
stage: m9-swarm
epic: feature-download
---

# B-266 — A torrent at its share turns away the peers that dial it

Three defects of [B-263](B-263-the-first-minute-of-a-download.md), found in its review and
measured against the engine before it.

- **Incoming peers were refused at the torrent's share.** The share divides the client's
  connections among torrents, so with twenty of them it is ten each. One check at the top of
  `serve` closed everything past it, meant for our own dials that finish late. The share says how
  many peers to go looking for. A peer that dials us is let in by the client's cap
  ([B-152](B-152-one-cap-on-connections-for-the-whole-client.md)).
- **On a full table both sides of a tie were closed.** The same check ran before the tie-break of
  [B-111](B-111-two-connections-to-the-same-peer.md). It refused the connection that wins, while
  the other side closed the one that loses.
- **A distant peer never left the probe.** The request queue held half a second of work. A peer
  gives one window per round trip, so past half a second the window stops growing.

One simulated seed for a minute, MiB, at 8 ms a block:

| Round trip | Before B-263 | Half a second | Two seconds |
|---|---:|---:|---:|
| 300 ms | 48 | 109 | 114 |
| 500 ms | 29 | 29 | 85 |
| 700 ms | 20 | 12 | 60 |
| 1 000 ms | 14 | 6 | 41 |

On seeds 1 through 24 of the replay the median after a minute was 480 MiB with half a second and
472 MiB with two, which is one piece apart.

- AC: a peer that dials us is served past the share while the client has room. Covered by
  `SessionTest#aPeerThatDialsUsIsNotRefusedAtTheTorrentsShare`.
- AC: our own dial that finishes into a full table is closed and gives its slot back. Covered by
  `SessionTest#aDialThatFinishesIntoAFullTableIsClosed`.
- AC: the tie goes the same way on a full table. Covered by
  `SessionTest#aTieIsDecidedTheSameWayWhenTheTableIsFull`.
- AC: a seed a second away gets a growing queue. Covered by
  `SwarmRampTest#aSeedASecondAwayStillGetsAGrowingQueue`.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`,
  `engine/src/jvmTest/kotlin/io/github/youndie/kachok/engine/runtime/SwarmRampTest.kt`.
