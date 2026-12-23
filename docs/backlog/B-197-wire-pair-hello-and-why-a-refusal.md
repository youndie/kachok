---
id: B-197
title: "`pair`, `hello`, a protocol version, and a refusal a program can read"
status: done
priority: P1
size: S
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-194]
---

# B-197 — `pair`, `hello`, a protocol version, and a refusal a program can read

`Protocol.kt` has no word for who is calling, because until now the caller was on this machine. And a
refusal is a request's name and a sentence: enough for a person, useless to a phone that has to go back
to pairing for one of them and stay where it is for another.

- **Two requests and two replies**: `pair` (the code, the device's name, the protocol version, and the
  device id it had, if any) answered by `paired` (device id, token, the backend's name and instance id);
  `hello` (device id, token, version) answered by `welcome` (name, version).
- **`pair` carries the version as well as `hello`.** Without it a phone spends the code, is listed, and
  is refused straight after.
- **`Reply.Refused` gains a reason**, a closed set with a value for what an older side does not know:
  the code expired, was used, is not the one shown; no longer paired; the version; not available to a
  remote; anything else. The sentence stays and stays the only thing shown. Rejected: matching on the
  sentence, which freezes its wording.
- A new field has a default, so that a client of the version before still reads every reply.

- AC: every new message goes to JSON and back unchanged, and a `Refused` without a reason, as today's
  backend sends it, still parses.
- AC: a version this side cannot speak is a `Refused` that says which of the two has to be updated.
- AC: a reason this side does not know parses as "anything else", with its sentence.
- AC: `:wire:mutationTest` leaves no survivor in the new code, or the pull request says why that one
  cannot change the behaviour.
- AC, for the study: `b-197.json` is in the ledger before this merges, with every field of the frozen table; the mutants' fields are filled.
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`, `wire/build.gradle.kts`

## What was built — 2026-12-23

- The four messages and `Refused.reason` are in `Protocol.kt`, the reasons in `Refusal.kt`, the version in
  `Version.kt`. The words a phone branches on are written out in the tests as JSON, because a name that changes on
  both sides at once passes a round trip.
- **What "a version this side cannot speak" is had no answer in any document.** It is a range: `Version.OLDEST` to
  `Version.CURRENT`, both 1 today. Older than that is "update the app", newer is "update the client". The number goes up
  when an older side can no longer be spoken to, and not when something is added.
- **What `serve`'s loopback socket answers to `pair` and `hello` had none either.** It refuses both in words:
  "this socket is for programs on this computer and pairs with nobody". Whoever reached it is already the person.
- A reason that is not known reads as `other` only because of a serializer of its own; the generated one refuses the
  whole reply, and the sentence with it.
- The mutants: 15 in `:wire` and 4 in `Backend.kt`, all killed at the first run. With one assertion taken out, the one mutant it
  held survived, which is `:wire`'s positive control (`docs/research/study-remote-pipeline/raw/b-197/`).
