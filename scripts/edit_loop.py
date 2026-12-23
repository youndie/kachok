#!/usr/bin/env python3
"""Time the edit loop, and ask whether its picture is ever an old one: RQ3 and RQ4 of the pipeline study.

docs/research/study-remote-pipeline.md says what is measured; this only does it. The rules it keeps:

* **one clock, outside both tools**: from the command to its exit. `viddikLoop` puts a `time` of its own
  in its answer, taken after its client's JVM has started; it is written beside and compared with nothing;
* **every timed command answers an edit of its own**, one Gradle has not seen, so that no arm is timed
  on sources another arm has compiled. The two commands of a round alternate which goes first;
* **the first round is thrown away**, and marked so in the raw file rather than left out of it.

    edit_loop.py show ITEM FIXTURE          a `show` of ordinary work, written down; says when a round is due
    edit_loop.py rounds ITEM FIXTURE EDIT   the loop against the record, one line per timed command
    edit_loop.py ruler ITEM FIXTURE EDIT    show against show, then record against record
    edit_loop.py pictures ITEM FIXTURE... EDIT
                                            the loop's picture against the record's, with both controls
    edit_loop.py report FILE...             medians, and the paired difference with its 95 % interval

EDIT is `--file F --find TEXT --replace TEXT`: TEXT stands once in F, and `{}` in the replacement becomes a
number never used before, e.g. `--find 'height(48.dp)' --replace 'height((48 + 0.{}).dp)'`. For
`pictures` it has to be one that can be seen.

`--module remote` asks the phone's fixtures; without it, the window's.

The file is edited in place, because the loop draws the checkout it lives in, and `viddikRecord` writes
over the golden. Both are put back, whatever happens; if somebody else changed the file meanwhile, it is
left alone and said so. A difference is kept as both pictures. Raw files go to docs/research/study-remote-pipeline/raw/ITEM/.

On the machine that records the goldens only. Standard library only.
"""

from __future__ import annotations

import argparse
import datetime
import json
import math
import os
import platform
import re
import statistics
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RAW = ROOT / "docs/research/study-remote-pipeline/raw"
# The module whose fixtures are asked for; `--module` names another before anything reads these three.
MODULE = "ui"
LOOP = ROOT / MODULE / "build/viddik/loop"
SNAPSHOTS = ROOT / MODULE / "src/desktopTest/snapshots"
ROUND_EVERY = 10
# A round starts only when others leave half the machine free. The bound was set on 2026-12-23, after a ruler
# taken beside another repository's tests put two identical commands seconds apart, and before the next one.
QUIET, PATIENCE = 0.5, 1800
# Student's t, two-sided 95 %, by degrees of freedom; past the table the normal value is close enough.
T95 = [0, 12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228, 2.201, 2.179, 2.160, 2.145,
       2.131, 2.120, 2.110, 2.101, 2.093, 2.086]


def out(*command: str) -> str:
    return subprocess.run(command, cwd=ROOT, capture_output=True, text=True).stdout.strip()


def golden(fixture: str) -> Path:
    path = SNAPSHOTS / (fixture.replace(" - ", "_") + ".png")
    if not path.is_file():
        sys.exit(f"{path} is not there: name the fixture in full, as `viddik list` prints it")
    return path


def goldens() -> dict[Path, bytes]:
    """All of them: `--component` is a substring, and `main - window` records the six `main - window-…` too."""
    return {path: path.read_bytes() for path in SNAPSHOTS.glob("*.png")}


def put_back(kept: dict[Path, bytes]) -> None:
    for path, data in kept.items():
        if path.read_bytes() != data:
            path.write_bytes(data)


def alone(fixture: str) -> None:
    """The loop draws one fixture; timed against a record that draws seven, it would win by six pictures."""
    name = golden(fixture).name.removesuffix(".png")
    others = [p.name for p in SNAPSHOTS.glob("*.png") if name in p.name and p.name != f"{name}.png"]
    if others:
        sys.exit(f"--component {fixture!r} would record {', '.join(sorted(others))} as well; time another fixture")


def busy() -> list[str]:
    """What else runs: the names of the processes above a tenth of a core, and nothing else of theirs."""
    rows = [line.split(None, 1) for line in out("ps", "-Ao", "pcpu=,comm=").splitlines()]
    named = [(float(cpu.replace(",", ".")), Path(comm).name) for cpu, comm in rows]
    return [f"{name} {cpu:.0f}%" for cpu, name in sorted(named, reverse=True)[:6] if cpu >= 10]


def quiet() -> float:
    """Waits until the last seconds were quiet, and says how busy they were, as a share of all cores.

    Not the load average: it remembers our own last command for a minute, and a round would wait for itself.
    """
    until = time.monotonic() + PATIENCE
    while True:
        idle = re.findall(r"([\d.]+)% idle", out("top", "-l", "2", "-s", "3", "-n", "0"))
        used = round(1 - float(idle[-1]) / 100, 2)
        if used <= QUIET:
            return used
        if time.monotonic() > until:
            raise RuntimeError(f"the machine is {used:.0%} busy and has been for {PATIENCE // 60} minutes")
        time.sleep(10)


def conditions(fixture: str) -> dict:
    catalog = (ROOT / "gradle/libs.versions.toml").read_text()
    wrapper = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text()
    return {
        "date": datetime.datetime.now().astimezone().isoformat(timespec="seconds"),
        "host": out("sysctl", "-n", "machdep.cpu.brand_string") or platform.processor(),
        "os": platform.platform(terse=True), "cores": os.cpu_count(), "commit": out("git", "rev-parse", "HEAD"),
        "uncommitted": out("git", "diff", "--name-only", "HEAD").splitlines(),
        "fixtures": len(list(SNAPSHOTS.glob("*.png"))), "fixture": fixture,
        "configuration_cache": "org.gradle.configuration-cache=true" in (ROOT / "gradle.properties").read_text(),
        "viddik": re.search(r'^viddik = "(.+)"', catalog, re.M).group(1),
        "gradle": re.search(r"gradle-([\d.]+)-", wrapper).group(1),
    }


class Edit:
    """One place in one file, changed again and again and put back."""

    def __init__(self, args: argparse.Namespace):
        self.path = (ROOT / args.file).resolve()
        self.find, self.replace = args.find, args.replace
        self.before = self.last = self.path.read_bytes()
        if self.before.decode().count(self.find) != 1:
            sys.exit(f"{self.find!r} does not stand exactly once in {args.file}")
        if "{}" not in self.replace:
            sys.exit("the replacement has no {}: the second edit would be one Gradle has seen")
        self.number = time.time_ns() // 1_000_000

    def _write(self, data: bytes) -> None:
        if self.path.read_bytes() != self.last:
            raise RuntimeError(f"{self.path} was changed by somebody else; it is left as it is")
        self.path.write_bytes(data)
        self.last = data

    def next(self) -> None:
        self.number += 1
        text = self.before.decode().replace(self.find, self.replace.replace("{}", str(self.number)))
        self._write(text.encode())

    def back(self) -> None:
        self._write(self.before)


def run(command: list[str]) -> tuple[float, subprocess.CompletedProcess]:
    start = time.perf_counter()
    done = subprocess.run(command, cwd=ROOT, capture_output=True, text=True)
    return (time.perf_counter() - start) * 1000, done


def show(fixture: str) -> dict:
    ms, done = run([str(LOOP / "viddik"), "show", fixture, "--json"])
    try:
        answer = json.loads(done.stdout)
    except ValueError:
        sys.exit(f"the loop did not answer: {done.stdout}{done.stderr}\nstart it: ./gradlew :{MODULE}:viddikLoop")
    return {"ms": round(ms), "status": answer["status"], "own_ms": answer.get("totalMillis"), "png": answer.get("png")}


def record(fixture: str) -> dict:
    ms, done = run(["./gradlew", "--quiet", "--console=plain", f":{MODULE}:viddikRecord", "--component", fixture,
                    "--force"])
    if done.returncode:
        raise RuntimeError(f"viddikRecord failed:\n{done.stdout[-2000:]}{done.stderr[-2000:]}")
    return {"ms": round(ms), "status": "recorded"}


ARMS = {"show": show, "record": record}


def timed(item: str, name: str, fixture: str, edit: Edit, pairs: list[tuple[str, str]], rounds: int) -> Path:
    alone(fixture)
    path = RAW / item / f"{name}.jsonl"
    path.parent.mkdir(parents=True, exist_ok=True)
    kept = goldens()
    # Rounds of one item are made on different days, one at a time: the count goes on from the file, or
    # each of them would be a first round and none would count.
    earlier = [json.loads(line) for line in path.read_text().splitlines()] if path.is_file() else []
    with path.open("a", encoding="utf-8") as raw:
        def write(row: dict) -> None:
            raw.write(json.dumps(row, ensure_ascii=False) + "\n")
            raw.flush()
        write({"run": name, **conditions(fixture), "edit": f"{edit.path.relative_to(ROOT)}: {edit.replace}",
               "load": os.getloadavg(), "busy": busy()})
        try:
            for pair in pairs:
                done = {row["round"] for row in earlier if row.get("pair") == " / ".join(pair)}
                for n in range(len(done), len(done) + rounds):
                    used = quiet()
                    # The side of a pair is its place in the comparison; the order is who went first.
                    for place, side in enumerate((0, 1) if n % 2 == 0 else (1, 0)):
                        edit.next()
                        answer = ARMS[pair[side]](fixture)
                        if answer["status"] not in ("rendered", "recorded"):
                            raise RuntimeError(f"no picture, so nothing was timed: {answer}")
                        answer.pop("png", None)
                        write({"pair": " / ".join(pair), "round": n, "counted": n > 0, "side": side, "order": place,
                               "arm": pair[side], **answer, "used_before": used, "load": round(os.getloadavg()[0], 1)})
        finally:
            edit.back()
            put_back(kept)
            write({"end": datetime.datetime.now().astimezone().isoformat(timespec="seconds"),
                   "load": os.getloadavg(), "busy": busy()})
    return path


def report(paths: list[Path]) -> None:
    rounds: dict[str, dict] = {}
    for path in paths:
        for i, line in enumerate(path.read_text().splitlines()):
            row = json.loads(line)
            if "commit" in row:
                run_id = f"{path}:{i}"
            if row.get("counted"):
                rounds.setdefault(row["pair"], {}).setdefault((run_id, row["round"]), {})[row["side"]] = row["ms"]
    for pair, by_round in rounds.items():
        whole = [r for r in by_round.values() if len(r) == 2]
        if len(whole) < 2:
            print(f"{pair}: {len(whole)} whole round(s), too few for an interval")
            continue
        first, second = ([r[side] for r in whole] for side in (0, 1))
        gaps = [b - a for a, b in zip(first, second)]
        df = len(gaps) - 1
        half = (T95[df] if df < len(T95) else 1.96) * statistics.stdev(gaps) / math.sqrt(len(gaps))
        mean = statistics.mean(gaps)
        print(f"{pair}: {len(whole)} rounds, medians {statistics.median(first):.0f} and {statistics.median(second):.0f} ms"
              f" (ratio {statistics.median(first) / statistics.median(second):.2f}); second minus first "
              f"{mean:+.0f} ms, 95 % from {mean - half:+.0f} to {mean + half:+.0f}")


def pictures(item: str, fixtures: list[str], edit: Edit) -> int:
    kept = goldens()
    raw_dir = RAW / item
    raw_dir.mkdir(parents=True, exist_ok=True)
    rows = []

    def compare(what: str, fixture: str, a: bytes, b: bytes, expected: bool) -> None:
        rows.append({"what": what, "fixture": fixture, "same": a == b, "expected": expected})

    try:
        for f in fixtures:
            drawn = show(f)
            if drawn["status"] != "rendered":
                raise RuntimeError(f"no picture to compare: {drawn}")
            loop = Path(drawn["png"]).read_bytes()
            record(f)
            recorded = golden(f).read_bytes()
            compare("the loop's picture against the record's", f, loop, recorded, True)
            if loop != recorded:
                (raw_dir / f"{golden(f).stem}-loop.png").write_bytes(loop)
                (raw_dir / f"{golden(f).stem}-record.png").write_bytes(recorded)
            if f == fixtures[0]:
                record(f)
                compare("negative control: two records of the same sources", f, recorded, golden(f).read_bytes(), True)
                edit.next()
                record(f)
                compare("positive control: the picture before an edit against the record after it", f, recorded,
                        golden(f).read_bytes(), False)
                edit.back()
    finally:
        if edit.last != edit.before:
            edit.back()
        put_back(kept)
    path = raw_dir / "pictures.jsonl"
    with path.open("a", encoding="utf-8") as raw:
        for row in [conditions(fixtures[0]), *rows]:
            raw.write(json.dumps(row, ensure_ascii=False) + "\n")
    for row in rows:
        print(f"{'ok ' if row['same'] == row['expected'] else 'BAD'} {row['fixture']}: {row['what']}: "
              f"{'the same bytes' if row['same'] else 'different'}")
    return int(any(row["same"] != row["expected"] for row in rows))


def ordinary(item: str, fixture: str) -> int:
    answer = show(fixture)
    path = RAW / item / "shows.jsonl"
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("a", encoding="utf-8") as raw:
        raw.write(json.dumps({"fixture": fixture, **{k: v for k, v in answer.items() if k != "png"}}) + "\n")
    count = len(path.read_text().splitlines())
    print(f"{answer['status']}  {answer.get('png') or (LOOP / 'out/answer.json')}  show {count}")
    if count % ROUND_EVERY == 0:
        print("a round is due: edit_loop.py rounds --rounds 1")
    return 0 if answer["status"] == "rendered" else 1


def use(module: str) -> None:
    global MODULE, LOOP, SNAPSHOTS
    MODULE, LOOP, SNAPSHOTS = module, ROOT / module / "build/viddik/loop", ROOT / module / "src/desktopTest/snapshots"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("mode", choices=("show", "rounds", "ruler", "pictures", "report"))
    parser.add_argument("names", nargs="+", metavar="ITEM FIXTURE | FILE")
    parser.add_argument("--file")
    parser.add_argument("--find")
    parser.add_argument("--replace")
    parser.add_argument("--rounds", type=int, default=9, help="the first is thrown away (default: 9, eight counted)")
    parser.add_argument("--module", default=MODULE, choices=("ui", "remote"), help="whose fixtures (default: ui)")
    args = parser.parse_args()
    use(args.module)
    if args.mode == "report":
        report([Path(n) for n in args.names])
        return 0
    item, fixtures = args.names[0], args.names[1:]
    if not fixtures:
        parser.error("name the item and the fixture")
    if args.mode == "show":
        return ordinary(item, fixtures[0])
    if not (args.file and args.find and args.replace):
        parser.error("--file, --find and --replace say what the edit is")
    edit = Edit(args)
    if args.mode == "pictures":
        return pictures(item, fixtures, edit)
    pairs = [("show", "record")] if args.mode == "rounds" else [("show", "show"), ("record", "record")]
    report([timed(item, args.mode, fixtures[0], edit, pairs, args.rounds)])
    return 0


if __name__ == "__main__":
    sys.exit(main())
