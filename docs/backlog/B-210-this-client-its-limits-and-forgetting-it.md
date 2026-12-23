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

**Provisional.** The analysis of `feature-remote-control` has not been done. It is done just before this
stage starts, after [B-205](B-205-the-walk-through-pairing.md), and it may change, split or drop this item; the acceptance below is the brief's.


Forgetting is built in [B-204](B-204-the-phone-is-paired.md), on the page that stands in for the list. It moves here.

- AC: a limit set on the phone is in the window's settings, and is still there after a restart.
- AC: zero is no limit, and is shown in words.
- AC: a value the backend refuses shows its sentence and keeps what was typed; with the backend down
  nothing can be set and the page says why.
- AC: forgetting returns to pairing and deletes the token.
- AC: parity for every `RemoteClient_*`.
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredLimits.kt`
