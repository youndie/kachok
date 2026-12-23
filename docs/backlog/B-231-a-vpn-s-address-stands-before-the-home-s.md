---
id: B-231
title: "The address of a VPN stands before the one a phone can reach"
status: done
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: implementation
---

# B-231 — The address of a VPN stands before the one a phone can reach

Found on 2026-12-23 while B-227 was built, on a Mac with a VPN on. The system lists its tunnel before the network card:

```
utun8  172.19.0.1 --> 172.19.0.1     what kachok lists first
en0    192.168.1.105                 where the phone is
```

`HomeNetwork.addresses()` keeps the system's order, and the first is called "the first to try" everywhere: at the top of
the settings and of what `serve --remote` prints, first in the QR code, and what the phone says it is connecting to. A
phone that scans asks all of them at once and gets in. A person who types an address takes the first, and gets no answer.
At this tunnel's address even the computer itself gets a reset.

`ServeRemoteTest.aPhoneIsLetInWithWhatWasPrintedAndAgainAfterARestart` takes the first address too, so it fails on such a
Mac and passes with the VPN off.

- Done looks like: an address of a point-to-point interface comes after those of a network. It is not dropped: a phone may
  be in the same VPN.
- AC: a test over a list of interfaces whose first is point-to-point.
- AC: the test above passes on a Mac with the VPN on.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/remote/HomeNetwork.kt`,
  `cli/src/test/kotlin/io/github/youndie/kachok/cli/serve/ServeRemoteTest.kt`

## What was done

Addresses of point-to-point interfaces come last; the rest keep the order the system has them in. The first eight are
what the QR code has room for, so on a computer with many a tunnel is also the first to be left out of it.

A VPN that makes an interface of another kind, as OpenVPN's `tap` does, is not told apart from a network.
