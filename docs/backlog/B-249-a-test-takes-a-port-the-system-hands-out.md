---
id: B-249
title: "Tests of serve --remote take a port the system hands to others too"
status: done
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: ci
---

# B-249 — Tests of serve --remote take a port the system hands to others too

CI failed on 2026-12-24 on the pull request of [B-245](B-245-three-sentences-say-one-thing-twice.md), which has nothing in `:cli` (run 51576973829, `build` on
`ubuntu-latest`):

```
ServeRemembersTest > anAgentIsAttachedToItAndNotGivenAnEngineOfItsOwn() FAILED
remotes cannot connect to port 39259: Address already in use
```

`atFreePort` asked the system for a port, closed it, and wrote it down for `serve` to open a moment later. In between the system gives the same port to
whoever asks, and Gradle runs the tests of several modules at once. [B-224](B-224-a-closed-port-is-taken-a-moment-longer.md) met the same and changed the `freePort` of
`ServeRemoteTest` to take one from below that range. The other helper, of `ServeRemembersTest` and `RemoteTest`, was not changed with it.

- AC: one helper for the three, with a port from below the range the systems hand out.
- AC: how often each of the two ways loses its port is measured.
- Anchors: `cli/src/test/kotlin/io/github/youndie/kachok/cli/serve/Serving.kt`

## What was done

`freePort` and `atPort` are in `Serving.kt`, and `ServeRemoteTest` has none of its own. Nothing outside the tests changed.

**Measured** on Linux, with four threads beside it that ask the system for ports: one of the system's was somebody else's 100 ms later in 17 of 600 tries, one
from below the range in none of 600. The machine hands out 4 096 ports and not the 28 000 of a default Linux, so on a runner it is rarer. Who had 39259 the
run does not say.

**Left as it is:** `DhtPortTest` of `:engine` finds its port the first way too, because it has to be free for UDP as well. It has not failed for this.
