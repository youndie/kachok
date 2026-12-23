---
id: B-203
title: "The module `remote`: targets, theme, the socket's client, a fixture"
status: done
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

## What was built — 2026-12-23

Two modules, because AGP 9's application plugin refuses a multiplatform one: `:remote`, with the client, the theme and the
fixture, and `:remote-android`, with the activity and the manifest. `:wire` has its `android` target.
[remote](../services/remote.md) describes them; what was decided is in research D20.

- **The app was started** on Android 8.0 (API 26) and Android 17 (API 37.2), in emulators on a Mac, and on a desk. It
  shows its name on all three. On Android 8 the status bar's clock was black on the dark app: the default follows the
  phone's own light or dark, and the app is dark on both. It is said in the activity now. The API 37.2 image draws
  no bars at all, so there it was not seen.
- **An address that answers second was left connected.** Cancelling Ktor's client half-way through a handshake does not
  close the socket it is opening: the computer kept a phone it would never hear from. A test that counts the
  connections at the computer's end found it, before any mutant did. The losers are left to finish and are hung up on.
- **Five things had no answer in a document** and have one in [remote](../services/remote.md) §2: how long it waits before
  it tries again, which refusals end the trying, what a connection that goes silent is, what happens to an address that
  answers second, and what is done with a reply it cannot read.
- **The mutants of the first run**: 65, 13 survivors. Two of them were a setting of the encoder that changed nothing, and
  it is gone. Three asked for the two tests there are now. After them: 63 and eight, each with its reason in the pull
  request.
- **Every build of the repository now needs an Android SDK.** CI's `ubuntu-latest` has one. The `windows` job builds
  `:wire`, so it needs it too.
