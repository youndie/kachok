---
id: B-236
title: "Every test that makes a TorrentSet asks the home's router for a port"
status: open
priority: P3
size: S
stage: m9-swarm
found_by: development
---

# B-236 — Every test that makes a TorrentSet asks the home's router for a port

Found while running the mutants of [B-216](B-216-the-backend-fetches-a-magnet.md) on 2026-12-23. `TorrentSet` asks the router to forward its
port, and nothing turns that off. A test's set asks as well: on a machine behind a router that does not answer, closing it waits
about four seconds. `BackendTest` has 25 tests and takes two minutes; in a network namespace without a route it takes less than one.
Where the router does answer, tests open ports on it.

- AC: a set can be made that asks no router, and the tests make that one. Those of the mapping itself keep their own.
- AC: the time of `:control:test` before and after is written here.
- Anchors: `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/runtime/TorrentSet.kt`
