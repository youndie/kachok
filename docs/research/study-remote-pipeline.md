---
id: study-remote-pipeline
title: "The pipeline study that rides on the phone remote — the pre-registration, frozen"
type: research
status: active
date: 2026-12-23
---

What follows is the pre-registration of a study that rides on the phone remote's backlog, written on
2026-12-23 before anything it measures happened: no analysis sheet existed, no item of the remote
was written, no walk was made, and neither viddik 0.10.0 nor the remote's mutants had been run here.

Nothing below the marker is edited, including where it turns out wrong. Pins, what this text changed
against its draft, amendments and the results of the first counts are in
[study-remote-pipeline-record](study-remote-pipeline-record.md); the raw records are in
[study-remote-pipeline/](study-remote-pipeline/README.md).

<!-- ---8<--- everything after this line is the received text, byte for byte ---8<--- -->
# Pre-registration: what an analysis sheet, an edit loop and mutants are worth on one real feature pair

**Question:** three tools changed on 2026-12-23 — docs-bootstrap 0.5.0 (an analysis sheet before a
feature's items, a walk after them), viddik 0.10.0 (`viddikLoop`), and mutation testing as the
kotlin-fullstack skills now prescribe it. What does each one find or save on work that was going to
be done anyway?
**Subject:** kachok's phone remote: two features, `feature-remote-pairing` and
`feature-remote-control`, built one after the other.
**Output:** a verdict per question, the ledger, the raw logs.
**Budget:** ten minutes an item for the ledger. The harness runs named below are outside it, and
their time is recorded.
**Non-goals:** a change to docs-bootstrap, viddik or kaputt; a tool that comes out of the study; a
claim about any other project. An item proposing one does not belong in this backlog.

## Verdicts

- **Green** and **red** are the conditions in the table below, as written.
- **Grey** is anything that is neither. The results say which condition it missed.
- **Counted** is the verdict of a question that declares no threshold: the counts, and nothing said
  about whether they are good.
- **Not measured** carries its reason. A record that was not made at the time is never
  reconstructed from memory.

## Research questions

| RQ | Question | Green | Red |
|---|---|---|---|
| RQ1 | Of a feature's gaps, how many did the analysis sheet name before the items were written, how many did the walk find, how many surfaced otherwise? | the sheet named at least 40 % of the feature's counted gaps, on **both** features | under 20 % on **either** |
| RQ2 | What does the walk find that the sheet and the tests did not? | none declared: counted | none declared |
| RQ3 | How long is edit → picture with `viddikLoop`, against `viddikRecord --component … --force` on the same fixture? | the loop's median is at most half the record's, and the paired difference lies outside its 95 % interval | the loop's median is not below the record's |
| RQ4 | Does the loop ever show an old picture? | zero differences over at least ten comparisons | one difference |
| RQ5 | What do surviving mutants buy? | none declared: counted, with the wall time as the price | none declared |

RQ1's 40 % sits where docs-bootstrap's own retrospective study put its two projects: 38 % and 58 %
of the gaps that later became items. That study left the prospective question open; this is one
prospective reading of it. RQ3's half is chosen well inside viddik's own table (0.57 s against
1.65 s, a ratio of 0.35, on an idle machine), so a green is not a restatement of the best case.

## RQ1 — what a gap is, and how it is counted

A **gap** is one thing the documents as they stood when the sheet was opened did not settle and an
implementer would have had to: a control, rule or field no item owns; a fact two places state
differently; a life cycle, a refusal, a silence or a repetition nobody decided.

- **One gap per cause, not per cell.** Three cells with one answer are one gap.
- **A gap counts only if it changed something**: an item, an acceptance criterion, a rule, a
  scenario, a screen state or a message of the contract. A cell answered with "nothing changes" is
  recorded with `changed: none` and counted on neither side of the share. Without this the sheet
  could raise its own share by asking more questions.
- **`found_by` is one of eight words, and every gap has exactly one** — the first that applies in
  time:

| `found_by` | Meaning | In the deciding share |
|---|---|---|
| `brief` | named as an open question or a hypothesis by the technical brief | no — known before the study |
| `research` | found while re-reading the code to amend the research, before the sheet was opened | yes, as not found by the sheet |
| `analysis` | named by the analysis sheet of that feature, before its items were written | yes, as found by the sheet |
| `implementation` | found while building an item: its acceptance criteria had to change, or a decision was taken that no document held | yes |
| `review` | found by a reader of a pull request | yes |
| `ci` | found by a check or a test somebody else wrote | yes |
| `walk` | found by the feature's walk | yes |
| `user` | reported by somebody using it | yes |

- **The deciding share** is `analysis` over every counted gap of that feature known when the
  verdicts are written. Two figures are published beside it and decide nothing: the same share
  without `research`, and the share of gaps with `found_by: analysis` whose change was an item
  rather than a line in one.
- **Defects are not gaps.** Code that does not do what a document says is a defect; it is recorded
  under RQ2 or RQ5 and not here.
- Fewer than ten counted gaps on a feature: the share is printed and the verdict is grey.
- The iOS stage is outside both features' counts.

**Control:** the reader that computes the share fails on a record with an empty field, an unknown
word or a gap counted twice; it is shown each of the three failing before the first share is
printed.

## RQ2 — the walk

The walk is the running application, not the tests: as the person at the computer and as the person
with the phone, every control pressed, every state of the feature's screens reached, one command
refused and one made while the backend is down. Recorded per walk: start and end, controls pressed
of controls drawn, states reached of states listed, the items it opened, and for each of them
whether a test could have named it, whether the sheet could have, and in one sentence why it did not.

A walk that was skipped, or one that reached fewer than all listed states without saying which and
why, is *not measured*.

## RQ3 — the edit loop

- **Unit:** wall-clock milliseconds from the command to its exit, by **one** clock outside both
  tools. The `time` that `viddikLoop` puts in its own answer starts inside its server, after its
  client's JVM has started; it is recorded beside, and never compared with the other arm.
- **A round** is two edits of the same kind to the same composable, each one new to Gradle: one is
  answered by `show`, the other by `viddikRecord --component … --force`. The order alternates by
  round. An arm that follows the other arm's compilation of the same edit would be measured without
  its compilation.
- **When:** every item that draws a screen makes one round at every tenth `show` of its ordinary
  work and completes them to five before it closes. The first round of an item is discarded: four
  are counted. Fewer than eight counted rounds in the study: not measured.
- **Estimator:** the medians decide the threshold; the paired per-round difference with its 95 %
  interval says whether they are distinguishable.
- **Ruler:** `show` against `show` and record against record, eight counted rounds each, before the
  first comparison.
- **Conditions in every raw file:** host, cores, load average at the start and the end, what else
  the machine was doing, the commit, the module's number of fixtures, whether the configuration
  cache was on, the versions of viddik and Gradle.
- Every `show` of ordinary work is recorded by its status and its own `time`, as context.
- Two hosts are two series. They are never pooled.

## RQ4 — the old picture

At the end of every item that drew a screen, each fixture the item touched is asked for once more
after the last edit, the loop's picture is copied away — the next question deletes it — and
`viddikRecord` draws the same fixture from the same sources. The two files are compared byte for
byte.

- **Positive control, once per item:** the picture from before a visible edit against the record
  after it. The comparison must report a difference.
- **Negative control, once per item:** two records of the same sources. If they differ, the renderer
  is not deterministic there, and that item's comparisons are void rather than the loop's fault.
- A difference is kept with both files and is written up; it is red whatever its cause turns out to
  be, unless the negative control failed.
- Fewer than ten comparisons without a difference: grey.

## RQ5 — the mutants

Recorded per item that changes a module with mutation testing: mutants, killed, timed out, survived
at the **first** `mutationTest`; of the survivors, how many cannot change the behaviour; tests added
because of one; defects in product code found that way, each with its sentence; wall time.

- **Positive control, once per module:** one assertion is removed on purpose and the run repeated;
  a mutant that was killed must survive. A module where none does has a run that cannot be believed.
- An item of a module without mutation testing records that, and is not a gap in the series.

## The ledger

One JSON file per item, per sheet and per walk, written before the change it describes is merged.

| Record | Fields |
|---|---|
| every one | `id`, `kind` (`item`, `sheet`, `walk`), `feature`, `date`, `commit`, `ledger_minutes`, `gaps` |
| a gap | `n`, `what`, `found_by`, `where` (the row, the pull request, the control pressed), `ended_as` (`decision`, `item`, `line`), `changed` (the item, rule, scenario, state or message; or `none`) |
| a sheet | rows per table, open cells per table, how each ended, minutes |
| an item, when it applies | `shows` by status, `rounds` (path of the raw file), `pictures_compared`, `pictures_differing`, `mutants`, `killed`, `timed_out`, `survived`, `equivalent`, `tests_added`, `defects_found`, `mutation_wall_seconds` |
| a walk | `minutes`, `controls_drawn`, `controls_pressed`, `states_listed`, `states_reached`, `opened`, and per opened item `test_could`, `sheet_could`, `why_not` |

A field that does not apply is `null` with its reason in `notes`; an absent field is an unfilled
ledger. An item opened because of a gap also carries `found_by` in its own front matter.

Raw output goes beside the ledger, one directory per item, in text files whose extension is not
`log`, because this repository ignores that one.

## Stop rules

| # | Fires when | Owned by | What happens |
|---|---|---|---|
| 1 | an item merged with its ledger unfilled | that item | it is *not measured*; nothing is reconstructed |
| 2 | two such items in a row | the second of them | the study ends for every question those items carried; what was counted before stands and is written up |
| 3 | the ledger took more than ten minutes on an item | that item | the rest of its fields are `null` with that reason; the budget is not extended |
| 4 | a ruler or a control of RQ3, RQ4 or RQ5 does not do what it must, and one item's work did not explain it | the item that ran it | that question is *not measured* |

## Predictions

- **H1** — the sheet of the first feature clears 40 % and that of the second does not reach the
  first's share: the second feature draws on a contract that already exists.
- **H2** — most of what the first walk finds lies between two items, not inside one.
- **H3** — the loop's median is between a third and a half of the record's: this module has more
  fixtures than viddik's small case and fewer than its large one.
- **H4** — no old picture.
- **H5** — the device registry's survivors sit on the edges of its two time limits.

## Believed and not yet checked

- The picture `show` leaves is byte-identical to `viddikRecord`'s on the machine used here. RQ4
  rests on it.
- `viddikLoop` works in `:ui` as this repository builds it. RQ3 and RQ4 rest on it.
- `mutationTest` runs in every module the remote's items touch except the window and the phone's
  app. RQ5's coverage rests on it.

## Threats to validity

- **One agent fills the sheet, the items and the ledger.** The definition of a gap and the rule that
  it must have changed something are what stands between that and a share of its own making.
- **The code had been read before the freeze.** Whoever fills the first sheet had read the brief,
  the socket, the registry's neighbours and the settings screen by the time this was written, and had
  noticed gaps without writing them down. Those written into the research amendment count as
  `research`; those that wait for the sheet count as `analysis`. A sheet filled cold could do worse.
- **No arm goes without the tools.** RQ1 is a share, not an effect; RQ2 and RQ5 are counts. RQ3 is
  the only comparison with a control in it.
- One project, one pair of features, built once, by the same hands that maintain two of the three
  tools.
- A gap nobody finds before the verdicts are written is in no count, so every share is an upper
  bound.
