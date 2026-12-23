# Design brief: kachok, pairing a phone with the client

A branch artefact, like [brief-technical.md](brief-technical.md), which it is copied from: the
screens and states are that document's §5 and the sample data is its §5a. Deleted before the
branch merges. It goes to the designer, or to Claude Design as the request.

## The brief

> **Screens for kachok, feature "a phone is allowed in, and can be shut out".** Draw them in the
> app's existing design system — `docs/design/design-tokens.md`, read out of
> `docs/design/kachok Phase 2 Desktop.dc.html` — as **static artboards**, one artboard per
> screen state, on a canvas page per screen. Two screens: a section of the desktop window's
> settings, and the first screen of a new phone app that is a remote for that window.
>
> 1. **One artboard per state, named `<Screen>_<State>`.** Letters, digits and underscores only.
>    There are no dark variants: the design is dark only.
>
>    `RemoteSettings` — Settings → Remote control, in the desktop window:
>    - `RemoteSettings_Off` — the switch off, one sentence on what turning it on allows, nothing
>      else.
>    - `RemoteSettings_Pairing` — the switch on, the address, a QR code, the code as text, the
>      time it has left, "Show a new code", no devices yet.
>    - `RemoteSettings_Devices` — the switch on, two paired devices with name, paired date and
>      last connection, a revoke action on each, "Pair another device".
>    - `RemoteSettings_RevokeDialog` — the devices behind a dialog naming the device, with what
>      revoking does, Revoke and Cancel.
>    - `RemoteSettings_BindFailed` — the switch on, the system's own error for the port
>      verbatim, no code.
>
>    `Pairing` — the phone, before it knows a client:
>    - `Pairing_Welcome` — what this app is in one sentence, where to find the code on the
>      computer, "Scan the code", "Type it instead".
>    - `Pairing_Manual` — an address field, a code field, Pair, a way back.
>    - `Pairing_Connecting` — the address being tried, a progress indicator, Cancel.
>    - `Pairing_Refused` — the client's sentence verbatim, "Try again".
>    - `Pairing_Unreachable` — the address that did not answer, that the phone and the computer
>      must be on one network, "Try again".
> 2. **Fixed size, the target's**: `744×912` for `RemoteSettings_*` — the size of the window's
>    settings screen today — and `390×844` for `Pairing_*`. Set the artboard frame
>    (`canvas.json` `w`/`h`) and the root element to the same size; the root fills the frame
>    with the screen's background, `surface` `#0F1513`.
> 3. **Static**: plain markup with inline styles. No `{{ holes }}`, no `<sc-for>` / `<sc-if>`,
>    no `<dc-import>`, no tweaks. Repeated items are written out, with the sample data below.
> 4. **The app's fonts**, via a Google Fonts `<link>` inside the artboard's `<helmet>`: Source
>    Serif 4 for headlines and dialog titles, Archivo for every label and button, JetBrains Mono
>    for every number, address, code and verbatim error. Archivo has no Cyrillic; a Cyrillic run
>    in an Archivo label is set in Onest. Not `system-ui`, not the browser default.
> 5. **Exact values from the design system**: the colour roles, type, 4 dp shapes, no elevation
>    and 1 dp `outlineVariant` hairlines of `design-tokens.md` §1–§3. **On the phone the
>    system's heights do not apply** — 28 dp rows, a 48 dp toolbar and a 24 dp status bar are
>    desktop numbers by the document's own words. Anything pressed with a finger is at least
>    48 dp high; every height the phone introduces is called out in a note on the canvas, so the
>    theme gains it on purpose. `RemoteSettings_*` keeps the desktop numbers and the layout of
>    the existing settings screen (`docs/design/screens/settings.png`).
> 6. **Sample data**, the same on every artboard that shows it:
>    - the client: name `study-pc`, address `192.168.0.20`, port `6890`;
>    - the pairing code: `K7Q2-M4XD`, 1 min 40 s left;
>    - the devices: `Pixel 8` — paired 2026-12-20, last connected 2026-12-23 09:14; `iPhone 15`
>      — paired 2026-12-22, last connected 2026-12-22 21:40; the one being revoked is
>      `iPhone 15`;
>    - the QR code encodes the text `kachok://pair?host=192.168.0.20&port=6890&code=K7Q2M4XD`,
>      on a light quiet zone so that a camera reads it against the dark surface;
>    - `RemoteSettings_BindFailed` shows `Address already in use: bind` in the error role;
>    - `Pairing_Refused` shows "this code has expired; show a new one";
>    - `Pairing_Connecting` and `Pairing_Unreachable` show `192.168.0.20:6890`.
>
>    Dates fixed to 2026-12-23.
> 7. **No device chrome**: no status bar, no keyboard, no window frame or title bar inside the
>    artboard.
> 8. **One canvas page per screen**, artboards in a row in state order, notes beside them for
>    what the picture does not say: what a tap does, what "Scan the code" opens (the system's
>    scanner, which is not drawn), which text is the client's own and never rewritten.
> 9. **Hand over the files**, not only the link: the `.dc.html` artboards with `canvas.json`
>    and any images, as a directory.

## What is not asked for

- The camera view of the scanner: it is the platform's.
- A light theme, a tablet layout, the other colour seeds and kits the window has.
- The format of the QR code's text is the implementer's to decide. If it changes, the two
  artboards that draw the code are re-rendered from the same sample values; until then the
  code's square is expected to differ from the implementation and is reported, not tuned.

## What comes back

For each artboard: a reference PNG committed next to the goldens, a Compose fixture of the same
name and size, and a parity number in the pull request. A number above the tolerance comes with
a reason, never with a loosened threshold.
