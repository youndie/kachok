---
id: B-205
title: "The walk through pairing, on the window, `serve` and a phone"
status: open
priority: P1
size: S
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-200, B-202, B-204, B-217, B-218]
---

# B-205 — The walk through pairing, on the window, `serve` and a phone

The feature is built by twelve items in five modules, and what lies between two of them is nobody's. The
next feature copies this one's mistakes, so it starts after this.

- **The running application and not the tests**, twice: as the person at the computer and as the person
  with the phone. Every control pressed, every one of the ten states reached, the page that stands in for
  the list included.
- **By the computer's address on the network.** `10.0.2.2` is the emulator's name for the computer's
  loopback, and a walk through it would not test the door (research Risk 10).
- One command refused, and one made while the backend is down.
- What it finds is filed and not fixed here, or the count is of what was convenient to fix.

- AC: the walk's record is in the ledger: start and end, controls pressed of controls drawn, states
  reached of ten, and for each item it opened whether a test or the sheet could have named it and why it
  did not.
- AC: these were done, in the window and in `serve --remote`: pair by scanning and by typing; a wrong
  code, a used one, one that ran out in view; revoke while connected; off and on; a restart of each side;
  a port that is taken; no network; the phone asleep for ten minutes with a second one connected; a
  second pairing of the same phone.
- AC: a window takes the engine from a running `serve --remote` with a phone on it, with its switch on
  and with it off, and what the phone showed is written down.
- AC: it says which address was used, which Android version, whether a real phone was in it or the
  emulator alone, and whether the scanner was tried with a camera.
- AC: whether a firewall got in the way is written down for each system it was run on, and Windows is
  either walked or named as not walked.
- AC: every finding is an item, with `found_by: walk`.
- AC: `feature-remote-pairing`, `screen-remote-settings` and `screen-pairing` are `active`, and each
  scenario names its test or is left as manual.
- Anchors: `docs/research/study-remote-pipeline.md`, `docs/services/control.md`
