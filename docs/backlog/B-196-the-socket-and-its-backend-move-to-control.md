---
id: B-196
title: "The socket and its backend move from `:cli` to `:control`"
status: open
priority: P1
size: M
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-194]
---

# B-196 — The socket and its backend move from `:cli` to `:control`

The only thing that speaks `:wire` is `kachok serve`, and its socket and its `Backend` are internal
classes of `:cli`. The window has to host the same listener and may not depend on `:cli`, which is why
the MCP server moved to `:control` in [B-117](B-117-one-client-for-the-window-and-the-agent.md) (research D17).

- **A move and nothing else.** No new message, no new address, no new limit: whatever breaks is the
  move's. What the code has to learn before a stranger reaches it is [B-199](B-199-the-listener-refuses-everything-unpaired.md).
- `Backend` stops deciding where its connections come from: it is handed them, so that [B-199](B-199-the-listener-refuses-everything-unpaired.md) can put a
  second listener beside the loopback one.
- Rejected: copying the four files into `:ui`. Two copies of a protocol disagree within a month.

- AC: `kachok serve` does what `docs/services/cli.md` §2 says, the lines it prints included, and
  a client written against the version before connects to it.
- AC: the socket's and the backend's tests pass from `:control`, the one that asserts the loopback
  address among them, with no assertion changed.
- AC: `scripts/verify_runtime_image.sh` passes and the module list in `cli/build.gradle.kts` is as it
  was.
- AC: a refused request is still a `Refused` with a sentence, and a client that has gone away takes
  nothing down with it.
- AC: `docs/services/cli.md` and `docs/services/control.md` say where the code is now, on `main`.
- AC, for the study: `b-196.json` is in the ledger before this merges, with every field of the frozen table; the survivors of the moved code are counted and not killed here.
- Anchors: `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/`, `cli/src/test/kotlin/io/github/youndie/kachok/cli/serve/`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt`
