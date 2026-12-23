---
id: screen-remote-settings
title: "Remote control, in the window's settings"
type: client_screen
platform: [desktop]
status: draft
entry:
  desktop: "Settings, section REMOTE CONTROL"
parent_feature: feature-remote-pairing
calls_api: []
---

# Screen: Remote control, in the window's settings

> **Target.** Nothing here is built. The states are the brief's, word for word.

The brief calls the entry "Settings → Remote control". The settings are one scrolling screen of
sections and not pages (research §1.7), so this is a section of it, and it is drawn through whichever
kit the window has.

## 0. Code anchors

What exists and this starts from.

| What | File |
|---|---|
| The screen it is a section of | `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/Settings.kt` |
| The kit it is drawn through | `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/theme/Kit.kt` |
| Where the switch is remembered | `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/StoredPreferences.kt` |

## 1. Screen states

The artboard, the reference picture and the viddik fixture of a state are all
`RemoteSettings_<State>`. Size: 744×912, the size of the settings fixtures the window already has. No light variant is drawn.

- [ ] **Off:** the switch off, one sentence on what turning it on allows, nothing else
- [ ] **Pairing:** the switch on, the address, a QR code, the code as text, the time it has left, "Show a new code", no devices yet
- [ ] **Devices:** the switch on, two paired devices with name, paired date and last connection, a revoke action on each, "Pair another device"
- [ ] **RevokeDialog:** the devices behind a dialog naming the device, with what revoking does, Revoke and Cancel
- [ ] **BindFailed:** the switch on, the system's own error for the port verbatim, no code

What the analysis added to them, without a new state:

- `Off` says that the paired devices stay paired.
- `Pairing` shows every address on its line, says to allow kachok through the computer's firewall if
  the phone gets no answer, and keeps the devices there already are under the code. On no network it
  says so in place of the code.
- `Devices` says "connected now" instead of a date while a device is.
- `BindFailed` says that turning the switch off and on tries again.
- The QR code is dark on light with its quiet zone in every kit and skin.

## 2. What it says to the backend

None. It reads and changes the backend it is part of, in the same process.

## 3. Navigation

- the switch ──▶ `Off`, or `Pairing` when no device is paired, or `Devices`
- "Show a new code" ──▶ `Pairing` with a fresh code
- revoke ──▶ `RevokeDialog` ──▶ `Devices`, or `Pairing` when it was the last
- "Pair another device" ──▶ `Pairing`
- a code that was used ──▶ `Devices`, by itself
- the section leaves the screen ──▶ the code is cancelled

## 4. Sample data

What the artboards and the fixtures show, so that the two can be compared. "Today" is 2026-12-23.

| Thing | Value |
|---|---|
| Backend | address `192.168.0.20`, port `6890` |
| Code | `K7Q2-M4XD`, 1 min 40 s left |
| Devices | `Pixel 8`, paired 2026-12-20, last connected 2026-12-23 09:14; `iPhone 15`, paired 2026-12-22, last connected 2026-12-22 21:40 |
| Dialog's subject | `iPhone 15` |
| Bind error | `Address already in use: bind` |
