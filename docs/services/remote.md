---
id: remote
title: remote (the phone's app)
type: service
module: remote
tech_stack: [Kotlin 2.5 Multiplatform, Compose Multiplatform 1.13, Material 3, Ktor client 3.6, Android, viddik 0.10]
owner: unassigned
depends_on:
  - wire
publishes:
  - "nothing yet: CI builds the APK and keeps none; where a person gets one is research Open question 6"
---

# remote

## 1. Responsibility

The phone's app: the screens, the state behind them and the socket's client. It talks to a kachok that runs
on a computer.

**Today it opens on its own name and connects to nothing.** The client is written and tested; the
screens that ask it for something wait for their design
([B-204](../backlog/B-204-the-phone-is-paired.md)).

It has no engine, no sockets to peers and no torrent state of its own, and it depends on nothing in this
repository but `:wire`: `:engine` runs on JDK 25 and `:ui`'s common code is written against the engine's types,
so neither can be on a phone (research
[D20](../research/research-architecture.md#d20-the-phones-app-is-its-own-module-and-depends-on-the-contract-alone)).

**It is two Gradle modules.** Since AGP 9 the plugin that makes an APK refuses a multiplatform module, so
`:remote-android` is an activity, a manifest and what the manifest names, and everything else is `:remote`.

## 2. API contracts

None of its own. It speaks [control](control.md) §2's socket, with the words of `:wire`.

### What the client says about its computer

`BackendClient.connection(pairing)` is a flow. While it is collected the phone is connected or trying to be;
when it is not, the socket is closed.

| State | When |
|---|---|
| `Connecting` | at first, and after a connection that was one has ended |
| `Connected(name, snapshot)` | let in; `snapshot` is null until the first one comes |
| `Unanswered` | nobody took the connection, or somebody did and said nothing in five seconds, or hung up |
| `Refused(reason, why)` | it answered and did not let this phone in; `why` is its sentence, for the person |
| `NotPermitted` | this phone does not let the app reach the local network, so nobody was asked |

- **All the addresses are asked at once and the first that answers is used.** A second one that answers is hung
  up on. One that is cancelled half-way is not hung up on by Ktor's client: it stayed open at the computer's
  end, which is why the others are left to finish.
- **A snapshot older than the newest one of the same connection is dropped.** The count starts again with
  each backend, so a computer that was restarted is not compared with what it said before.
- **It is tried again** after one second, then two, four, eight and at most fifteen; after a connection that was
  one, after one again. Two refusals end it, because asking again is the same question: `notPaired` and
  `version`.
- **Ten seconds without a frame are the end of a connection** that should bring one every second. A phone that
  left the house is told nothing by its own network.
- A reply it cannot read is skipped, as a client of an older version has to.

## 2a. Code anchors

| File | What is there |
|---|---|
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteApp.kt` | the app |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/net/BackendClient.kt` | the socket's client |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/net/Connection.kt` | the pairing, the states above, and whether the local network is permitted |
| `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/net/AndroidLocalNetwork.kt` | that question, asked of Android |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/theme/RemoteTheme.kt` | the design's colours, shapes and headline face |
| `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/` | the client against a socket on this machine, the theme against the design's document, and the fixtures |
| `remote-android/src/main/` | the activity, the manifest, the network security configuration |

## 3. How it is built

| Target | What for |
|---|---|
| `android` | the app |
| `jvm("desktop")` | viddik's fixtures at 390×844, the client's tests, and running the app on a desk |

iOS is its own stage ([B-214](../backlog/B-214-the-app-on-ios.md)).

- **Android 8 (API 26) and later.** Compose asks for 24. The design's faces are variable fonts and Android
  applies a font's variations from 26 on, so below it every weight would be the same one.
- **It targets API 37**, so the app may not open a connection in the local network until a person permits it
  (`ACCESS_LOCAL_NETWORK`). It is in the manifest and nothing asks for it yet: the app connects to nothing yet.
- **Unencrypted connections are permitted to every address**, in `network_security_config.xml`. The one that is
  needed is typed by a person or read from a code and cannot be named in advance. What it means: Android
  will not stop this app from talking in the clear to anybody. The app has one place that opens a connection,
  and at home that connection is not encrypted (research
  [D18](../research/research-architecture.md#d18-a-phone-is-let-in-by-a-code-shown-on-the-computer-and-keeps-a-token-of-its-own)).
- **No backup**: a pairing's token would be in it.
- **Ktor's OkHttp engine**, on the phone and on the desk, so that what the tests talk through is what the phone
  does. Ktor's Android engine has no WebSockets, and CIO would be a second TCP and TLS client beside the one
  Android's own libraries bring.
- **Every build of this repository now needs an Android SDK**: `ANDROID_HOME`, or `sdk.dir` in
  `local.properties`. The plugin fetches the platform and the build tools it asks for when the SDK's licences
  are accepted.

```bash
./gradlew :remote-android:assembleDebug     # remote-android/build/outputs/apk/debug/
./gradlew :remote:run                       # on a desk
LOCAL=1 ./gradlew :remote:viddikLoop        # the fixtures, as in ui.md
```

CI's `./gradlew build` makes the APK, in both of its variants, on every pull request.

## 4. Dependencies

| Kind | Name | What for |
|---|---|---|
| Module | `wire` | the contract |
| Service | [control](control.md) | the backend it connects to, wherever that is hosted |
| Library | Ktor client 3.6.0, OkHttp | the WebSocket |
| Library | Compose Multiplatform 1.13.0, Material 3 | the screens |
| Library | viddik 0.10.1.87 (reposilite snapshots) | the fixtures |

## 5. Configuration, and where the state lives

Nothing is kept yet. The pairing is [B-204](../backlog/B-204-the-phone-is-paired.md)'s.

## 6. Quirks

- **`androidResources` is off by default** in the multiplatform Android plugin. With it off the APK has no fonts,
  and the build is green.
- **The theme is said again and not shared with the window.** `ui`'s theme package brings two kits, a seeded
  scheme and the libraries of both. `RemoteThemeTest` reads
  [design-tokens](../design/design-tokens.md) and compares.
