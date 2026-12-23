---
id: B-195
title: "docs-bootstrap v0.5.0 and viddik 0.10.0, with the edit loop's rulers"
status: done
priority: P1
size: S
stage: remote-0-ground
---

# B-195 — docs-bootstrap v0.5.0 and viddik 0.10.0, with the edit loop's rulers

The study measures the tools as they were released on 2026-12-23, and this repository pins the ones
before: docs-bootstrap `v0.4.2` in the workflow, viddik `0.9.1.81` in the catalog. The sheet's text was
taken from v0.5.0 already; the checks were not.

- **Both at once, and before anything is drawn.** A golden recorded by one version and a loop of
  another would make the study's "same picture" question unanswerable.
- **The rulers are measured here**, on an existing fixture of the window: the loop against itself, the
  record against itself, eight counted rounds each. A ruler taken later would be taken by somebody who
  has seen the comparison.

- AC: `make check` passes with docs-bootstrap at v0.5.0 in every `uses:` line.
- AC: `viddik show "main - window"` answers `rendered` for `:ui`, and `viddikVerify` passes on the
  goldens as they are. If a golden has to be recorded again, the pull request says why.
- AC: the harness that times both commands by one outside clock is in the repository, and its raw files
  carry the conditions the frozen text lists.
- AC: two records of the same sources are byte-identical, and the picture from before a visible edit is
  reported as different. If the first fails, the study's fourth question is *not measured* and the
  record document says so.
- AC: the open pins in `docs/research/study-remote-pipeline-record.md` are filled.
- AC, for the study: `b-195.json` is in the ledger before this merges, with every field of the frozen table; `rounds` names the rulers' files.
- Anchors: `.github/workflows/check.yaml`, `gradle/libs.versions.toml`, `ui/build.gradle.kts`

## Findings — 2026-12-23

- **docs-bootstrap was at v0.5.0 already**: youndie/kachok#175 moved every active `uses:` line. The commented
  one, for a repository of documents alone, is left.
- **Six goldens are recorded again, and not because of viddik.** `main - empty`, `main - narrow` and four of
  `main - window…` failed `viddikVerify` on a clean `main` with 0.9.1.81, with the pixel counts they have under
  0.10.0: [B-184](B-184-the-toolbar-loses-re-announce-and-settings-is-a-gear.md) redrew the toolbar, and
  youndie/kachok#153 recorded the second kit's goldens only. Nothing in CI draws, so `make check` was red on the Mac
  and nowhere else. The other 25 match 0.10.0 without a pixel changed.
- **`viddikLoop` answers `rendered` and draws without this application's fonts.** Three fixtures of three
  differ from the record; it is not an old picture. What was seen, how far the cause was followed and what
  it does to the study's fourth question are in
  [the record](../research/study-remote-pipeline-record.md#the-loops-picture-is-not-the-records); how to use
  the loop meanwhile, in [ui](../services/ui.md).
- **Both rulers hold**, on the third attempt; [why the first two do not count](../research/study-remote-pipeline-record.md#the-rulers).
- The harness is `scripts/edit_loop.py`.
- **Fixed in viddik 0.10.1.87**, taken the same day: the same three fixtures are the record's, byte for byte
  ([the record](../research/study-remote-pipeline-record.md#the-loops-picture-is-not-the-records)). The rulers are
  0.10.0's and were not taken again.
