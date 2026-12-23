---
id: screen-pairing
title: "Pairing"
type: client_screen
platform: [android, ios]
status: draft
entry:
  android: "the start destination when there is no pairing"
  ios: "the same, at its stage"
parent_feature: feature-remote-pairing
calls_api: []
---

# Screen: Pairing

> **Target.** Nothing here is built. The states are the brief's, word for word.

## 0. Code anchors

What exists and this starts from.

| What | File |
|---|---|
| The contract | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` |

## 1. Screen states

The artboard, the reference picture and the viddik fixture of a state are all
`Pairing_<State>`. Size: 390×844, a phone in portrait. No light variant is drawn.

- [ ] **Welcome:** what this app is in one sentence, where to find the code on the computer, "Scan the code", "Type it instead"
- [ ] **Manual:** an address field, a code field, Pair, a way back
- [ ] **Connecting:** the address being tried, a progress indicator, Cancel
- [ ] **Refused:** the backend's sentence verbatim, "Try again"
- [ ] **Unreachable:** the address that did not answer, that the phone and the computer must be on one network, "Try again"

What the analysis added to them, without a new state:

- `Manual`'s address takes `address` or `address:port`; without a port it is the default one
  (research, Open question 7). The code is read whatever its case and with or without the dash.
- `Unreachable` names three things to look at: the network, the switch on the computer, the
  computer's firewall. When the phone itself is not allowed onto the local network it says that
  instead, with the way to the system's settings: a socket cannot tell the two apart and the system
  can (research §1.7).
- `Refused` for a version says which of the two has to be updated.

## 2. What it says to the backend

`pair`, and `hello` straight after it. The messages are
[control](../services/control.md) §2.

## 3. Navigation

- "Scan the code" ──▶ the system's scanner, which is not an artboard ──▶ `Connecting`
- "Type it instead" ──▶ `Manual`
- Pair ──▶ `Connecting`
- `Connecting` ──▶ screen-torrents, `Refused` or `Unreachable`, the last after five seconds
- no scanner, no camera, or a code that is not kachok's ──▶ `Manual`, with a sentence saying which
- "Try again" ──▶ where it was tried from, with what was typed still there
- a page that stands in for screen-torrents until the next stage: the client's name, whether it is
  connected, how many torrents it has, "Forget this client". It has no artboard

## 4. Sample data

What the artboards and the fixtures show, so that the two can be compared. "Today" is 2026-12-23.

| Thing | Value |
|---|---|
| Backend | name `study-pc`, address `192.168.0.20`, port `6890` |
| Code | `K7Q2-M4XD` |
| What the QR code holds | `kachok://pair?host=192.168.0.20&port=6890&code=K7Q2M4XD` — a sample; the format is the implementer's |
| Refusal | "this code has expired; show a new one" |
