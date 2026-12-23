---
id: study-remote-pipeline-record
title: "The pipeline study — its freeze, its pins and its amendments"
type: research
status: active
date: 2026-12-23
---

# The pipeline study: what was decided around its frozen text

The questions, thresholds, stop rules and ledger fields are in
[study-remote-pipeline](study-remote-pipeline.md), and no byte below its marker moves. This document
carries the record of that freeze, what the freeze changed against the draft it was made from, the
pins, the answers to what was believed, and the amendments: appended, dated, with a reason.

<!-- frozen: path=docs/research/study-remote-pipeline.md bytes=12620 sha256=c1d9c4a3663151a2bd4bd68940b07ca632445c5695fbd72a1beab7f94c95097a scope=after-marker -->

The line above was printed by `brief_freeze.py --record`, the script of the `measurement-study` skill
(research-method 0.1.2), and is checked by the same script:

```bash
python3 <skill>/scripts/brief_freeze.py --brief docs/research/study-remote-pipeline-record.md
python3 <skill>/scripts/brief_freeze.py --brief docs/research/study-remote-pipeline-record.md \
  --history --window docs/research/study-remote-pipeline
```

**It is not in the gate yet.** Putting it there changes the Makefile and the workflow
(`fetch-depth: 0`), which is [B-194](../backlog/B-194-the-pipeline-study-is-in-the-gate-and-its-ledger-can-fail.md)
and not part of a documentation branch. Until then the freeze holds because somebody runs those two lines.

**The history check does not survive a squash.** This repository squashes its pull requests. If the
freeze and the first ledger file arrive on `main` in one commit, nothing on `main` can show which
came first. The branch shows it: the commit that added the frozen text is an ancestor of the one
that added the first ledger file.

**Owner of amendments after the window:** the repository's owner.
**Window:** closed on 2026-12-23 by the first file under
[study-remote-pipeline/](study-remote-pipeline/README.md) other than its README: the record of
`feature-remote-pairing`'s analysis sheet.

## What the freeze changed against the draft

The draft is §11 of the phone remote's technical brief. Its five questions and both of its numeric
thresholds — 40 % and 20 % for RQ1, half the median for RQ3 — are kept. What the method asked for:

| # | Changed | Why |
|---|---|---|
| 1 | `found_by` has eight words instead of five: `brief`, `research` and `implementation` are new | the draft's five had no word for a gap found while building, which is where most later gaps are found, nor for one known before the sheet; either would have been filed under a word it is not |
| 2 | a gap is defined, is counted once per cause, and counts only if it changed something | the sheet's author sets the numerator; without this, asking more questions raises the share |
| 3 | gaps found by re-reading the code count against the sheet; the share without them is printed beside | the draft says "of all gaps known". Leaving them out can only move RQ1 towards green, so it may not be the deciding figure |
| 4 | grey is written down for every question, and `counted` for the two that declare no threshold | the draft had green and red with nothing between them |
| 5 | RQ1 is grey under ten counted gaps, RQ4 under ten comparisons, RQ3 not measured under eight counted rounds | a share of four gaps or a zero over two pictures decides nothing. Each of these moves a verdict to grey or away from one, never towards green |
| 6 | RQ3 times both arms by one clock outside the tools; the draft took the loop's `time` from `answer.json` | that `time` is taken inside the loop's server (`youndie/viddik@7f14e22f612af0db407ae6cf32231dcae65fc012!/viddik-testing-core/src/jvmMain/kotlin/io/github/youndie/viddik/core/loop/LoopSession.kt`), after the client's own JVM has started. viddik's published 0.57 s includes that start. Two instruments, one table |
| 7 | in RQ3 each arm answers its own edit, the order alternates, the first round of an item is dropped, a ruler precedes the comparison | the draft ran the record on the sources the loop had just compiled, so the record would have been timed without its compilation |
| 8 | RQ3 is green only if the difference also lies outside its interval | the median alone says nothing about spread |
| 9 | RQ4 copies the loop's picture before the next question, and has a positive and a negative control | a new `show` deletes the last picture (viddik's loop document, "Limits"); a comparison nobody has seen fail is not evidence |
| 10 | RQ5 has a positive control per module, and counts mutants that cannot change behaviour apart | a run that kills everything and a run that tests nothing print the same line |
| 11 | "a walk was skipped" is joined by "a walk that did not say which states it missed" | half a walk would otherwise be counted as a whole one |
| 12 | each stop rule names the item that owns it, and one was added for a control that fails | a rule nobody owns does not fire |

## Pins

| Row | Pin | Where it came from |
|---|---|---|
| docs-bootstrap, the sheet's text | `v0.5.0`, commit `6f8b941500dd7cfd92651169c77b7d3bbd841fda` | `git rev-list -n 1 v0.5.0` in a clone, 2026-12-23 |
| docs-bootstrap, the checks | `v0.4.2` until [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) moves it | `.github/workflows/check.yaml` |
| viddik | `v0.10.0`, commit `7f14e22f612af0db407ae6cf32231dcae65fc012`; `0.9.1.81` until [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) moves it | the same way; `gradle/libs.versions.toml` |
| kaputt | **open** — what sborka's convention pins on the day of the first `mutationTest` | the item that runs it |
| Host of RQ3 and RQ4 | **open** — the machine the goldens are recorded on, probed when the ruler is run | [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) |
| Fixture and composable of the ruler | **open** | [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) |
| Subject's starting commit | `f118a2e` | `origin/main` on 2026-12-23 |

## What was believed, answered

| Belief | Answered by | Answer |
|---|---|---|
| the loop's picture is byte-identical to the record's on this machine | [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) | — |
| `viddikLoop` works in `:ui` as built here | [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) | — |
| `mutationTest` runs in every module named | [B-196](../backlog/B-196-the-socket-and-its-backend-move-to-control.md), the first to change one | — |

## Counts so far

From the ledger, on 2026-12-23. **No share is printed**: the frozen text wants the reader that
computes it to be shown failing first, and that reader is [B-194](../backlog/B-194-the-pipeline-study-is-in-the-gate-and-its-ledger-can-fail.md).

| Sheet | Rows | Cells marked open | Answers | Ended as | Counted gaps |
|---|---|---|---|---|---|
| `feature-remote-pairing` | owner 25, shared facts 7, life cycle 6, questions 3 | 20 + 6 + 8 + 1 | 37 | 29 decisions, 1 item, 7 lines | 31 `analysis`; 10 `research` beside them; 5 more changed nothing, and 1 was the brief's own question |

One of the 31 became an item of its own ([B-218](../backlog/B-218-kachok-remote-lists-revokes-and-shows-a-code.md)); the rest changed a
line in an item, a rule or a state. Of the ten found by reading the code two became items
([B-215](../backlog/B-215-what-the-socket-changes-is-kept.md) and
[B-217](../backlog/B-217-serve-remote-is-the-machine-s-one-client.md)) and two are most of the acceptance of
[B-199](../backlog/B-199-the-listener-refuses-everything-unpaired.md). What the same reading found for the
other feature waits for that feature's sheet.

## Amendments

None.
