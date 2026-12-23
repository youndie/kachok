---
id: B-229
title: "\"Last connected\" is when a phone came and not when it was last there"
status: done
priority: P3
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: walk
---

# B-229 — "Last connected" is when a phone came and not when it was last there

Found on 2026-12-23 in [the walk](B-205-the-walk-through-pairing.md). A phone was connected from 21:24 to 21:36. Its row
said "connected now" until 21:36, and "last connected 2026-12-23 21:24" a moment later.

That is what [B-198](B-198-the-devices-codes-tokens-and-revoking.md) decided: the time is that of the last accepted `hello`, written
when the phone comes and again when it goes. The words are read as when it was
last here, and that is what somebody who does not recognise a row wants to know. The app connects only while it is on the
screen, so today the difference is minutes; it grows with whatever keeps a phone connected longer.

- Done looks like: the time is that of the end of the last connection, or the row says what it is.
- AC: a phone that was connected for ten minutes has the time it left.
- To be kept: a computer that is killed with a phone on it still has a time for it, that of its `hello`.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteDevices.kt`

## What was done

`RemoteDevices.closed` writes the time of the end beside the record, whatever way the connection ended, the client's own
stop included. The time of the `hello` is written when the phone comes, as before, and stays for a computer that is killed.
Records of earlier versions are read as they are: theirs is the time of a `hello` until the phone is there once more.

The listener gives the time before it says that the phone has gone, so a row never shows the time of the `hello` in between.
