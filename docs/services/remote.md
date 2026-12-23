---
id: remote
title: remote (the phone's app)
type: service
module: remote
tech_stack: [Kotlin Multiplatform, Compose Multiplatform, Android, Ktor client]
owner: unassigned
depends_on:
  - wire
publishes:
  - "an APK (target; where a person gets it is research Open question 6)"
---

# remote

> **Target. This module does not exist.** The document is drafted ahead of it, 2026-12-23, and may
> reach `main` only as this sentence stops being true. A service document has no `status` field, so
> no check says that for it.

## 1. Responsibility

The phone's app: the screens, the state behind them, the socket client and the pairing it keeps. It
is a client of `:wire` talking to a kachok that runs on a computer.

It has no engine, no sockets to peers and no torrent state of its own, and it depends on nothing in
this repository but `:wire`. `:engine` has one `jvm()` target on JDK 25 and `:ui`'s common code is
written against the engine's types, so neither can be on a phone (research
[D20](../research/research-architecture.md#d20-the-phones-app-is-its-own-module-and-depends-on-the-contract-alone)).

## 2. API contracts

None of its own. It speaks [control](control.md) §2's socket.

## 2a. Code anchors

What exists and it will be written against:

| File | What is there |
|---|---|
| `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` | the contract |
| `wire/build.gradle.kts` | one `jvm()` target today; gains `android` with this module and `ios` at its stage |
| `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/theme/` | the window's theme and fonts, which this module shares or restates (research Open question 10) |

## 3. How it is built

| Target | What for |
|---|---|
| `android` | the app |
| `jvm("desktop")` | viddik's fixtures at 390×844, and running the app on a desk |
| `ios` | its own stage |

The socket client is Ktor's (*hypothesis*: that it carries a snapshot a second for an hour on a
phone is not checked). The QR code is read by a platform scanner behind one `expect`; typing the code always
works, so a phone without a scanner is not shut out.

**The app has to ask for two things a loopback client never did** (research §1.7): a network security
configuration that permits cleartext, because the address is typed and cannot be named in advance;
and, if it targets API 37, the run-time permission `ACCESS_LOCAL_NETWORK`, without which a connection
to the computer times out as if the computer were off.

## 4. Dependencies

| Kind | Name | What for |
|---|---|---|
| Module | `wire` | the contract |
| Service | [control](control.md) | the backend it connects to, wherever that is hosted |

## 5. Configuration, and where the state lives

One pairing — the backend's address, port, name and instance id, this phone's device id and its token
— in the platform's protected storage. Nothing else is kept.
