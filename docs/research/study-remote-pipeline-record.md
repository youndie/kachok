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
(research-method 0.1.2), copied into `scripts/` byte for byte. `make check` runs it twice, since
[B-194](../backlog/B-194-the-pipeline-study-is-in-the-gate-and-its-ledger-can-fail.md): the text against the
line, which a changed byte fails, and the line against git's history, which a line re-made to match fails.
Both were seen failing, and so was the ledger's reader on three bad records:
[gate-shown-failing.txt](study-remote-pipeline/raw/b-194/gate-shown-failing.txt).

**The history check would not have survived a squash.** This repository squashes its pull requests, and the
freeze and the first ledger file in one commit would leave nothing on `main` to say which came first. The branch
that carried both was therefore merged with a merge commit (youndie/kachok#178, `535bb82`), and the commit that froze
the text, `6904212`, is an ancestor of every one that added a record. The check needs the whole history, so
the workflow's checkout has `fetch-depth: 0`; in a shallow clone it fails rather than passes.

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
| docs-bootstrap, the checks | `v0.5.0` since 2026-12-23 (youndie/kachok#175); `v0.4.2` before | `.github/workflows/check.yaml` |
| viddik | `0.10.1.87`, a snapshot of commit `c7eb0f6b9b7c30629f171bc5063762b1f4fb6d0d`, since 2026-12-23 and after [B-203](../backlog/B-203-the-module-the-phone-s-app-is.md), whose rounds and comparison are 0.10.0's: `v0.10.0` with [the fonts found](#the-loops-picture-is-not-the-records). `v0.10.0`, commit `7f14e22f612af0db407ae6cf32231dcae65fc012`, in [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) and its rulers; `0.9.1.81` before | the same way; `gradle/libs.versions.toml` |
| kaputt | `0.1.0.25`, what sborka `0.5.0.162` pins | the plugin's own line in the run of [B-194](../backlog/B-194-the-pipeline-study-is-in-the-gate-and-its-ledger-can-fail.md)'s control in `:control` |
| Host of RQ3 and RQ4 | Apple M1, 8 cores, 16 GB, macOS 27.0.1, Gradle 9.8.2 with the configuration cache on; the owner's working machine, never idle | probed by `scripts/edit_loop.py`, [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) |
| Fixture and composable of the ruler | `list - seven-states`; `TorrentRow`, the gap between its columns | [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md). Not `main - window`: `--component` is a substring and would record seven fixtures against the loop's one |
| Subject's starting commit | `f118a2e` | `origin/main` on 2026-12-23 |

## What was believed, answered

| Belief | Answered by | Answer |
|---|---|---|
| the loop's picture is byte-identical to the record's on this machine | [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) | **No** with viddik 0.10.0: three fixtures of three differ, and two records of the same sources do not. **Yes** with 0.10.1.87, the same three. [Below](#the-loops-picture-is-not-the-records) |
| `viddikLoop` works in `:ui` as built here | [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) | It starts, sees every edit and answers `rendered`; with 0.10.0 what it draws lacks this application's fonts, with 0.10.1.87 it does not |
| `mutationTest` runs in every module named | [B-196](../backlog/B-196-the-socket-and-its-backend-move-to-control.md), the first to change one | **not as it is named**: in `:control` the plain task instruments `:engine` too and its baseline fails, on two files kaputt 0.1.0.25 gives one coverage table. With `-Pmutation.target` naming the module's own files it runs, and the counts are of those files. Not answered yet for `:cli` and `:engine` |

## The loop's picture is not the record's

Found by [B-195](../backlog/B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md) on 2026-12-23, viddik 0.10.0.
`list - seven-states`, `add - magnet` and `main - window` were drawn by both from the same sources: three
differences. Both controls did what they must: two records gave the same bytes, and the record from before
a visible edit was reported as different. The pairs are in
[raw/b-195/](study-remote-pipeline/raw/b-195/).

**It is not an old picture.** An edit shows in the next one. What differs is the letters: the loop draws the
text in the system's face and every icon as a question mark in a box. Compose 1.13.0 opens a
`Font(resource = …)` through the context class loader of the thread that draws (`DesktopFont_desktopKt.typefaceResource`
in `ui-skiko-desktop-1.13.0.jar`, read with `javap`), and falls back to a system face without a word when
the file is not there. Reading the icon font through the application's own class instead brought the icons
back and left the text as it was, which had not been changed. *Which* thread draws in the loop, and what
its loader is, was not established: that is viddik's to find.

**Found and fixed the same day** (youndie/viddik#100, in 0.10.1.87). The thread is AWT's event thread, and its
loader stayed that of the loop's first render, which is closed when that render ends. The three fixtures were
compared again on this machine: three of three are the same bytes, both controls did what they must. The rows
are the last in `raw/b-195/pictures.jsonl`; the pairs beside it are 0.10.0's.

**What it does to the study.** The frozen text has a difference red "whatever its cause turns out to be". So
the first item that draws a screen makes the fourth question red without one old picture having been seen,
unless viddik is fixed before it or the owner amends the text ([declined since](#proposed-and-declined)). No comparison of an
item that drew a screen exists yet, so nothing is counted. The third question times edit to picture and is
untouched, though what the loop's time buys here is a layout and not the golden. *This held for `:ui` under 0.10.0.
The one item that drew a screen before the fix, [B-203](../backlog/B-203-the-module-the-phone-s-app-is.md), drew it in
`:remote`, whose font the loop found already: no difference. From 0.10.1.87 on a difference in either module is a
finding, and the loop's time buys the golden.*

## The mutants' positive control

| Module | Assertion removed | Before | After | Verdict |
|---|---|---|---|---|
| `:control` | `assertEquals("no limit", Rates.describe(0))` in `RatesTest` | 108 killed, 85 survived of 193 | 104 and 89 | the four mutants of `Rates.kt:44` flipped and no other: the run can be believed ([B-194](../backlog/B-194-the-pipeline-study-is-in-the-gate-and-its-ledger-can-fail.md)) |
| `:wire` | `assertContains(refused.why, "update the client")` in `PairingMessagesTest` | 15 killed of 15 | 14 and 1 | the mutant of `Version.kt:39` flipped and no other: the run can be believed ([B-197](../backlog/B-197-wire-pair-hello-and-why-a-refusal.md)) |
| `:remote` | the `assertEquals` of `itWaitsTwiceAsLongEachTimeAndNeverLongerThanFifteenSeconds` in `BackendClientTest` | 55 killed, 8 survived of 63 | stopped by hand after 14 | the four mutants of `BackendClient.kt:52` and `:77` flipped: the run can be believed ([B-203](../backlog/B-203-the-module-the-phone-s-app-is.md)) |
| `:cli` | the assertion about the colours in `ServeRemoteTest` | 43 killed, 8 survived of 51 | 41 and 10 | the two mutants of the colours in `PairingPrint.kt` flipped and no other: the run can be believed ([B-200](../backlog/B-200-serve-remote-prints-how-to-pair.md)) |
| `:engine`, first | the `assertEquals` of `closedBeforeItIsStartedItOpensNothing` in `LsdSocketTest` | 19 killed of 19 | 12, 3 timed out, 4 survived | **not to be believed**: its two mutants did not survive, four that nothing touched did. Six runs of the tests shared one fixed port and failed each other ([B-222](../backlog/B-222-closing-while-local-discovery-starts-throws.md)) |
| `:engine`, with a port for each run | the same | 13 killed, 2 timed out, 4 survived of 19 | 11 and 8 | the two mutants of `LsdSocket.kt:114` flipped, and the two that had timed out, which change nothing, survive: the run can be believed |

## The rulers

Eight counted rounds each on `list - seven-states`, 2026-12-23, `scripts/edit_loop.py ruler`:

| Pair | Medians, ms | Second minus first, 95 % |
|---|---|---|
| show / show | 10 582 and 11 099 | −892 … +492 |
| record / record | 13 465 and 13 087 | −1 142 … +324 |

Neither tells a command from itself, which is all a ruler is asked. What it says beside that: on this
machine a difference under about a second is not visible in eight rounds. The loop's and the record's
medians are not compared here: they were not taken in the same rounds, and RQ3's own begin with the first
item that draws a screen.

Two earlier runs are void and kept. `ruler-void-seven-fixtures.jsonl` timed `main - window`, for which
`--component` records seven fixtures. `ruler-void-busy.jsonl` ran beside another repository's tests, the
load average ending at 85; there show against show lay outside its interval (+100 … +3 616 ms). After it, and
before the third, the harness was made to start a round only when half the machine is free, and to write how
busy it was before each.

## Counts so far

`scripts/study_ledger.py` prints them, and `make check` runs it: a record with an empty field stops the gate
instead of being counted. On 2026-12-23, after one sheet, it says that the sheet named 31 of the 41 counted
gaps that were not known before it, 76 %; without those found by reading the code, 31 of 31. **Not a verdict**:
no item of the feature is built yet, and what building finds goes into the same denominator.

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

Of the text after the window, by the owner. The frozen file does not change: this is what it is read with.

1. **RQ5, whose first run is the item's count** (accepted by the owner, 2026-12-23; proposed in
   [B-222](../backlog/B-222-closing-while-local-discovery-starts-throws.md)). *Frozen:* "at the **first** `mutationTest`".
   *Read as:* at the first `mutationTest` of a module whose positive control did what it must. The reason: the first run
   of B-222 was false. It said 17 of 19 killed, and some of them were killed by the tests of the neighbouring mutants, which
   shared a port. By the question's own control "a run that cannot be believed" was being counted.
   *What it changes:* the record of B-222 and no other, from 17 killed, 0 timed out and 2 survived to 13, 2 and 4. It was
   proposed and accepted after both runs were seen, and it makes the count worse. RQ5 has no threshold it could move.

### Proposed, and declined

1. **RQ4, the comparison** (B-195; declined by the owner, 2026-12-23). It would have compared the loop's picture with a fresh
   loop's and not with the record's, because under viddik 0.10.0 the two differed whatever the loop did. In 0.10.1.87
   the loop's picture is the record's, so the question is asked as it is frozen.
