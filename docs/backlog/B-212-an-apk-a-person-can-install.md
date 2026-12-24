---
id: B-212
title: "An APK a person can install"
status: dropped
priority: P2
size: M
stage: remote-3-out
blocked_by: [B-211]
---

# B-212 — An APK a person can install

**Provisional: it has no acceptance anybody can meet yet.** Where a person gets the app and what signs it
is the owner's question (research, Open question 6). `distributions.yml` builds the installers of the
desktop client and would be where an APK is built.

- AC, once that is answered: a release carries an APK that installs on a phone that never saw the
  project; the README says where it is and what it is signed with.
- Anchors: `.github/workflows/distributions.yml`

## Decision — 2026-12-24, the owner

**Dropped: a person builds the app for themselves.** The command is in [remote](../services/remote.md) §3. Nothing is published, so
there is nothing to sign.
