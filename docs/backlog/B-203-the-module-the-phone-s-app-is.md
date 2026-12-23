---
id: B-203
title: "The module `remote`: targets, theme, the socket's client, a fixture"
status: open
priority: P1
size: L
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-195, B-197]
---

# B-203 — The module `remote`: targets, theme, the socket's client, a fixture

There is no module a phone could run. `:engine` has one `jvm()` target on JDK 25, `:ui`'s common code is
written against the engine's types, and `:wire` has `jvm()` alone.

- **`remote` depends on `:wire` and on nothing else here** (research D20). Targets: `android`, and
  `jvm("desktop")` for viddik's fixtures and for running it on a desk. `:wire` gains `android` in this
  item and `ios` in [B-214](B-214-the-app-on-ios.md), by D7's rule that a target comes with what uses it.
- **What this item decides, and writes into the research:** the minimum Android version, from what
  Compose Multiplatform and the scanner ask for; the API level it targets, since from 37 on the local
  network needs a permission asked for at run time; the client engine of Ktor's WebSockets, which cannot
  be the one called Android; and the theme, shared or its own (Open question 10).
- **The socket's client is here and the screens are not.** It connects to several addresses and stays
  with the first that answers, gives up after five seconds, says `hello`, and drops a snapshot older than
  the newest *of that connection*: the count starts again when the backend does.
- Cleartext is permitted in the app's network security configuration for every address, because the one
  it needs is typed by a person. Said in the document, with what it means.
- CI builds it: an APK nobody builds is broken within a month. The build host has an Android SDK or gets
  one, and the pull request says which.

- AC: the app starts on an Android emulator and on a desk, and shows its name.
- AC: `:wire`'s tests pass on both of its targets.
- AC: against a socket in the tests: the first of several addresses that answers is used; an old
  snapshot is dropped, and one from a new connection is not, however low its number; a socket that closes
  is tried again.
- AC: refused by the backend, unanswered, and not permitted by the phone are three different results of
  the client, each shown by a test. A real backend a phone may reach does not exist before [B-199](B-199-the-listener-refuses-everything-unpaired.md), so the
  hour against one is [B-204](B-204-the-phone-is-paired.md)'s.
- AC: one fixture at 390×844 answers `rendered` in `viddikLoop`.
- AC: `docs/services/remote.md` describes what exists and loses its first paragraph.
- AC, for the study: `b-203.json` is in the ledger before this merges, with every field of the frozen table; if the module cannot have mutation testing, `notes` says so.
- Anchors: `settings.gradle.kts`, `wire/build.gradle.kts`, `ui/build.gradle.kts`,
  `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/theme/`, `.github/workflows/ci.yml`
