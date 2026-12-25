---
id: B-261
title: "What µTP would reach, what its absence costs, and whether this JVM can carry it"
status: done
priority: P2
size: M
stage: m9-swarm
epic: feature-download
blocked_by: [B-101]
---

# B-261 — What µTP would reach, what its absence costs, and whether this JVM can carry it

[B-101](B-101-utp-transport.md) deferred µTP on an argument and not on a measurement: a peer that
cannot be reached over TCP is behind a NAT, and "µTP does not traverse a NAT either" (research D14).
That sentence has a hole. A client that runs the DHT and µTP on one UDP port keeps that port's NAT
mapping open with its own DHT traffic, and a NAT that filters by port alone then lets a stranger's
µTP SYN in where it would drop a TCP one. How many peers of a real swarm are like that is a number,
and nobody has taken it. The README meanwhile says the opposite of D14: that 65 % of dials time out
"because the peer is behind a NAT that only µTP would reach".

- **The decision and its reason.** Measure before designing. Three questions, each with its
  threshold written here before the first run, because each decides something different: whether to
  build the transport, whether to do something small now, and whether the design D1 and D3 describe
  can carry it.
- Not covered: building any of it. The items this opens are where that happens.

## The questions, fixed before the first run

**RQ1. How much further would a dial reach?** Every address a public swarm's DHT lookup returns is
tried over TCP (one `connect`, 10 s, this client's own timeout) and over µTP (an `ST_SYN`, sent
again at 3 s and 6 s, 10 s in all) at the same time. A TCP peer is one whose `connect` completed; a
µTP peer is one that answered `ST_STATE` acknowledging our SYN. `gain` is the peers µTP reached and
TCP did not, over the peers TCP reached.

- GREEN, µTP earns its place as reach: `gain` ≥ 25 % on both swarms.
- RED, D14 stands as it is: `gain` ≤ 5 % on both.
- Anything else is grey. Fewer than 200 addresses on a swarm is "not measured" for that swarm.
- Control: the same probe against a libtorrent of our own reports both transports; against a closed
  port it reports neither.

**Amended 2026-12-25, after two runs, and it can only raise `gain`.** The control failed: a libtorrent
with no torrents answers the SYN with an `ST_FIN` that acknowledges it, and the probe counted
`ST_STATE` alone. Such a peer is reached over µTP exactly as one that accepts and hangs up is
reached over TCP, so both now count, and the `ST_FIN` ones are reported on their own so that the
rule as first written can still be read off. No threshold moved. The two runs under the old rule are
kept, and named as such.

**RQ2. What does a peer that dials *us* pay for our having no µTP?** A libtorrent client dials a TCP
listener whose UDP port is (a) closed, (b) open and silent, which is this client with the DHT on
since [B-143](B-143-the-dht-port-is-the-listeners-and-forwarded.md), (c) open and answering the SYN
with `ST_RESET`. The time from adding the peer to the TCP `accept`, five rounds each, interleaved.

- GREEN, an answer is worth sending: the median of (c) is at least 1 s under that of (b).
- RED: it is not.
- Control: with outgoing µTP off in libtorrent, all three arms are the same.

**RQ3. Can one virtual thread and a `DatagramChannel` carry it?** Datagrams of 1 400 bytes over
loopback on the Linux build machine, received by one virtual thread into direct buffers, from one
sender and from 64 sources in turn; bytes allocated per datagram on the receiving thread, and
datagrams per second.

- GREEN: at least 40 MB/s of payload, twice the best the reference client did on this link (D16),
  and no allocation per datagram from either.
- RED: under 20 MB/s. Anything else is grey and says which half was missed.

**RQ4. How many peers would hole punching reach?** Added 2026-12-25, after RQ1's first two runs and
before any run of its own, because D14 says hole punching is how µTP would earn a place and nothing
had counted it. The peers that accept TCP are asked for their extension handshake and held for
seventy-five seconds while they send PEX. An address is *punchable* when a held peer that offers
`ut_holepunch` lists it with the holepunch flag (`0x08`), and it answers neither TCP nor µTP when
tried. `punch_gain` is the punchable over the peers TCP reached.

- GREEN, hole punching is the reason to build µTP: `punch_gain` ≥ 25 % on both swarms.
- RED: ≤ 5 % on both. Anything else is grey.
- It is an upper bound and is reported as one: a listed address may have left, and a punch may fail
  on a NAT that gives every destination its own port. *(Wrong, seen after the run: seventy-five seconds
  of PEX is also less than a client hears in an hour, so it is an estimate that errs both ways.)*

- AC: each question has a verdict in the research with the number and how it was taken, D14 is
  amended where the measurement contradicts it, and the README says what the research says. **Met.**
- Anchors: `scripts/utp_reach.py`, `docs/research/research-architecture.md`, `README.md`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/io/DatagramKrpcTransport.kt`.

## Result — 2026-12-25

| | Verdict | The number | The raw runs |
|---|---|---|---|
| RQ1, reach | **grey** | 10.8 and 9.1 % on Ubuntu's swarm, 4.0 and 3.8 % on Debian's; by the first rule 8.0 and 3.4 % | `raw/swarm-*.json` |
| RQ2, a refusal | **green** | 4.50 s against 1.50 s | `raw/refusal.txt` |
| RQ3, the JVM | **grey** | 107 MB/s at the slowest; 130 B a datagram from 64 peers | `raw/datagram.txt` |
| RQ4, hole punching | **grey** | 10.2 % and 0.7 % | `raw/swarm-*-3-punch.json` |

They are under `docs/research/measurements-2026-12-25/`. The tables, the sources that were read and what
follows are research §1.8 and D23; the item that came out of it is
[B-262](B-262-a-utp-syn-is-refused-and-not-ignored.md).

**What it does not show.** One line in one evening, two swarms of Linux images, and only dialling: how many
peers would reach *us* over µTP and do not over TCP was not measured. The probe dialled from an
ephemeral port that no router forwarded. That hardly moves what a dial reaches and it moves what the number is
worth: with a port the internet can see, part of those peers would come to us over TCP by themselves. The commit cannot prove that the
thresholds came before the numbers, because the item and the runs are in the same one; the amendment after the
first two runs is marked where it was made.
