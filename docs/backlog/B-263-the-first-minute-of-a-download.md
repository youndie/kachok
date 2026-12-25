---
id: B-263
title: "The first minute of a download on a swarm with many silent peers"
status: done
priority: P2
size: M
stage: m9-swarm
epic: feature-download
---

# B-263 — The first minute of a download

[B-95](B-95-the-dial-loop-only-runs-when-something-else-happens.md) keeps the dials going.
With thousands of addresses, the first timeouts can come due for a second try while a seed
further down the list still waits for its first. Once all the slots are held there used to
be no way for a better sender to get a turn.

Use the time to the first 32 verified MiB and the volume after a minute to judge the result.
Replacing everybody who sends nothing at first would have lost the fastest sender of the
first live trial. It gave us nothing for thirty seconds after we met it.

- Try new addresses first and pace the starts across torrents. Keep the existing backoff for
  failures and give a slow route a longer deadline on its second chance.
- Give senders four requests to start with, then let useful blocks earn more. A fast peer can
  finish a piece whose last requests stalled.
- Trade at most one slot per optimistic pass. Protect uploads, the only source of a missing
  piece and senders still earning their first sample.
- AC: a full table of twenty silent connections finds the next seed and keeps a peer that
  starts sending after 95 seconds. Covered by
  `SwarmRampTest#twentySilentSeatsStillProbeAndKeepTheDelayedSeed`.
- AC: an outgoing handshake that finishes during a pause cannot restart the transfer.
  Covered by `SwarmRampTest#aPauseDoesNotLetAPendingHandshakeReopenTheTransfer`.
- AC: repeat the same discovery orders on a virtual clock and compare the results with
  [measured cold starts](../research/research-architecture.md#d13-how-many-peers-this-client-meets-is-unmeasured-and-the-instruments-now-exist).
  The network runs include the cost in connection attempts and timeouts.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/session/Session.kt`,
  `engine/src/jvmTest/kotlin/io/github/youndie/kachok/engine/runtime/SwarmRampTest.kt`.
