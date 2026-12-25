---
id: B-262
title: "A µTP SYN is refused and not ignored: three seconds for every libtorrent that dials us"
status: open
priority: P2
size: S
stage: m9-swarm
epic: feature-download
blocked_by: [B-261]
---

# B-262 — A µTP SYN is refused and not ignored

libtorrent, and so qBittorrent, assumes every peer has µTP: it dials that first and turns to TCP only when it
has failed. This client has no µTP and says nothing. `DatagramKrpcTransport` reads the SYN, finds that it is
not KRPC and drops it; with the DHT off nobody is on the port at all. Either way the peer waits its timeout
out: 4.5 s from the dial to our `accept`, against 1.5 s when the SYN is answered with `ST_RESET` (research
§1.8, `scripts/utp_refusal.py`). Peers that dial us are the ones a NAT keeps us from dialling.

- **The decision and its reason.** Answer a µTP SYN with an `ST_RESET`: twenty bytes, the SYN's own connection
  id, and `ack_nr` its `seq_nr` — libtorrent ignores a reset that acknowledges what it never sent. libtorrent
  then dials TCP at once and remembers that this peer has no µTP.
- **Told apart before KRPC is tried**: twenty bytes or more, and the first of them `0x41`. A KRPC message
  starts with `d`. Only a SYN is answered; a reset that answers a reset is two clients talking for ever.
- **As many bytes out as came in**, so a forged source address gains nothing by it. A limit on refusals a second all
  the same: libutp keeps one.
- **To decide here: the DHT off.** The port is closed then and costs the peer the same 4.5 s. Opening it to
  refuse means a UDP socket for somebody who turned the DHT off; it asks nobody anything and joins nothing, and
  that has to be true and be said.
- Rejected: leaving it until µTP exists. The transport is deferred (D23) and this is not part of it.
- Not covered: a UDP port the router does not forward. The SYN never arrives and there is nothing to answer.

- AC: libtorrent as it ships, dialling a running kachok, reaches its listener in under 2.5 s at the median of
  five, and does not on the commit before. The DHT still answers on the same port in that run.
- AC: a test sends a SYN and reads the reset's id and `ack_nr`; one sends a reset, data and a cut header, and
  nothing comes back.
- Anchors: `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/io/DatagramKrpcTransport.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/runtime/TorrentSet.kt`,
  `engine/src/jvmTest/kotlin/io/github/youndie/kachok/engine/io/DatagramKrpcTransportTest.kt`,
  `scripts/utp_refusal.py`.
