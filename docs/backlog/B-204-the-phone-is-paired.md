---
id: B-204
title: "The phone is paired, by scanning and by typing"
status: open
priority: P1
size: L
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-199, B-201, B-203]
---

# B-204 — The phone is paired, by scanning and by typing

The phone's half of the door: five states, and what comes after them. Sized L and not the brief's M: the
analysis found that nothing said where the app goes once it is paired, and that forgetting the client
belonged to the other feature.

- **After pairing there is a page that stands in for the list**: the client's name, whether it is
  connected, how many torrents it has, "Forget this client". No artboard; [B-207](B-207-the-list-on-the-phone.md) and [B-210](B-210-this-client-its-limits-and-forgetting-it.md) replace it.
  Without it this stage ends on a blank screen and a phone that cannot be unpaired.
- **Scanning is a convenience.** No scanner, a camera refused, or a code that is not kachok's each lead
  to typing, with a sentence saying which.
- The address field takes a port after a colon. The code is read whatever its case.
- **Only "no longer paired" deletes the pairing.** A version it cannot speak, or silence, keeps it.
- When the remembered address has not answered for half a minute the app offers to pair again, and keeps
  the old pairing until the new one is made. The router gave the computer another address; the phone
  cannot know that and can say it.
- If the app may not use the local network, `Unreachable` says that and leads to the system's settings.
  To a socket it looks like a computer that is off.
- The token is in the platform's protected storage.

- AC: against a real window, by its address on the network: scanned, and typed with and without the dash
  and in lower case, the phone shows the client within two seconds and the window lists the device.
- AC: a snapshot a second arrives for an hour with the app on the screen, and the raw log is kept: whether
  Ktor's client carries that is a hypothesis until then.
- AC: killed and started again, the app connects by itself; so it does after the backend was restarted.
- AC: refused: an expired, a used and a mistyped code each show the backend's sentence, and "Try again"
  leads back with the input kept. A version refused after pairing shows its sentence and the pairing is
  still there.
- AC: with the camera refused, with no scanner, and with a QR code of something else the person is at the
  typing screen and reads which it was. `address:port` is accepted, and so is an address alone.
- AC: no answer: a wrong address, the switch off, and the local network not permitted each end in
  `Unreachable` within five seconds, the last with its own words. Cancel ends it sooner and leaves
  nothing connected.
- AC: revoked in the window, the phone is back at pairing with "this device is no longer paired" and its
  storage holds no token.
- AC: "Forget this client" asks, deletes the token, and returns to `Welcome`; the window still lists the
  phone.
- AC: the computer gets another address: the phone offers to pair again, and after it the window has one
  row for this phone.
- AC: `viddikDesignParity` within tolerance for every `Pairing_*`.
- AC: `screen-pairing` has the `design:` block that names its five pictures ([B-201](B-201-references-for-the-pairing-screens.md)).
- AC, for the study: `b-204.json` is in the ledger before this merges, with every field of the frozen table; `shows`, `rounds` and the picture counts are filled.
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`; the module itself is [B-203](B-203-the-module-the-phone-s-app-is.md)'s
