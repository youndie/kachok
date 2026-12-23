---
id: B-223
title: "The lock file's test takes the same port twice for a file nobody wrote"
status: open
priority: P3
size: S
stage: infra
found_by: implementation
---

# B-223 — The lock file's test takes the same port twice for a file nobody wrote

`SingleInstanceTest.aReaderHoldingTheLockFileDoesNotLockTheNextClientOut` failed once on 2026-12-23 in a full build on the
Linux build machine: "the client came up without writing the file". The file had been written: `claim()` answered with
an instance, and it answers null when the write fails.

The test closes a socket, writes its port into the file as a dead client's, and then expects another port there. The new client
asks the system for any free port, and may get the very one that was let go. That machine has 4,096 to choose from
(`net.ipv4.ip_local_port_range` is `55540 59635`) and a full build uses many of them; most systems have several times as many.

- What tells the two files apart is the second line, the secret, which is new with every claim.

- AC: the test compares the secret and not the port, and still fails when `writeLock` is taken out of `bind`.
- Anchors: `control/src/test/kotlin/io/github/youndie/kachok/control/SingleInstanceTest.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/SingleInstance.kt`
