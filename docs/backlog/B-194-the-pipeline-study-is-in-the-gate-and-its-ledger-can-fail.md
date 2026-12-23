---
id: B-194
title: "The pipeline study's freeze is in the gate, and its ledger can fail"
status: done
priority: P1
size: S
stage: remote-0-ground
---

# B-194 — The pipeline study's freeze is in the gate, and its ledger can fail

The phone remote's work doubles as a study: what an analysis sheet, a feature's walk, viddik's edit
loop and surviving mutants are worth. Its questions, thresholds and stop rules are frozen in
`docs/research/study-remote-pipeline.md`, and the first sheet's record is in the ledger. Nothing
checks either: the freeze holds because somebody runs a script by hand, and a record with an empty
field reads like a full one.

- **The freeze goes into `make check`**, both lines of it, so that a threshold cannot move unseen. The
  script is copied from the `measurement-study` skill, because a gate may not depend on what is
  installed on one machine.
- **The history half needs the whole history**, and a merge that keeps the order of the commits. This
  repository squashes; a squash that puts the freeze and the first record into one commit makes the
  history check fail on `main` for good. The merge of the branch that carries both is where that is
  decided.
- **The reader is written before a share is printed**, as the frozen text asks: it refuses an empty
  field, an unknown `found_by` and a gap counted twice.
- Not here: the edit loop's harness and its rulers. They need viddik 0.10.0 and are [B-195](B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md)'s.

- AC: a changed byte below the frozen marker fails `make check`, and so does a record re-made to match
  it; both are shown failing once, in the pull request.
- AC: CI checks out the whole history, and the history check passes there.
- AC: the reader fails on each of its three bad records and then prints the first feature's counts.
- AC: `docs/templates/backlog-item.md` is docs-bootstrap v0.5.0's and carries the ledger line.
- AC: in one module that has mutation testing, an assertion removed on purpose turns a killed mutant
  into a survivor.
- Anchors: `Makefile`, `.github/workflows/check.yaml`, `docs/research/study-remote-pipeline-record.md`,
  `docs/templates/backlog-item.md`

## Iteration 1 — 2026-12-23

Done, on the branch: `scripts/brief_freeze.py`, the skill's script byte for byte;
`scripts/study_ledger.py`, the reader, whose `--control` refuses each of the three bad records and
which then prints the first feature's counts; and the mutation control in `:control`. With
`assertEquals("no limit", Rates.describe(0))` taken out of `RatesTest`, four mutants of `Rates.kt:44`
that were killed survive, and no other verdict moves (`docs/research/study-remote-pipeline/raw/b-194/`).

Not done: the lines in the `Makefile`, `fetch-depth: 0` in the workflow, the template and the record
document. The edit of the gate waits for the owner's permission.

## Iteration 2 — 2026-12-23

The owner allowed the edit of the gate, and it is in: four lines of `make gate`, `fetch-depth: 0` on the `check`
job, the frozen text without line-ending conversion in `.gitattributes`, and v0.5.0's item template with the
ledger's line.

- The gate was shown failing in a clone: on a moved threshold, on the same with its record re-made and both
  committed, and on each of three bad records (`docs/research/study-remote-pipeline/raw/b-194/gate-shown-failing.txt`).
- The reader now keeps apart the pictures of an item that drew no screen: [B-195](B-195-docs-bootstrap-0-5-0-and-viddik-0-10-0.md)
  compared three fixtures to check a belief, and they would have been counted for the fourth question.
