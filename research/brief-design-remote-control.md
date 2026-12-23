# Design brief: kachok, the list and the toolbar on a phone

A branch artefact, like [brief-technical.md](brief-technical.md), which it is copied from: the
screens and states are that document's §5 and the sample data is its §5a. Deleted before the
branch merges. It goes to the designer, or to Claude Design as the request, **after** the
canvas of [brief-design-remote-pairing.md](brief-design-remote-pairing.md) has come back: the
phone heights that canvas introduces are the ones this one uses.

## The brief

> **Screens for kachok, feature "the list and the toolbar, in a pocket".** Draw them in the
> app's existing design system — `docs/design/design-tokens.md`, read out of
> `docs/design/kachok Phase 2 Desktop.dc.html` — and with the phone heights of the pairing
> canvas, as **static artboards**, one artboard per screen state, on a canvas page per screen.
> Four screens of a phone app that is a remote for the desktop client: it shows what the client
> is doing and sends it commands; it downloads nothing itself.
>
> 1. **One artboard per state, named `<Screen>_<State>`.** Letters, digits and underscores only.
>    There are no dark variants: the design is dark only.
>
>    `Torrents` — the list:
>    - `Torrents_Connecting` — the client's name, a progress indicator, no rows.
>    - `Torrents_Empty` — the client's name, "Nothing here yet", the add action.
>    - `Torrents_Content` — the client's name and the two total rates; one row per torrent of
>      the sample data with name, state glyph, progress, rates; the add action.
>    - `Torrents_Stale` — the same rows dimmed, a docked banner "Not connected — trying again",
>      commands disabled.
>    - `Torrents_RowActions` — a sheet over the list for one row: Pause or Resume, Remove,
>      Remove with data.
>    - `Torrents_RemoveDialog` — the confirmation for remove with data, naming the torrent and
>      saying the files are deleted.
>    - `Torrents_Refused` — the list with the client's sentence docked above it until
>      dismissed.
>
>    `TorrentDetails` — one torrent:
>    - `TorrentDetails_Files` — name, state, progress, sizes and rates; the Files tab: each
>      file's path, length and verified share.
>    - `TorrentDetails_Peers` — the same header; the Peers tab: address, client, rate.
>    - `TorrentDetails_Trackers` — the same header; the Trackers tab: url, status, the tracker's
>      own message.
>    - `TorrentDetails_Error` — the header in the error role with the session's error verbatim.
>    - `TorrentDetails_Gone` — "This torrent was removed", a way back to the list.
>
>    `AddTorrent` — adding one:
>    - `AddTorrent_Empty` — a field for a magnet link, "Choose a .torrent file", Add disabled.
>    - `AddTorrent_Magnet` — a valid link in the field, its info hash below it, Add enabled.
>    - `AddTorrent_File` — the chosen file's name and size, Add enabled.
>    - `AddTorrent_Invalid` — the text that is not a magnet link, what is wrong with it, Add
>      disabled.
>    - `AddTorrent_Refused` — the client's sentence verbatim, the input kept.
>
>    `RemoteClient` — the client this phone drives:
>    - `RemoteClient_Content` — the client's name and address; download limit, upload limit,
>      active downloads, each with its value or "No limit"; "Forget this client".
>    - `RemoteClient_Editing` — one limit being edited: a number field with its unit, Set,
>      "No limit".
>    - `RemoteClient_ForgetDialog` — what forgetting does and that the computer still lists the
>      phone until it is revoked there; Forget and Cancel.
> 2. **Fixed size, the target's**: `390×844` for every artboard. Set the artboard frame
>    (`canvas.json` `w`/`h`) and the root element to the same size; the root fills the frame
>    with the screen's background, `surface` `#0F1513`.
> 3. **Static**: plain markup with inline styles. No `{{ holes }}`, no `<sc-for>` / `<sc-if>`,
>    no `<dc-import>`, no tweaks. Every row is written out, with the sample data below.
> 4. **The app's fonts**, via a Google Fonts `<link>` inside the artboard's `<helmet>`: Source
>    Serif 4 for headlines, dialog titles and the empty state, Archivo for every label and
>    button, JetBrains Mono with tabular figures for every number, hash, address and verbatim
>    error. Archivo has no Cyrillic; a Cyrillic run in an Archivo label — the third torrent's
>    name — is set in Onest. Not `system-ui`, not the browser default.
> 5. **Exact values from the design system**: the colour roles, type, 4 dp shapes, no elevation
>    and 1 dp hairlines of `design-tokens.md` §1–§3, and **the seven row states of its §5,
>    glyph and colour both, cell by cell** — a state is never colour alone. Heights are the
>    pairing canvas's phone heights; a value neither document has is called out in a note on
>    the canvas, not invented silently. The desktop row has nine columns; the phone row does
>    not — which of them a phone row keeps is the designer's decision and is written in a note.
> 6. **Sample data**, the same on every artboard that shows it:
>    - the client: name `study-pc`, address `192.168.0.20:6890`; totals 4.3 MiB/s down,
>      1.9 MiB/s up;
>    - the rows, in this order:
>      1. downloading — `debian-13.1.0-amd64-DVD-1.iso`, 3.9 GiB, 42 %, 4.3 MiB/s down,
>         812 KiB/s up, 31 peers;
>      2. seeding — `Sintel-2010-1080p-DCP.tar`, 12.4 GiB, 100 %, no down, 1.1 MiB/s up,
>         7 peers;
>      3. paused — `Лекции по алгоритмам 2024`, 2.1 GiB, 68 %, no rates;
>      4. checking — `fedora-workstation-45-x86_64.iso`, 2.4 GiB, verified 310 of 1 150 pieces;
>      5. metadata — no name yet, shown as the info hash `e4f2c1a9d3b7…6f08`, no size;
>      6. error — `archlinux-2026.09.01-x86_64.iso`, 1.3 GiB, 17 %, "No space left on device";
>    - `Torrents_RowActions` and `Torrents_RemoveDialog` are for the seeding row;
>    - `Torrents_Refused` and `AddTorrent_Refused` show "this torrent is already in the list";
>    - `TorrentDetails_Files`, `_Peers` and `_Trackers` are the downloading row: one file,
>      `debian-13.1.0-amd64-DVD-1.iso`, 3.9 GiB, 42 %; peers `203.0.113.17:51413`
>      `qBittorrent 5.1` 1.9 MiB/s, `198.51.100.4:6881` `Transmission 4.1` 1.6 MiB/s,
>      `192.0.2.200:40112` `libtorrent 2.0` 0.8 MiB/s; trackers
>      `udp://tracker.example.org:6969` working, "31 peers", and
>      `http://tracker.example.net/announce` failed, "connection refused";
>    - `TorrentDetails_Error` is the error row; `TorrentDetails_Gone` names no torrent;
>    - `AddTorrent_Magnet` shows
>      `magnet:?xt=urn:btih:e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08&dn=example` and the hash
>      `e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08`; `AddTorrent_File` shows
>      `debian-13.1.0-amd64-DVD-1.iso.torrent`, 148 KiB; `AddTorrent_Invalid` shows the text
>      `https://example.org/file.iso` and "this is a web address, not a magnet link";
>    - the limits: download 5 MiB/s, upload "No limit", active downloads 3;
>      `RemoteClient_Editing` edits the download limit.
>
>    Dates fixed to 2026-12-23; no artboard of this feature shows one.
> 7. **No device chrome**: no status bar, no keyboard, no navigation bar inside the artboard.
> 8. **One canvas page per screen**, artboards in a row in state order, notes beside them for
>    what the picture does not say: what a tap and a long press on a row do, what scrolls,
>    which sentences are the client's own and never rewritten, that the numbers change once a
>    second and a row must not reflow when they do.
> 9. **Hand over the files**, not only the link: the `.dc.html` artboards with `canvas.json`
>    and any images, as a directory.

## What is not asked for

- The system's file picker: it is the platform's.
- Choosing where a torrent is saved, file priorities, the piece order, moving a torrent: none
  is in the first version, so none has a control to draw.
- A light theme, a tablet layout, the other colour seeds and kits the window has.

## What comes back

For each artboard: a reference PNG committed next to the goldens, a Compose fixture of the same
name and size, and a parity number in the pull request. A number above the tolerance comes with
a reason, never with a loosened threshold.
