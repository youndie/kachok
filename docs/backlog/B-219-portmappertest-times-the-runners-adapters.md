---
id: B-219
title: "PortMapperTest's clock times the runner's network adapters, and fails on Windows"
status: done
priority: P2
size: S
stage: m9-swarm
epic: feature-download
---

# B-219 — PortMapperTest's clock times the runner's network adapters, and fails on Windows

`PortMapperTest.aRouterThatNeverAnswersGivesUpQuicklyAndSaysSo` failed the `windows` job twice on
2026-12-23, on two pull requests that change nothing but documents, and passed both times when the
job was run again:

| Run | Head | Attempt 1 | Attempt 2 |
|---|---|---|---|
| `51301767598` (#177) | `1e528f5` | failed: "gave up after 3102ms" | passed |
| `51306409077` (#178) | `3ef05a4` | failed: "gave up after 2014ms" | passed |
| `51308118754` (`main`) | `535bb82` | passed | — |

The assertion is `elapsed < 2_000` (`PortMapperTest.kt:115`). With the test's own settings the
mapper's waits add up to well under a second: two NAT-PMP attempts of 300 ms and a UPnP search of
50 ms (`mapperFor`, lines 63–76). So the runner added one second in one run and two in the other:
two first attempts of three that day. `build` on Linux was green on the same commits. Every run of `ci.yml` that `gh run list` shows
before these, back to 2026-12-15, passed.

**What the clock covers, read from the code.** The test builds its `UpnpMapper` with a short
`discoveryTimeout` and a search address nothing listens on, and leaves `localAddresses` at its
default, `routableAddresses` — the machine's real adapters. In `UpnpMapper.discover()` the deadline
is taken (`UpnpMapper.kt:148`) *after* the adapters are listed and a channel is opened, bound and
sent from for each address; `open()` also calls `NetworkInterface.getByInetAddress` once per
address. None of that is bounded by `discoveryTimeout`, and all of it is inside the test's two
seconds.

**What is a hypothesis.** That the extra seconds are those calls. Nothing timed them on
`windows-latest`; the two readings being a second apart is what suggests a per-adapter cost and it
is no more than a suggestion.

- **The decision and its reason.** First the number: the failing assertion prints how long each
  half took — the NAT-PMP exchange, the listing and opening, the search — so that the next red run
  says where the time went instead of how much there was. Then the test names its own local
  addresses, as it already names its gateway and its search address: the bound exists to keep *the
  mapper's* waits from growing "into something no launch can hide", and a test that also times the
  runner's adapters fails for a reason no change to the mapper caused.
- **And one decision this item has to take rather than inherit**: whether `discoveryTimeout` should
  cover the listing and the opening. Today a machine whose adapters are slow to list pays that time
  on top of the timeout, unbounded. Starting the deadline earlier bounds it, and on such a machine
  leaves no time to hear a router at all. Whichever is chosen gets a test with a `localAddresses`
  that is slow on purpose, so that the choice is written down as behaviour.
- Rejected: raising the bound. Three seconds would have passed one of the two runs and five both,
  and either would let the sum the test guards grow by that much unnoticed.
- Rejected: running the job again, which is what happened twice. The gate that merges on a green
  head commit then depends on how many times somebody pressed the button.
- Not covered: why listing adapters is slow on that runner, if it is. That is the JDK's and the
  image's; this item only stops timing it by accident and decides what the mapper does about it.

- AC: the test's failure message names the time of each half; `:engine:jvmTest --tests
  '*PortMapperTest'` passes twenty times in a row on `windows-latest`; a test whose
  `localAddresses` sleeps shows the behaviour that was chosen for a slow listing; the comment above
  the test says what its bound covers.
- Anchors: `engine/src/jvmTest/kotlin/io/github/youndie/kachok/engine/nat/PortMapperTest.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/nat/UpnpMapper.kt`,
  `.github/workflows/ci.yml`.

## Findings — 2026-12-23

**The hypothesis is refuted, and what took the seconds was not found.** Measured on `windows-latest`,
on a branch deleted since, with the test as it stood on `main` and a clock on each phase:

| Runs | How | Adapters listed | Total |
|---|---|---|---|
| 15 fresh JVMs on one runner | the calls alone, 18 interfaces of which 2 addresses are routable | 14–18 ms, and 6–7 ms for the first socket; `getByInetAddress` under 1 ms | — |
| 6 runners | `ci.yml`'s five `check` tasks with `--rerun-tasks` | 1–3 ms | 755–812 ms |
| 12 runners | exactly `ci.yml`'s command | 1–5 ms | 750–872 ms |

The waits were the 606–609 ms and 50–53 ms they are set to be in all eighteen, and what varied was making
the `HttpClient` inside `UpnpMapper`: 90–206 ms, on the test's clock because the mapper was made after
it started. It is the only phase that varied and that is not proof: none of the eighteen was slow.
Both red runs came some 13 seconds after the suite started, in a job whose compilation was in the
cache; the twelve runs repeat that and did not repeat the failure.

**So the test times less and says more.** The adapters are the test's own and the mapper is made before
the clock starts, which leaves the mapper's waits. If the lost seconds were in either, they cannot fail
it again; if they were in the waits themselves — a runner that stood still — they can, and the message
now names NAT-PMP, the listing and opening, the search, and the making that is not counted.

**`discoveryTimeout` stays what it was: how long the mapper listens once every search has left.** The
listing and the opening come on top of it, unbounded. Counted from the start it would bound them, and
leave a machine with slow adapters no window to hear its router in, which reports a router as absent;
the ask is off the opening path, so nobody waits for the difference.
`UpnpMapperTest.aSlowListingDoesNotUseUpTheWindow` has a listing longer than the window, and goes red
when the deadline is moved above it.

- `PortMapperTest` alone ran twenty times in a row on one `windows-latest` runner, seven tests each,
  none failed. The making of the mapper was added to the message after that.
- Four other tests of `:engine` turned out to fail on the Linux build machine on a clean `main`:
  [B-220](B-220-a-silent-tracker-holds-up-a-stop.md).
