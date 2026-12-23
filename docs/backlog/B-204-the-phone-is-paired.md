---
id: B-204
title: "The phone is paired, by scanning and by typing"
status: done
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

## What was built — 2026-12-23

The five states, the page after them, one class behind them, `RemoteModel`, and in `:remote`'s client the question `pair`.
What each state shows and what each press does is [screen-pairing](../screens/screen-pairing.md); what the phone keeps and
where is [remote](../services/remote.md) §5.

**The stand.** A debug APK in an emulator, Android 16, on a second Mac, and the real window on this one, listening at its
address in the home network. The emulator itself did not get through to that network, though the Mac it runs on does; why
was not found. So its connections to the window's address were carried: a redirect inside the emulator, an ssh tunnel
between the Macs. What that could not show was asked of a Pixel 6a with Android 17, over Wi-Fi, below.

What was asked of the emulator:

| Asked | Seen |
|---|---|
| typed with the dash, without it, in lower case; the address with a port and without | the computer's page 0.8 s after *Pair*, and the window lists the device |
| the app killed and started | connected by itself, 0.6 s after it began to ask |
| the window stopped and started | "no answer, still trying"; connected 4.5 s after the port was there again |
| put away and taken out | the window says "last connected", then "connected now" |
| revoked | *Welcome* with "this device is no longer paired", and no file |
| a mistyped, a replaced and a used code | the computer's sentence for each; *Try again* has the address still |
| an address where nobody is | *Unreachable* within five seconds; *Cancel* leaves no connection of the app's |
| *Forget this client* | asks, deletes the file, *Welcome*; the window lists the phone still |
| the computer at another address | *Pair again* after half a minute; afterwards one row in the window |

And of the Pixel, at the window's address with nothing between them:

| Asked | Seen |
|---|---|
| the window's QR code scanned | the computer's page as the scanner closes; the window lists "Pixel 6a", and the connection comes from the phone's own address |
| typed, in lower case without the dash | paired 0.2 s after *Pair*, and the next snapshot is on the page |
| the local network refused in Android's question | the page that says so, at once; the button leads to the app's page in the settings, and back leads back |
| refused twice, so that Android asks no more | the same page, at once |
| the window running with its switch off | *Unreachable* within five seconds |
| a QR code of something else scanned | the typing page, with "That code is not kachok's" |

**An hour of snapshots**, on the emulator, with three torrents of two hundred files each: 3596 of them in 3612 seconds,
the longest wait for one 1.09 s, and the connection was never made anew. The numbers run from 11 to 3613, so seven were
never seen by the phone, and no wait grew longer for it. The log is
`docs/research/study-remote-pipeline/raw/b-204/hour-of-snapshots.txt`.

**Not asked on a device:** the camera refused, because Android's scanner has the camera and not this app; a phone with no
scanner; an *expired* code, which is asked of the computer in
[B-198](B-198-the-devices-codes-tokens-and-revoking.md)'s tests and looks to the phone like the replaced one; a version refused.
`RemoteModelTest` and `BackendClientTest` have them.

- **The phone's connection came from another machine's address.** Its Wi-Fi has a proxy set, and OkHttp had taken it, token
  and all. The client now goes past it, and `BackendClientTest` has a proxy that nobody answers at. The two
  pairings in the table are from after that.
- **Back from the settings led to somebody else's page of them.** They were opened as a task of their own, and joined the
  one the person had open. They are opened in the app's now.
- **Android's question does not say "network".** It asks to "find nearby devices", so the app's sentence names that too.
- **A scanner is fetched, and at the first press it may not be there.** The emulator's Play services said "waiting for the
  Barcode UI module to be downloaded", and the app called that a phone without a scanner. It now asks for it when it is
  opened, and says "still fetching" when it is that. On the Pixel it opened.
- **An equivalent mutant was none.** `?.` made `!!` where nobody answers survived, and was put down as harmless; nothing had
  asked what pairing with an address says where nobody listens. `BackendClientTest` does now. Four are left in
  what is not drawing: three in `RemoteModel`, where the null is of something that is always there by then, and the default
  of `Welcome.goesBack`, which the model always says itself.
- **The serif was too wide by a line's worth.** The design's headline is drawn with the face's optical size 14 whatever
  its height; a face that follows its height was 6.1 % off in *Welcome*, and 4.4 % with 14.
- **Within tolerance**, 5 %: Welcome 4.4, Manual 2.8, Connecting 1.8, Refused 1.8, Unreachable 3.6.
- **The default port moved to `:wire`** (`PairingLink.USUAL_PORT`), because the phone fills it in and `:control` listens on
  it.
