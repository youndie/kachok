---
id: screen-remote-settings
title: "Remote control, in the window's settings"
type: client_screen
platform: [desktop]
status: active
entry:
  desktop: "Settings, section REMOTE CONTROL"
parent_feature: feature-remote-pairing
calls_api: []
source: ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/RemoteControlSection.kt
design:
  canvas: "docs/design/kachok-pairing/canvas.json, page RemoteSettings"
  references: ui/src/desktopTest/snapshots/design
  states:
    "off": RemoteSettings_Off
    pairing: RemoteSettings_Pairing
    devices: RemoteSettings_Devices
    revokedialog: RemoteSettings_RevokeDialog
    bindfailed: RemoteSettings_BindFailed
---

# Screen: Remote control, in the window's settings

Whether phones may control this client, how to let one in, who is in, and how to throw one out. The settings
are one scrolling screen of sections and not pages, so this is a section of it, before INTERFACE, drawn through
whichever kit the window has.

## 0a. Code anchors

| What | File |
|---|---|
| The section and what it can show | `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/RemoteControlSection.kt` |
| The question before a phone is thrown out | `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/remove/RevokeDevice.kt` |
| What decides all of it: the port, the code, the devices | `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/RemoteControl.kt` |
| The switch's row, among the other settings | `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/session/SettingsFrom.kt` |
| Where the page lies that a browser is given | `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/PackagedPage.kt` |
| Where the switches are remembered | `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/StoredPreferences.kt` |
| Each promise below, asked by a phone at the port | `ui/src/desktopTest/kotlin/io/github/youndie/kachok/ui/session/RemoteControlTest.kt` |
| Each press, what is in sight, and the code read back from the picture | `ui/src/desktopTest/kotlin/io/github/youndie/kachok/ui/settings/RemoteSectionTest.kt` |
| The states below as fixtures | `ui/src/desktopTest/kotlin/io/github/youndie/kachok/ui/settings/RemoteSettingsSheet.kt` |

## 0. Entry point and visibility

- **Entry point:** *Settings* in the toolbar, then the section REMOTE CONTROL.
- **Shown when:** always. The switch is off until somebody turns it on.

## 1. Screen states

A fixture and its golden are `RemoteSettings_<State>`, 744×912, in the Material kit and, with `-oldge`, in the other.

- [x] **Off:** the switch off, and one sentence: what turning it on allows, and that paired phones stay paired while
  it is off
- [x] **OffWithPhones**, which no artboard has: the same, and under it a row for each phone with *Revoke*, as in *Devices*.
  No address, no code and no *Pair another device*
- [x] **Pairing:** the switch on; every address of this computer with the port, a line each; a QR code, the same code
  as text, how long it has left, *Show a new code*, and what to do when the phone gets no answer; "none yet", or the
  phones there already
- [x] **PairingBrowser**, which no artboard has: both switches on. The QR code is the page's link, and beside *Show a new code* are
  *Copy the link* and *Open it here*
- [x] **NoPage**, which no artboard has: a build without the page. The second row says so and cannot be pressed
- [x] **Devices:** the switch on, the addresses, and a row for each phone: its name, the day it was paired, "connected
  now" or when it last was, *Revoke*; *Pair another device* above them. Of two with one
  name that were paired on one day, each has the time beside the day, and the beginning of its id too when the minute is
  the same; the question *Revoke* asks says it too
- [x] **RevokeDialog:** the devices behind a dialog that names the phone and says what revoking does; *Revoke* and
  *Cancel*
- [x] **BindFailed:** the switch on, the port, the system's own error word for word, and that turning the switch off
  and on tries again; no code
- [x] **NoNetwork**, which no artboard has: a sentence in place of the code and of the QR code, until there is an
  address

A phone whose record could not be deleted keeps its row, with a sentence that a restart will let it in again;
*Revoke* tries once more.

## 2. API integration

None. It changes the client it is part of, in the same process. What a phone says and is told is
[control](../services/control.md) §2, *The network listener*.

## 3. Initialisation

When the client starts, with or without a window, the port is opened if the switch was left on. When the section
comes into sight a code is made.

## 4. Interactions

- **The switch on** opens the port and leads to *Pairing* when no phone is paired, to *Devices* when one is. **Off**
  closes it, hangs up on every phone and keeps them all. They stay listed, so that one that was lost is thrown out
  before anything can connect again.
- ***Open the remote in a browser too***, the second row, is there while the first switch is on. On, the port serves
  [the page](../features/feature-remote-web.md), and the QR code changes to its link; the code stays the same. Off, the browsers are hung up on
  and the phones are not.
- ***Copy the link*** and ***Open it here*** take the link with the code in it: whoever opens it is let in, once.
- **What the switch brings is scrolled into sight**, once, the section from its switch down. Turned off, the settings keep
  their length until somebody scrolls up, so off and on again are two presses at one place.
- **A code lives while it can be seen:** while the settings are open, the window is neither minimised nor in the
  tray, and at least half of the code's row is inside what scrolls. Otherwise it is cancelled, and a phone that
  presents it is told that it expired.
- **At zero** a new code takes its place, and so it does after five wrong guesses. *Show a new code* does it at once.
- **A code that was used** leads to *Devices* by itself. If the phone never says who it is, a new code comes six
  seconds later.
- ***Pair another device*** leads to *Pairing* with the phones under the code. Leaving the section ends the wish.
- ***Revoke*** asks. *Cancel* and Escape change nothing; *Revoke* removes the row and hangs up on that phone, and
  leads to *Pairing* when it was the last and the switch is on.

## 5. Quirks

- **The QR code is dark on light in every kit and skin**: of the window's text and its ground the lighter is the paper.
  Its frame is fixed, 205 dp with four modules of border, and the module's size follows from how much is in the code;
  up to eight addresses are.
- **"Port 6890 could not be opened" may be another kachok of this user**: `kachok serve --remote` has the same port.
- **The addresses are looked at every two seconds** while the section can be seen, because nothing says that a laptop
  has changed networks.

## 6. Sample data

What the artboards and the fixtures show, so that the two can be compared.

| Thing | Value |
|---|---|
| This computer | address `192.168.0.20`, port `6890` |
| Code | `K7Q2-M4XD`, 1 min 40 s left |
| Devices | `Pixel 8`, paired 2026-12-20, connected now; `iPhone 15`, paired 2026-12-22, last connected 2026-12-22 21:40 |
| Dialog's subject | `iPhone 15` |
| The page's link | `http://192.168.0.20:6890/#code=K7Q2M4XD` |
| Bind error | `Address already in use: bind` |
