---
id: remote
title: remote (the phone's app, and the page)
type: service
module: remote
tech_stack: [Kotlin 2.5 Multiplatform, Compose Multiplatform 1.13, Material 3, Ktor client 3.6, Android, viddik 0.10]
owner: unassigned
depends_on:
  - wire
publishes:
  - "nothing: a person builds the APK for themselves (§3), and CI builds one and keeps none"
---

# remote

## 1. Responsibility

The phone's app: the screens, the state behind them and the socket's client. It talks to a kachok that runs
on a computer. The same, built for a browser, is the page that kachok serves (research
[D22](../research/research-architecture.md#d22-the-remote-is-also-a-page-and-the-client-serves-it)).

**Today it is paired, shows the list, and adds, pauses, resumes and removes**: [screen-pairing](../screens/screen-pairing.md) and
[screen-torrents](../screens/screen-torrents.md). From there it leads to [a torrent's page](../screens/screen-torrent-details.md) and to
[adding one](../screens/screen-add-torrent.md), and to [the computer itself](../screens/screen-remote-client.md), with its limits.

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
| `Connected(name, snapshot, line)` | let in; `snapshot` is null until the first one comes, and `line` sends a request |
| `Answered(reply)` | not a state: `added` or `refused`, to something this phone asked for |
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

`BackendClient.pair(request)` answers once: `Paired`, `Refused` with the computer's sentence, `Unanswered` after five
seconds, or `NotPermitted`.

- **It says `pair` and then `hello` on one connection, inside the one five seconds**, and hands the pairing over only
  after `welcome`. The computer makes a phone its device at its first `hello`, so a pairing without one is no pairing
  at either end, and the phone still has the one it had.
- **It says which device it was**, if it was one, so the computer replaces that row instead of adding another.
- **Cancelled, it hangs up.**

### What the app does with it

`RemoteModel` does one thing at a time; a new one ends the one before it, and with it the socket.

- **Connected while the app can be seen, and not after.** A phone in a pocket holds none of the computer's connections.
- **Only `notPaired` deletes the pairing.** `version`, silence and every other refusal keep it.
- **Thirty seconds without an answer**, from when the last connection ended or the app was opened, and it offers to pair
  again: a home router gives addresses out anew, and the phone cannot tell that from a computer that is off.

### The list, and what is asked for

The rules, decided in [D21](../research/research-architecture.md#d21-what-the-phones-list-is-decided-before-it-is-drawn).

- **A row is in the state the window's is**, and has its percentage. `wire/src/tables/resources/torrent-states.tsv` goes through
  both sides' tests.
- **Rows are by name**, the magnets among them. The totals are the sum over the torrents.
- **The phone draws what a snapshot says, never what it asked for.** A request is in `waiting` until a snapshot shows its
  effect, a refusal comes, five seconds pass or the connection ends. After the last two the page says "The computer did not
  answer.", and takes that back when a later snapshot shows that it was done.
- **One request at a time for each torrent**, and one of a kind for those that name none. Nothing is sent again by itself.
- **Five seconds without a snapshot and the list is not of now**: no rates, no totals, no commands. The connection is given
  up five seconds later.
- **Back in sight** the last list is there at once, without rates and commands. It is said to be out of date after one second.
- **What is open over the list belongs to a torrent**, and closes when that torrent leaves the list. A magnet and the torrent it
  becomes have one hash, so it stays then.
- **A figure is written as the window writes it**; `figures.tsv`, beside the table of the states, goes through both sides' tests.
- **A link is checked before it is sent**, by `MagnetCheck` in `:wire`. The engine's parser goes through the same table,
  `magnets.tsv`. A `.torrent` may have three mebibytes (`AddTorrent.MAX_BYTES`), and the phone reads at most one byte more.
- **A limit is sent alone**, the others as null, which leaves them as they are. The page of the computer shows what the last snapshot says.
- **`added` names neither the link nor the file**, so one addition is waited for at a time.

### The page

It is the app with another way in, for the one computer it came from (`ServedFrom`). There is no scanner and no address to type.

- **With a code in its link it pairs without a press.** The link is `PairingLink.page`, `http://192.168.0.20:6890/#code=K7Q2M4XD`; the app's
  scanner reads the same text. The code is out of the address bar before anything is drawn. A new link in a tab that is open loads the page again.
- **Nothing is begun before somebody can see the page**, and the code stays in the address until then: a tab that was opened behind the others
  may be frozen or loaded again, and a code is good once.
- **A link that is spent does not matter to a browser that is let in**: it connects with what it has. One that is good pairs it again, as the same
  device.
- **Without a code** it connects with what it kept, and one that kept nothing asks for the code.
- **What it kept is in `localStorage`, unsealed.** A browser gives a page no key over a cleartext address. A window that keeps nothing is paired
  until it is closed.
- **It is listed as the browser and the system**, "Chrome on macOS": a page is told no name of the device.
- **Seen means that the tab is the one in front**, and it is connected only then.
- **The browser's *back*** closes what is open. There is an entry in the history while something is, and it goes when that is closed on the page.
  *Escape* closes the same, one thing for each press however long it is held, and never leaves the page.
- **A right click on a torrent** opens its sheet, as a long press does. Elsewhere on what Compose draws it does nothing: Compose keeps the
  browser's menu away, and its own on a text field is kept away here, because it had no *Paste*.
- **The field for a magnet link is the browser's own**, inside the frame that Compose draws (`BrowserLine`), so a right click and a long press on it
  bring the browser's menu with *Paste* ([B-258](../backlog/B-258-paste-with-the-mouse.md)). The fields for a code and a limit are Compose's, and are typed into.
- **What a cleartext address may not do** and this page goes without: `navigator.clipboard`, so the page never reads what was copied, the
  browser puts it into the field; being installed; opening `magnet:` links.
- **A text with a letter that the app's own faces have not** is written by the browser, with the system's faces, into a picture that Compose draws in the
  text's place (`Words`, `BrowserWords`; [B-256](../backlog/B-256-the-page-draws-latin-and-cyrillic-only.md)). Nothing is fetched for it but the page's own faces, once more and only then. Whatever
  comes from outside, a name above all, has to be drawn with `Words` and not with `BasicText`, or it is boxes in a browser.

## 2a. Code anchors

| File | What is there |
|---|---|
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteApp.kt` | the app |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` | what it is doing, and what follows from each press and each answer |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/` | a snapshot as rows and totals, the requests that are waited for, and the page that draws both |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/details/` | one torrent's page: the header, the tabs, what is under each |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/adding/` | the page where a torrent is added, and what can be sent from it |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/client/` | the computer's own page, and the sheet where a limit is typed |
| `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/adding/ReadTorrentFile.kt` | a file that another app keeps, read at once |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/pairing/` | the pairing's screens, how an address is read, and what the scanner and the store are asked |
| `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/pairing/SystemScanner.kt` | the scanner of Google Play services |
| `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/pairing/AndroidPairingStore.kt` | the pairing, sealed |
| `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/net/LoggedBackend.kt` | the connection in the phone's log, for who asks |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/net/BackendClient.kt` | the socket's client |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/net/DirectClient.kt` | the HTTP client that goes past the phone's proxy |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/net/Connection.kt` | the pairing, the states above, and whether the local network is permitted |
| `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/net/AndroidLocalNetwork.kt` | that question, asked of Android |
| `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/theme/` | the design's colours, shapes, faces and glyphs, and what several pages are made of |
| `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/Main.kt` | the page: what a browser gives in the place of the activity |
| `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/BrowserBack.kt` | the browser's *back* |
| `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/pairing/BrowserPairingStore.kt` | the pairing, in the browser's storage |
| `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/adding/ChooseFile.kt` | the browser's own window for choosing a file |
| `remote/src/wasmJsMain/resources/` | `index.html`, and the workaround for a fault of Safari 27.2 |
| `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/` | the client against a socket on this machine, the theme against the design's document, and the fixtures |
| `remote-android/src/main/` | the activity, the manifest, the network security configuration |

## 3. How it is built

| Target | What for |
|---|---|
| `android` | the app |
| `wasmJs` | the page |
| `jvm("desktop")` | viddik's fixtures at 390×844, the client's tests, and running the app on a desk |

iOS is its own stage ([B-214](../backlog/B-214-the-app-on-ios.md)).

- **Android 8 (API 26) and later.** Compose asks for 24. The design's faces are variable fonts and Android
  applies a font's variations from 26 on, so below it every weight would be the same one.
- **It targets API 37**, so the app may not open a connection in the local network until a person permits it
  (`ACCESS_LOCAL_NETWORK`). It is asked for at the first *Pair*, not when the app opens. Android's
  question speaks of finding nearby devices and not of a network, and so does its settings page. Refused, the app says
  so at once and leads there; refused twice, Android does not ask again, and the app says the same.
- **The phone's proxy is never used.** A Wi-Fi network may have one set, and OkHttp takes it by itself, for an address at
  home too. It would be handed the token, and most could not reach the computer.
- **The scanner is Google Play services'** (`play-services-code-scanner`, research
  [D20](../research/research-architecture.md#d20-the-phones-app-is-its-own-module-and-depends-on-the-contract-alone)).
  It draws itself and has the camera, so this app asks for none. Those services fetch it: a shop has that done when the
  app is installed, and an APK from anywhere else asks for it when it is opened. Until it is there, and on a phone
  without those services, the person types. The owner accepted that on 2026-12-23: a scanner of the app's own would need the
  camera's permission.
- **Unencrypted connections are permitted to every address**, in `network_security_config.xml`. The one that is
  needed is typed by a person or read from a code and cannot be named in advance. What it means: Android
  will not stop this app from talking in the clear to anybody. The app has one place that opens a connection,
  and at home that connection is not encrypted (research
  [D18](../research/research-architecture.md#d18-a-phone-is-let-in-by-a-code-shown-on-the-computer-and-keeps-a-token-of-its-own)).
- **Android offers it for `magnet:` links and for `.torrent` files**, which it knows by their type, or by a name in the file's address.
  An address with neither, and there are such, is not offered; the picker on the page of adding shows that file. The activity is `singleTask`, so
  a second link comes to the app that is open.
- **No backup**: a pairing's token would be in it.
- **Ktor's OkHttp engine**, on the phone and on the desk, so that what the tests talk through is what the phone
  does. Ktor's Android engine has no WebSockets, and CIO would be a second TCP and TLS client beside the one
  Android's own libraries bring.
- **The page is 14 MB, of which Compose's own drawing library is seven**, and 5.2 MB packed with gzip. Node, Yarn and Binaryen are
  fetched by the Kotlin plugin, which is why `gradle.properties` has `sborka.repositoriesMode=PREFER_PROJECT`; the packages are fixed in
  `kotlin-js-store/`.
- **No test runs in a browser.** What the page decides is common code and is tested on the desk; what only a browser shows was walked
  through in one ([B-253](../backlog/B-253-the-remote-is-built-for-a-browser.md)).
- **Every build of this repository now needs an Android SDK**: `ANDROID_HOME`, or `sdk.dir` in
  `local.properties`. The plugin fetches the platform and the build tools it asks for when the SDK's licences
  are accepted.

```bash
./gradlew :remote-android:assembleDebug     # remote-android/build/outputs/apk/debug/
./gradlew :remote:run                       # on a desk
./gradlew :remote:packPage                  # the page as it is served, each file packed beside it: remote/build/page/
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
| Library | `play-services-code-scanner` 16.1.0, proprietary, Android only | the scanner |
| Library | viddik 0.10.1.87 (reposilite snapshots) | the fixtures |

## 5. Configuration, and where the state lives

One file, `no_backup/pairing` in the app's own directory: the addresses, the port, the computer's name, this phone's
id and its token. It is sealed with AES-GCM under a key that Android's key store made and does not give out, so the
file alone opens nothing. *Forget this client* and `notPaired` delete it. One that cannot be read counts as none, and
the person pairs again.

There are no settings. To see what the connection does:

```bash
adb shell setprop log.tag.kachok DEBUG
adb logcat -s kachok                        # connecting, connected, snapshot 42, unanswered
```

It has no name and no address in it.

## 6. Quirks

- **`androidResources` is off by default** in the multiplatform Android plugin. With it off the APK has no fonts,
  and the build is green.
- **Archivo has no Cyrillic, so a name is drawn in two faces** (`inBothScripts`): `onest_cyrillic.ttf` is the window's
  own file, copied ([ui](ui.md) §3). JetBrains Mono has its contextual alternates off, as on the canvas; on, they redraw `://`.
- **`fontFeatureSettings` is `calt 0`, without CSS's quotes.** Android reads both spellings. Skia, which draws the fixtures, takes the
  quotes for a part of the name and leaves the feature on. `RemoteThemeTest` compares the pixels.
- **The theme is said again and not shared with the window.** `ui`'s theme package brings two kits, a seeded
  scheme and the libraries of both. `RemoteThemeTest` reads
  [design-tokens](../design/design-tokens.md) and compares.
