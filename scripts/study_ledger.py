#!/usr/bin/env python3
"""Read the pipeline study's ledger, refuse a record that is not filled, and print its counts.

The study is docs/research/study-remote-pipeline.md and its fields are that text's table «The
ledger». A record with an empty field reads like a full one, and a gap written down twice or under a
word nobody defined moves a share without anybody noticing. So the three are refused before anything
is counted:

* **an unfilled field.** Every field of the record's kind is there. One that does not apply is
  `null` and `notes` says why under the same name; a missing key, an empty string and a `null`
  without its reason are all an unfilled ledger;
* **an unknown word.** `found_by`, `ended_as` and `kind` have closed lists;
* **a gap counted twice**: one number twice in a file, or one sentence twice in the ledger.

    study_ledger.py             check every record and print the counts
    study_ledger.py --control   prove that each refusal fires, on records made for it

`make check` runs both, the control first. **A share printed here is not a verdict**: the frozen text
takes it over the gaps known when the verdicts are written, and until then it only moves.

Standard library only.
"""

from __future__ import annotations

import argparse
import copy
import json
import re
import sys
from collections import Counter
from pathlib import Path

LEDGER = Path("docs/research/study-remote-pipeline/ledger")
FOUND_BY = ("brief", "research", "analysis", "implementation", "review", "ci", "walk", "user")
ENDED_AS = ("decision", "item", "line")
# RQ1 is about these two and no other; the iOS stage and the items around them are outside it.
STUDIED = ("feature-remote-pairing", "feature-remote-control")

EVERY = ("id", "kind", "feature", "date", "commit", "ledger_minutes", "gaps")
OF_KIND = {
    "sheet": ("rows", "open_cells", "answers", "minutes"),
    "item": ("shows", "rounds", "pictures_compared", "pictures_differing", "mutants", "killed", "timed_out",
             "survived", "equivalent", "tests_added", "defects_found", "mutation_wall_seconds"),
    "walk": ("minutes", "controls_drawn", "controls_pressed", "states_listed", "states_reached", "opened"),
}
OF_GAP = ("n", "what", "found_by", "where", "ended_as", "changed")
OF_OPENED = ("id", "test_could", "sheet_could", "why_not")
NEVER_NULL = ("id", "kind", "date", "commit", "gaps")


def empty(value: object) -> bool:
    return value is None or (isinstance(value, str) and not value.strip())


def unfilled(record: dict, fields: tuple[str, ...], where: str, notes: dict | None) -> list[str]:
    """What is missing. `notes` is None where a null has no reason that could excuse it."""
    errors = []
    for field in fields:
        if field not in record:
            errors.append(f"{where}: no `{field}`; a field that does not apply is null with its reason in notes")
        elif empty(record[field]):
            if record[field] is None and notes is not None and field not in NEVER_NULL:
                if empty(notes.get(field)):
                    errors.append(f"{where}: `{field}` is null and notes does not say why")
            else:
                errors.append(f"{where}: `{field}` is empty")
    return errors


def problems(records: dict[str, dict]) -> list[str]:
    """Everything wrong with the ledger, given as {file name without .json: record}."""
    errors: list[str] = []
    seen: dict[str, str] = {}
    for name, record in sorted(records.items()):
        notes = record.get("notes", {})
        if not isinstance(notes, dict):
            errors.append(f"{name}: notes is not a table of field and reason")
            notes = {}
        kind = record.get("kind")
        if kind not in OF_KIND:
            errors.append(f"{name}: kind {kind!r} is none of {', '.join(OF_KIND)}")
        errors += unfilled(record, EVERY + OF_KIND.get(kind, ()), name, notes)
        if str(record.get("id", "")).lower() != name:
            errors.append(f"{name}: the file is not named by its id, {record.get('id')!r}, in lower case")
        if not re.fullmatch(r"[0-9a-f]{40}", str(record.get("commit"))):
            errors.append(f"{name}: commit {record.get('commit')!r} is not a full commit id")
        numbers: set = set()
        for i, gap in enumerate(record.get("gaps") or [], 1):
            where = f"{name}, gap {gap.get('n', f'at place {i}')}"
            errors += unfilled(gap, OF_GAP, where, None)
            if gap.get("found_by") not in FOUND_BY:
                errors.append(f"{where}: found_by {gap.get('found_by')!r} is none of {', '.join(FOUND_BY)}")
            if gap.get("ended_as") not in ENDED_AS:
                errors.append(f"{where}: ended_as {gap.get('ended_as')!r} is none of {', '.join(ENDED_AS)}")
            if gap.get("n") in numbers:
                errors.append(f"{where}: counted twice, the number is already taken in this file")
            numbers.add(gap.get("n"))
            what = " ".join(str(gap.get("what", "")).lower().split())
            if what and what in seen:
                errors.append(f"{where}: counted twice, the same gap is {seen[what]}")
            seen.setdefault(what, where)
        for opened in (record.get("opened") or []) if kind == "walk" else []:
            errors += unfilled(opened, OF_OPENED, f"{name}, opened {opened.get('id')}", None)
    return errors


def changed_something(gap: dict) -> bool:
    return gap["changed"].strip().lower() != "none"


def share(part: int, whole: int) -> str:
    return f"{part} of {whole}, {100 * part / whole:.0f} %" if whole else "no gaps yet"


def counts(records: dict[str, dict]) -> list[str]:
    kinds = Counter(r["kind"] for r in records.values())
    lines = ["records: " + ", ".join(f"{kinds[k]} {k}" for k in OF_KIND)]
    for feature in STUDIED:
        gaps = [g for r in records.values() if r["feature"] == feature for g in r["gaps"]]
        if not gaps:
            lines.append(f"{feature}: no gaps yet")
            continue
        counted = [g for g in gaps if changed_something(g)]
        by = Counter(g["found_by"] for g in counted)
        lines.append(f"{feature}: {len(gaps)} gaps written down, {len(counted)} changed something: "
                     + ", ".join(f"{by[w]} {w}" for w in FOUND_BY if by[w]))
        deciding = len(counted) - by["brief"]
        lines.append(f"  so far, and not a verdict: the sheet named {share(by['analysis'], deciding)}; "
                     f"without research {share(by['analysis'], deciding - by['research'])}")
        as_item = sum(g["found_by"] == "analysis" and g["ended_as"] == "item" for g in counted)
        lines.append(f"  of the sheet's, became an item of its own: {share(as_item, by['analysis'])}")
    items = [r for r in records.values() if r["kind"] == "item"]
    # RQ4 counts the comparisons of items that drew a screen, which are the ones with `shows` of ordinary
    # work. B-195 compared three fixtures it had not touched, to check a belief, and is printed apart.
    for field in ("pictures_compared", "pictures_differing"):
        for drew in (True, False):
            known = [r[field] for r in items if isinstance(r[field], int) and (r["shows"] is not None) == drew]
            if known:
                lines.append(f"{field}: {sum(known)} over {len(known)} item(s)"
                             + ("" if drew else " that drew no screen, not counted for RQ4"))
    for field in ("mutants", "killed", "timed_out", "survived",
                  "equivalent", "tests_added"):
        known = [r[field] for r in items if isinstance(r[field], int)]
        if known:
            lines.append(f"{field}: {sum(known)} over {len(known)} item(s)")
    defects = [r["defects_found"] for r in items if isinstance(r["defects_found"], list)]
    if defects:
        lines.append(f"defects_found: {sum(map(len, defects))} over {len(defects)} item(s)")
    return lines


# --- the control ----------------------------------------------------------------------------------

def filled() -> dict[str, dict]:
    def gap(n: int, what: str) -> dict:
        return {"n": n, "what": what, "found_by": "analysis", "where": "O1", "ended_as": "line", "changed": "a rule"}

    base = {"feature": STUDIED[0], "date": "2026-01-01", "commit": "0" * 40, "ledger_minutes": 1}
    sheet = {**base, "id": "analysis-x", "kind": "sheet", "gaps": [gap(1, "one"), gap(2, "two")], "rows": {},
             "open_cells": {}, "answers": {}, "minutes": 1, "notes": {}}
    item = {**base, "id": "B-1", "kind": "item", "gaps": [], **{f: None for f in OF_KIND["item"]},
            "notes": {f: "nothing is drawn" for f in OF_KIND["item"]}}
    walk = {**base, "id": "walk-x", "kind": "walk", "gaps": [], **{f: 1 for f in OF_KIND["walk"]}, "notes": {},
            "opened": [{"id": "B-2", "test_could": False, "sheet_could": True, "why_not": "nobody asked"}]}
    return {"analysis-x": sheet, "b-1": item, "walk-x": walk}


def control() -> int:
    def change(edit):
        records = copy.deepcopy(filled())
        edit(records)
        return records

    def first_gap(**fields):
        return lambda r: r["analysis-x"]["gaps"][0].update(fields)

    # Each case names the words it must be refused with: one turned red by a neighbouring rule would
    # stay red with its own rule gone.
    cases = [
        ("a filled ledger", lambda r: None, None),
        ("an empty field", first_gap(where=" "), "`where` is empty"),
        ("an absent field", lambda r: r["b-1"].pop("mutants"), "no `mutants`"),
        ("a null without its reason", lambda r: r["b-1"]["notes"].pop("rounds"), "`rounds` is null and notes"),
        ("a null in a gap", first_gap(changed=None), "`changed` is empty"),
        ("a walk's finding without its sentence", lambda r: r["walk-x"]["opened"][0].pop("why_not"), "no `why_not`"),
        ("an unknown found_by", first_gap(found_by="luck"), "found_by 'luck' is none of"),
        ("an unknown ended_as", first_gap(ended_as="maybe"), "ended_as 'maybe' is none of"),
        ("an unknown kind", lambda r: r["b-1"].update(kind="chore"), "kind 'chore' is none of"),
        ("a gap counted twice, by its number", first_gap(n=2), "the number is already taken"),
        ("a gap counted twice, by its words", first_gap(what="  Two "), "the same gap is analysis-x"),
        ("a record under another name", lambda r: r["b-1"].update(id="B-9"), "is not named by its id"),
        ("a shortened commit", lambda r: r["b-1"].update(commit="abc1234"), "is not a full commit id"),
    ]
    wrong = 0
    for name, edit, expected in cases:
        found = problems(change(edit))
        ok = not found if expected is None else any(expected in e for e in found)
        wrong += not ok
        print(f"  {'ok  ' if ok else 'BAD '} {name}: {'passes' if expected is None else 'refused'}"
              + ("" if ok else f" was expected, got {found or 'a pass'}"))
    compared = filled()
    compared["b-1"].update(pictures_compared=3)
    compared["b-2"] = {**compared["b-1"], "id": "B-2", "shows": {"rendered": 4}, "pictures_compared": 5}
    printed = [line for line in counts(compared) if line.startswith("pictures_compared")]
    ok = len(printed) == 2 and printed[0] == "pictures_compared: 5 over 1 item(s)" and "not counted" in printed[1]
    wrong += not ok
    print(f"  {'ok  ' if ok else 'BAD '} pictures of an item that drew no screen: apart" + ("" if ok else f", got {printed}"))
    print(f"study_ledger: {len(cases) + 1 - wrong}/{len(cases) + 1} cases behave")
    return 1 if wrong else 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--ledger", type=Path, default=LEDGER, help=f"the directory of records (default: {LEDGER})")
    parser.add_argument("--control", action="store_true", help="prove that each refusal fires")
    args = parser.parse_args()
    if args.control:
        return control()
    files = sorted(args.ledger.glob("*.json"))
    if not files:
        print(f"study_ledger: no records in {args.ledger}; a check over nothing is not a pass", file=sys.stderr)
        return 1
    records, errors = {}, []
    for path in files:
        try:
            record = json.loads(path.read_text(encoding="utf-8"))
        except ValueError as e:
            errors.append(f"{path.stem}: not JSON: {e}")
            continue
        if isinstance(record, dict):
            records[path.stem] = record
        else:
            errors.append(f"{path.stem}: not a record")
    errors += problems(records)
    if errors:
        print("\n".join(errors), file=sys.stderr)
        print(f"study_ledger: {len(errors)} problem(s); nothing was counted", file=sys.stderr)
        return 1
    print("\n".join(counts(records)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
