---
id: B-251
title: "A test waits for a moment in the middle of a download"
status: done
priority: P2
size: S
stage: m9-swarm
epic: feature-download
found_by: ci
---

# B-251 — A test waits for a moment in the middle of a download

CI failed on 2026-12-24 on the pull request of B-247, which does not touch the order of a download (run 51628859964, `build` on
`ubuntu-latest`):

```
CommandsEndToEndTest > sequentialFillsTheFileFromBothEnds() FAILED
it finished before a sample landed; slow the seed
```

The seed gave eight blocks, one in 8 ms, so the download took about seventy milliseconds. The test looked at it every 20 ms and
needed a look between the third piece and the last. A runner that slept through those had a complete torrent before it.

- AC: the test does not depend on when it looks.
- Anchors: `ui/src/desktopTest/kotlin/io/github/youndie/kachok/ui/session/CommandsEndToEndTest.kt`,
  `swarm/src/main/kotlin/io/github/youndie/kachok/swarm/LocalSwarm.kt`

## What was done

The seed goes quiet after four of the eight blocks, as in [B-113](B-113-shutdowntest-interrupts-a-download-that-has-already-finished.md). `LocalSwarm` passes on what `SeedingPeer` could do already.

With exactly four blocks on the disk the test says more than before: between the two ends there is nothing. It used to allow for the eight pieces
a client works on at once, and in a torrent of eight pieces that check never ran.

**Broken by hand:** without `sequential = true` the test fails.
