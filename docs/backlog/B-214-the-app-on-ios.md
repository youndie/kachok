---
id: B-214
title: "iOS: targets for `:wire` and `remote`, the app on a simulator, a walk"
status: open
priority: P3
size: L
stage: remote-3-out
blocked_by: [B-211]
---

# B-214 — iOS: targets for `:wire` and `remote`, the app on a simulator, a walk

**Provisional.** The owner's order is Android first. Two things about iOS are hypotheses until this
item: that it asks for the local network, and that it restricts cleartext.

- AC: the phone's scenarios of both features pass on an iOS simulator, against the computer's address on
  the network.
- AC: a real iPhone has been tried or the item says that it was not: a simulator uses the Mac's network.
- AC: what the walk found is filed.
- Anchors: `wire/build.gradle.kts`
