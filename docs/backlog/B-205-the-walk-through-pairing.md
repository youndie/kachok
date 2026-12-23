---
id: B-205
title: "The walk through pairing, on the window, `serve` and a phone"
status: done
priority: P1
size: S
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-200, B-202, B-204, B-217, B-218]
---

# B-205 — The walk through pairing, on the window, `serve` and a phone

The feature is built by twelve items in five modules, and what lies between two of them is nobody's. The
next feature copies this one's mistakes, so it starts after this.

- **The running application and not the tests**, twice: as the person at the computer and as the person
  with the phone. Every control pressed, every one of the ten states reached, the page that stands in for
  the list included.
- **By the computer's address on the network.** `10.0.2.2` is the emulator's name for the computer's
  loopback, and a walk through it would not test the door (research Risk 10).
- One command refused, and one made while the backend is down.
- What it finds is filed and not fixed here, or the count is of what was convenient to fix.

- AC: the walk's record is in the ledger: start and end, controls pressed of controls drawn, states
  reached of ten, and for each item it opened whether a test or the sheet could have named it and why it
  did not.
- AC: these were done, in the window and in `serve --remote`: pair by scanning and by typing; a wrong
  code, a used one, one that ran out in view; revoke while connected; off and on; a restart of each side;
  a port that is taken; no network; the phone asleep for ten minutes with a second one connected; a
  second pairing of the same phone.
- AC: a window takes the engine from a running `serve --remote` with a phone on it, with its switch on
  and with it off, and what the phone showed is written down.
- AC: it says which address was used, which Android version, whether a real phone was in it or the
  emulator alone, and whether the scanner was tried with a camera.
- AC: whether a firewall got in the way is written down for each system it was run on, and Windows is
  either walked or named as not walked.
- AC: every finding is an item, with `found_by: walk`.
- AC: `feature-remote-pairing`, `screen-remote-settings` and `screen-pairing` are `active`, and each
  scenario names its test or is left as manual.
- Anchors: `docs/research/study-remote-pipeline.md`, `docs/services/control.md`

## The walk of 2026-12-23

From 21:14 to 22:12, by one agent, with twice ten minutes of it spent waiting for a phone to sleep and some of the rest on
[B-224](B-224-a-closed-port-is-taken-a-moment-longer.md), which CI found meanwhile.

**The stand.** The window and `kachok serve --remote` of B-204's branch on macOS, one configuration directory for both,
three torrents. Two phones, both emulators with Android 16 on a second Mac. Both were given the computer's address in the
home network, `192.168.1.105`, and the connection was carried to it as in
[B-204](B-204-the-phone-is-paired.md): a redirect inside the emulator and an ssh tunnel. The window's clicks and wheel
were sent into its own process, because nobody's screen was to be taken. The state without a network was reached in the
packaged window on Linux, in a network namespace with nothing but loopback.

| Asked | In the window | In `serve --remote` |
|---|---|---|
| pair by typing | the computer's page within 2 s; the code's row gives way to the device's | the same; the terminal says nothing |
| pair by scanning | **not walked with a camera**, see below | **not walked with a camera**, see below |
| a wrong code | "this is not the code on the screen; check it and try again"; the code on the screen is still good | the same |
| one that was replaced | "this code has expired; show a new one" | not asked: there is one that ran out |
| one that ran out in view | a new one stands there at zero; the old one is "expired" | the terminal stays as it was; the code is "expired" |
| a used one | "this code has already been used; show a new one" | the same |
| revoke while connected | *Cancel* and Escape change nothing; *Revoke*, and the phone is at *Welcome* with "this device is no longer paired" | `kachok remote revoke`, and the phone the same |
| off and on | off: "no answer, still trying" within a second. On: connected, without pairing | has no switch |
| this side restarted | connected again within 10 s, by the other of the two as well | 5 to 7 s |
| the app restarted | connected within 3 s | the same |
| the port is taken | the row "Port 6890 could not be opened", "Address already in use"; freed, off and on opens it | exit with the system's sentence |
| no network | "no network", and a sentence in the code's place | a sentence instead of a code |
| second pairing, by *Pair again* | not asked | one row, with a new id |
| second pairing, after *Forget this client* | two rows | two rows |
| the window in the tray | the phone stays; `kachok remote` answers | |

**A phone asleep for ten minutes with a second one connected.** The computer had lost the sleeping phone within twenty
seconds, because the app connects only while it can be seen. The other one was "connected now" in each of thirty
looks. Woken, the first was connected within two seconds. So it was with the window, and so with `serve --remote`.

**A window takes the engine from a running `serve --remote`.** `serve` ends with "a window was opened and has the
torrents now". With the window's switch on the phone showed "no answer, still trying" for about three seconds and then
"connected". With it off it showed "connecting", then "no answer, still trying", and stayed there. `kachok remote` says
then what to turn on.

**While the computer was down** *Pair* led to *No answer from the computer*, and *Try again* back to what was typed. After
half a minute *Pair again* was there; *Keep the old pairing* led back from it. A command that was refused:
`kachok remote revoke zzzz`, "no device here has an id that begins with 'zzzz'".

**Controls:** 21 are drawn, 20 were pressed. *Open the phone's settings* is drawn only where Android asks about the local
network, and Android 16 does not; it was pressed on Android 17 in B-204. **States:** ten of ten, *NoNetwork* and the page
after them too.

**Firewall.** None got in the way, because there was none: macOS's own is switched off on this Mac, and the Linux machine
has none running. What either says to a kachok that listens was not seen. **Windows was not walked.**

**Not walked with a camera: pairing by scanning, on either side.** The emulators' Play services never fetched the
scanner, and the owner chose on 2026-12-23 to close the item without a real phone in the walk. A Pixel 6a with
Android 17 had scanned the *window's* code by its camera an hour earlier, in B-204. The code `serve --remote` prints in a
terminal has been read by a test and by no camera. So the acceptance is met but for scanning.

**Not asked:** a phone that is really on the network by itself, except where the table says so; two phones of different
makes.

### What it found

| Item | |
|---|---|
| [B-225](B-225-the-phone-says-in-a-minute-for-an-hour.md) | a scanner that does not arrive is "still being fetched" at every press |
| [B-226](B-226-two-phones-of-one-name-are-one-name-in-the-list.md) | two phones of one name cannot be told apart |
| [B-227](B-227-a-phone-is-not-thrown-out-while-the-switch-is-off.md) | a phone cannot be thrown out while the switch is off |
| [B-228](B-228-the-code-is-below-the-edge-when-it-is-asked-for.md) | the switch is turned on and the code is below the edge |
| [B-229](B-229-last-connected-is-when-a-phone-came.md) | "last connected" is when a phone came |
| [B-230](B-230-without-a-window-nobody-says-how-to-get-another-code.md) | without a window neither side says how to get another code |
