---
id: B-210
title: "This client, on the phone: its limits, and forgetting it"
status: open
priority: P2
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-207]
---

# B-210 — This client, on the phone: its limits, and forgetting it

Forgetting is built in [B-204](B-204-the-phone-is-paired.md), on the page that stands in for the list. It moves here.

- AC: a limit set on the phone is in the window's settings, and is still there after a restart.
- AC: zero is no limit, and is shown in words. A limit is typed in KiB/s, as in the window, so that every value the window
  can set can be shown; it is read in the unit that suits it.
- AC: a value the backend refuses shows its sentence and keeps what was typed; with the backend down
  nothing can be set and the page says why.
- AC: forgetting returns to pairing and deletes the token.
- AC: parity for every `RemoteClient_*`, and goldens for what the canvas only describes ([B-206](B-206-references-for-the-list-and-what-hangs-off-it.md)).
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredLimits.kt`
