# docs — kachok

A BitTorrent client in Kotlin: a multiplatform engine whose hot path is socket → direct buffer →
disk, and a headless JDK 25 client on top of it (phase 1). The documentation is layered; links run
top to bottom.

```
[ Research (why the architecture is what it is) ]
                     │
[ Feature (business + BDD) ]
                     │
                     ▼
           [ Service / module (ownership, how it is built, quirks) ]
```

| Layer | Directory | Answers | Source of truth |
|---|---|---|---|
| Research | `research/` | *why* it is built this way; what is verified, what is a hypothesis | the JDK, the artefacts and the specifications each fact names |
| Feature | `features/` | *what* the client does; BDD scenarios as acceptance criteria | this repository |
| Service | `services/` | what each Gradle module owns, how it is built, its quirks | this repository |
| Screen | `screens/` | one screen's states, what each press does, the pictures it was drawn from | this repository |

`screens/` began with the phone remote's first one
([B-202](backlog/B-202-the-window-s-section-remote-control.md)); the window's older screens are described in
[feature-ui](features/feature-ui.md) and [ui](services/ui.md). There is no `api/` layer, because the client exposes no
HTTP API. A missing directory is a valid answer; a renamed one is not — the checkers look for these names.

**Backlog** — [backlog.md](../backlog.md): the index and the decisions; the items themselves are
one file each in [`backlog/`](backlog/), cited as
[B-06](backlog/B-06-peer-wire-codec.md).

## The two rules

> **`main` describes what exists. An open pull request describes what will be.**

A feature document for behaviour that is not built is `status: draft` and lives in an open branch;
`feat/phase-1-feature-docs` holds the four that describe work still to come. A document arrives
here when its behaviour does, carrying an `**Automated:**` line under every scenario a test now
covers, and a scenario whose code is genuinely later is labelled *target* beside the backlog item
that will build it. Nothing on `main` claims the client downloads anything until it does.

> **What was verified is separated from what was assumed, explicitly.**

Every fact in the research names where it was read — a JDK class file, a JEP, a Maven metadata
listing, a BEP section, a build log. Anything else is labelled a hypothesis with the backlog item
that settles it.

## Conventions

- **`id`** in the frontmatter is unique and equals the filename.
- Cross-layer links are ids in the frontmatter and ordinary markdown links in the body.
- One document, one entity. A feature touching both modules is **one** file with two entries in
  `involved_services`.
- BDD scenarios quote the protocol: message ids, byte layouts and limits come from the BEP texts
  cited in the research, and once code exists, from the code.
- **The primary consumer is a coding agent.** Every document carries code anchors — paths into
  the module, the key file, the target directory — so that a reader reaches the code in one hop.
  Do not duplicate what lives in code (flag lists, config fields); give the path.
- Language: English, in documents and in code. Identifiers, flags and BEP terms verbatim.

## Templates

`templates/` holds a copy of the document templates, so the format travels with the repository.
Sections marked `<!-- optional -->` can be deleted.

## Checks

```bash
pip install pyyaml
make check                                   # the gate: exactly what CI runs
make report                                  # BDD coverage (read by a person), code anchors (blocking)
make fix                                     # regenerate the backlog index, append missing map lines
```

The checks are [docs-bootstrap](https://github.com/youndie/docs-bootstrap)'s, at the version
`.github/workflows/check.yaml` pins, fetched into `.docs-bootstrap/` by the first run; the checks of
this repository's own run under the Makefile's `gate`.

`code_anchors.py` is a gate (`ANCHORS_ARGS ?= --check` in the Makefile): a path in `docs/` that
resolves to nothing fails `make check`. A path outside this repository is written as an address -
`<artefact>!/<path>` for a file inside the JDK or a dependency, `youndie/<repo>@<commit>!/<path>`
for another repository (docs-bootstrap SPEC §4.1) - and a build output is named without a path, so
a document that names code not written yet has to say so in words rather than with a path.

## Mutation testing

`engine`, `wire`, `control`, `swarm` and `cli` apply sborka's `io.github.youndie.sborka.mutation`
convention, which brings in [kaputt](https://github.com/youndie/kaputt) and pins its version. The desktop
UI does not apply it. Nothing is instrumented until `mutationTest` is named on the command line.
Then only the lines changed since `origin/main` get mutants, and each mutant runs only the tests
that reach it:

```bash
./gradlew :engine:mutationTest                                    # lines changed since origin/main
./gradlew :engine:mutationTest -Pmutation.since=<sha>~1           # replay a fix
./gradlew :engine:mutationTest -Pmutation.tests=PiecePickerTest   # only these test classes
```

The report is `<module>/build/reports/mutation-test/`. A survivor is a test that is missing, or a
mutant that cannot change the behaviour; the first run's survivors are listed in
[B-193](backlog/B-193-the-fixes-edges-that-no-test-pins.md). `FileSetTest` fails on macOS with or
without kaputt (APFS allocates the fresh file), so on a Mac leave it out with `-Pmutation.tests`.

**Name the files in a module whose tests run the engine** (kaputt 0.1.0.25). Naming `mutationTest`
instruments `:engine` too, and its coverage tables are named after a file up to its first dot:
`Crypto.kt` and `Crypto.jvm.kt` share one, `Crypto_jvmKt` fails to load, and every test that dials a peer
fails the baseline. `-Pmutation.target` with globs keeps the engine out:

```bash
./gradlew :control:mutationTest '-Pmutation.target=*Backend*,*WebSocket*'
```

## The edit loop, timed

`scripts/edit_loop.py` is the harness of the [pipeline study](research/study-remote-pipeline.md)'s third
and fourth questions: `viddikLoop` against `viddikRecord`, by one clock outside both, and the two pictures
byte for byte. An item that draws a screen looks at its fixtures through it:

```bash
scripts/edit_loop.py show b-202 "<fixture>"      # writes the answer down, says when a round is due
scripts/edit_loop.py rounds b-202 "<fixture>" --rounds 1 --file F --find TEXT --replace 'TEXT{}'
scripts/edit_loop.py pictures b-202 "<fixture>" --file F --find TEXT --replace 'TEXT{}'
scripts/edit_loop.py report docs/research/study-remote-pipeline/raw/b-202/rounds.jsonl
```

`--module remote` asks for the phone's fixtures instead of the window's. It edits the file in place and puts it back, the goldens too. On the Mac only. A round waits until half
the machine is free, because beside another repository's tests two identical commands were seconds apart.

## Coverage map

The list below is **checked** against the files on disk: a document missing here, or an entry with
no file behind it, fails `coverage_map.py`. The grouping and the descriptions are written by a
person — the machine only guards the membership.

### Research (3)

- [x] [research-architecture](research/research-architecture.md) — what JDK 25 actually ships, the AOT cache measured, the protocol from the BEPs, twenty-three decisions and where they depart from their two briefs
- [x] [study-remote-pipeline](research/study-remote-pipeline.md) — a pre-registration, frozen: what an analysis sheet, a feature's walk, viddik's edit loop and surviving mutants are worth on the phone remote
- [x] [study-remote-pipeline-record](research/study-remote-pipeline-record.md) — that study's freeze record, what it changed against its draft, its pins and its amendments

### Features (7)

Getting a torrent in:
- [x] [feature-metainfo](features/feature-metainfo.md) — bencode, `.torrent` and magnet parsing, the info hash over the original bytes; one scenario still target, in M8

Doing the thing:
- [x] [feature-download](features/feature-download.md) — the download itself: which piece is asked of which peer, what is verified before it is written, what is offered back to the swarm, and the two scenarios this stand cannot tick

Surviving:
- [x] [feature-resume](features/feature-resume.md) — a record that vouches only for hashed pieces, the start-up check that needs no record, and the clean stop on a signal

Watching it happen:
- [x] [feature-ui](features/feature-ui.md) — the desktop window on the design's screens, built on one rule: it may not say more than the engine knows
- [x] [feature-remote-pairing](features/feature-remote-pairing.md) — how a phone is let in by a code and shut out again, in the window and in `serve --remote`; what is left to a walk is named in its scenarios
- [x] [feature-remote-control](features/feature-remote-control.md) — a paired phone shows the computer's list, pauses, resumes and removes; a torrent's page, adding and the limits are still items
- [x] [feature-remote-web](features/feature-remote-web.md) — the same list as a page, served by the window at its own address and let in by a link with a code; what differs from the app

### Screens / flows (6)

- [x] [screen-pairing](screens/screen-pairing.md) — the phone is let in: scanning, typing, and what is said when it is refused or nobody answers
- [x] [screen-remote-settings](screens/screen-remote-settings.md) — the section REMOTE CONTROL of the window's settings: who may connect, the code while it can be seen, who is in and how to throw one out
- [x] [screen-torrents](screens/screen-torrents.md) — the list on the phone: a row's states in words, the sheet and the questions over it, and what it says when it is not of now
- [x] [screen-torrent-details](screens/screen-torrent-details.md) — one torrent on the phone: its files, peers and trackers, its error, and that it was removed
- [x] [screen-add-torrent](screens/screen-add-torrent.md) — adding a magnet link or a `.torrent` from the phone, what is wrong with one, and what the computer says to it
- [x] [screen-remote-client](screens/screen-remote-client.md) — the computer on the phone: its three limits, how one is typed and set, and forgetting it

### Services (5/5)

- [x] [engine](services/engine.md) — the multiplatform engine: one dispatcher on virtual threads, a pool of 16 KiB direct buffers, one writer; today three value classes and the layout the backlog builds
- [x] [cli](services/cli.md) — the headless client: argument parsing, the JVM flags, the phase-1 distribution; today a skeleton that exits with code 2
- [x] [ui](services/ui.md) — the phase-2 desktop window on the same engine: the design's nine columns, seven states and four bars, with goldens compared against the design itself
- [x] [control](services/control.md) — the ways in that are not a window: the single-instance lock, and the MCP server an agent drives over it from whichever process is holding the engine
- [x] [remote](services/remote.md) — the phone's app: its client of the `:wire` socket, what it does with a pairing and where it keeps it, what Android and Play services are asked for, and why it is two Gradle modules
