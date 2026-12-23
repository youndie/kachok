---
id: B-202
title: "The window's settings gain Remote control"
status: open
priority: P1
size: M
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-195, B-199, B-201, B-215]
---

# B-202 — The window's settings gain Remote control

The person at the computer turns it on, sees a code, sees who is in, and throws one out. The settings
are one scrolling screen of sections drawn through whichever kit is chosen, two kits and one of them
with light skins, so this is a section and not the page the brief had in mind.

- **The switch is remembered, and the listener starts with the client**, before a window is drawn: at a
  login the client starts hidden in the tray, and that is when a phone needs it.
- **A code lives while it can be seen.** At zero a new one replaces it; when the section leaves the
  screen, or the window is closed to the tray, it is cancelled.
- A code that was used takes the section to the devices by itself. A second pairing keeps the devices
  under the code.
- The QR code is dark on light with its border in every skin. A code that matches its reference and
  cannot be scanned would pass every other check here.
- Off keeps the devices, and the sentence beside the switch says so.
- `Backend` in the window is handed the keeper of [B-215](B-215-what-the-socket-changes-is-kept.md), so that what a phone changes is still there
  tomorrow.

- AC: turned on, the listener answers on the network; turned off, a connected phone is closed and nothing
  answers; on again, the same phone connects without being paired. Restarted with it on, hidden in the tray, it answers before a window was opened.
- AC: the countdown reaches zero in front of the person and a new code appears; the old one is refused.
  Leave the section, and the code that was shown is refused.
- AC: a device appears by itself when it is paired, says "connected now" while it is, and a date after.
- AC: Revoke asks, naming the device; Cancel changes nothing; Revoke removes the row and closes that
  phone's connection.
- AC: refused: a port that is taken is the system's own sentence, with what to do, and the switch stays
  on; turning it off and on tries again. On no network the section says so and shows no code. A record
  that cannot be deleted is a sentence and the row stays.
- AC: a test decodes the QR code from the drawn picture, in the Material kit and in a light skin.
- AC: `viddikDesignParity` within tolerance for every `RemoteSettings_*`, goldens in both kits.
- AC: `docs/services/ui.md` §2 and `screen-remote-settings` describe it without the word *target*.
- AC: `screen-remote-settings` has the `design:` block that names its five pictures ([B-201](B-201-references-for-the-pairing-screens.md)).
- AC, for the study: `b-202.json` is in the ledger before this merges, with every field of the frozen table; `shows`, `rounds` and the picture counts are filled.
- Anchors: `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/Settings.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/ClientModel.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/StoredPreferences.kt`
