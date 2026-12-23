---
id: B-200
title: "`kachok serve --remote` turns the listener on and prints how to pair"
status: open
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-199]
---

# B-200 — `kachok serve --remote` turns the listener on and prints how to pair

A machine that stays on has no window to show a code in. `serve` takes `--dir`, `--ws-port`, `--port`,
`--origin` and `--no-dht` and listens on loopback alone.

- **`--remote` adds the network listener beside the loopback one**, and the command prints every
  address, the code, how long it lives, and the QR code as text.
- The QR code is written by this project or by a library: decided here, by what it does to the run-time
  image's module list and size. [B-202](B-202-the-window-s-section-remote-control.md) draws one too: whichever of the two is first writes it, in
  `:control`. The terminal's own colours may be either way
  round, so the code is drawn with its light border.
- Listing, revoking and a second code are [B-218](B-218-kachok-remote-lists-revokes-and-shows-a-code.md); being the machine's one client is [B-217](B-217-serve-remote-is-the-machine-s-one-client.md).

- AC: with `--remote` the addresses, the code and the QR code are on the terminal, and a decoder reads
  the QR code from the text that was printed; without it the output is what it was.
- AC: a program that speaks `pair` and `hello` is let in with what was printed, from another address, and
  again after `serve` was restarted, on the same port.
- AC: refused: a taken port ends the command with exit code 1 and the system's sentence on stderr; a
  computer on no network says so. Unknown words after `--remote` are a usage error, exit code 2.
- AC: `scripts/verify_runtime_image.sh` passes with the module list as it was, or the pull request says
  what was added and what it weighs.
- AC: `docs/services/cli.md` §2 describes it without the word *target*.
- AC, for the study: `b-200.json` is in the ledger before this merges, with every field of the frozen table; the mutants' fields are filled.
- Anchors: `cli/src/main/kotlin/io/github/youndie/kachok/cli/Arguments.kt`, `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/Serve.kt`,
  `scripts/verify_runtime_image.sh`
