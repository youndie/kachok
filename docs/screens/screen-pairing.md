---
id: screen-pairing
title: "Pairing, on the phone"
type: client_screen
platform: [android, web]
status: active
entry:
  android: "the start destination when there is no pairing"
  web: "the page at the computer's address, opened by a browser that is not let in"
parent_feature: feature-remote-pairing
calls_api: []
source: remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/pairing/PairingScreens.kt
design:
  canvas: "docs/design/kachok-pairing/canvas.json, page Pairing"
  references: remote/src/desktopTest/snapshots/design
  states:
    welcome: Pairing_Welcome
    manual: Pairing_Manual
    connecting: Pairing_Connecting
    refused: Pairing_Refused
    unreachable: Pairing_Unreachable
---

# Screen: Pairing, on the phone

How a phone is let in by a kachok on a computer: by scanning the code it shows, or by typing it. After it comes
[screen-torrents](screen-torrents.md).

## 0a. Code anchors

| What | File |
|---|---|
| The five states | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/pairing/PairingScreens.kt` |
| What can be shown and what can be pressed | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteState.kt` |
| What decides all of it | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` |
| How a typed address is read | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/pairing/Address.kt` |
| The scanner, asked of Google Play services | `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/pairing/SystemScanner.kt` |
| Where the pairing is kept | `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/pairing/AndroidPairingStore.kt` |
| Each promise below, over a scripted computer | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/RemoteModelTest.kt` |
| Each press, and that what was typed is kept | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/RemoteAppTest.kt` |
| The states below as fixtures | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/PairingSheet.kt` |

## 0. Entry point and visibility

- **Entry point:** opening the app.
- **Shown when:** the phone is paired with nothing. *Pair again* leads here too, with a way back.

## 1. Screen states

A fixture and its golden are `Pairing_<State>`, 390×844. The app is dark only, as the design is.

- [x] **Welcome:** what this app is, in one sentence; where the code is on the computer, in three steps, and the
  command that shows one where kachok has no window; *Scan the code*, *Type it instead*. When the computer let the phone go, its sentence stands above the steps. When there
  still is a pairing, *Keep the old pairing* is under the buttons
- [x] **Manual:** an address, a code, *Pair*, an arrow back. A sentence says why this and not the scanner, or what
  cannot be read in what was typed
- [x] **Connecting:** the address being asked, a bar that moves, *Cancel*
- [x] **Refused:** the computer's sentence word for word, *Try again*
- [x] **Unreachable:** the address that did not answer; the network, the switch and the firewall, a line each; *Try
  again*. When it is the phone that does not let the app ask, it says that instead and *Open the phone's settings*
  leads there. Android's own word for it is *Nearby devices*, so the sentence has that too

In a browser there is one more, in the place of the first two:

- [x] **Code:** what this page is, the three steps, the code alone, *Pair*. When the computer let the browser go, its sentence stands above the
  steps; with a pairing still there, *Keep the old pairing* is under the button. The fixtures are `Pairing_Code`, `Pairing_CodeAgain` and
  `Pairing_CodeOldKept`; no canvas draws it

## 2. API integration

`pair`, and `hello` straight after it on the same connection. The messages are [control](../services/control.md) §2;
what the client does about addresses, waiting and trying again is [remote](../services/remote.md) §2.

## 3. Initialisation

The kept pairing is read. With one the app goes to its computer, without one to *Welcome*. Nothing is drawn meanwhile.
Turned, or put away and taken out, it is where it was. Ended by the system in the middle of pairing it begins here
again, and what was typed is gone: a code is good for minutes.

## 4. Interactions

- ***Scan the code*** opens the scanner of Google Play services over the app. A code of kachok's leads to
  *Connecting*. A scanner put away leaves the person where they were.
- **No scanner, one that is still being fetched, a camera it may not use, and a code that is not kachok's** each lead
  to *Manual*, with a sentence saying which. That a scanner may be there in a minute is said once: at the next press that
  finds none, no time is named.
- ***Pair*** takes `192.168.0.20` and `192.168.0.20:6890`; without a port it is 6890. Capitals, the dash and spaces in
  the code do not matter.
- ***Connecting*** ends within five seconds: in [the list](screen-torrents.md), in *Refused* or in *Unreachable*. *Cancel*
  hangs up.
- ***Try again*, *Cancel*, the arrow and the system's back** lead to where it was started from, with what was typed
  still there.
- **On the list** the phone is connected while the app can be seen, and not after.
- **After thirty seconds without an answer** that page offers *Pair again*. The old pairing is kept until there is a
  new one, and the computer then has one row for this phone and not two.
- **"this device is no longer paired"** deletes the pairing and leads to *Welcome* with that sentence. Nothing else the
  computer says does: a version it does not speak leads to *Refused*, and the pairing is there afterwards.
- **The sliders on the list** ask whether to forget the computer. *Forget* deletes the pairing from the phone; the computer still lists it until it is
  revoked there.

- **In a browser** a link with a code goes to *Connecting* by itself, and *Code* is where *Welcome* and *Manual* are above
  ([remote](../services/remote.md) §2, "The page").

## 5. Quirks

- **A pairing is kept only after the computer has said `welcome`** to it. A token that was given and never used is
  dropped by the computer after its own five seconds.
- **Several addresses in a scanned code are asked at once**; the page shows the first, "and 2 more".
- **A code the scanner read wrongly cannot be corrected by hand:** *Try again* leads to *Welcome*, because that is where
  scanning starts.

## 6. Sample data

What the artboards and the fixtures show, so that the two can be compared.

| Thing | Value |
|---|---|
| Computer | `study-pc`, address `192.168.0.20`, port `6890` |
| Code | `K7Q2-M4XD` |
| Refusal | `this code has expired; show a new one` |
