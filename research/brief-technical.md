# Technical brief: a phone is a remote for a running client

| | |
|---|---|
| Date | 2026-12-23 |
| Repository | existing — `youndie/kachok`, branch `docs/phone-remote-brief`, read at `origin/main` `f118a2e` |
| Platforms | the remote: android phone first, ios phone as a later stage; the pairing side: the desktop window and `kachok serve` |
| Stack | the repository's own: Kotlin Multiplatform, Compose Multiplatform, conventions from sborka — *decided*, see §8 |
| Documentation | `docs/` inside the repository, docs-bootstrap format |
| Status of this document | a branch artefact under `research/` at the repository's root, outside the documentation tree; deleted before the branch merges |

How the sections become documentation: §8 and §10 amend the research document
(`docs/research/research-architecture.md`); §3 feeds the features' business rules; §4 →
`features/`, §5 → `screens/`, §6 → `services/cli.md` §2 and `services/control.md` §2 (this
product has a socket, not a REST API, so there is no `api/` layer), §7 → `services/`; §9 becomes
backlog items in `docs/backlog/`; §11 is a study that rides on the work and is pre-registered by
its first item.

This is a delta. Every sentence about what exists was read from the tree at `f118a2e` and says
where; nothing here is remembered.

## 1. Problem and audience

A person who runs kachok on a computer cannot see or change what it is doing unless they are
sitting at it. The download they started before leaving the room finishes, stalls or fills the
link, and the only way to find out is to walk back. The people this is for are the ones who
installed the desktop client — the only outside users the project has are on Windows — and
anyone who runs `kachok serve` on a machine that stays on.

After this, their phone shows the client's list as it is now and can do what the toolbar does:
add, pause, resume, remove, limit. The phone downloads nothing itself.

## 2. Scope

**In the first version:**

- the running client — the window or `kachok serve` — can be told to accept remotes, and shows
  how to pair one;
- a phone is paired once, by scanning a code the client shows or by typing an address and a
  code, and is remembered by both sides;
- a paired phone can be revoked from the client, and the phone can forget the client;
- the phone shows the torrent list live, with each row's state, progress and rates;
- the phone shows one torrent's files, peers and trackers, read-only;
- the phone adds a magnet link or a `.torrent` file to the client's default directory;
- the phone pauses, resumes, removes, and removes with data, the last behind a confirmation;
- the phone sets the client's download limit, upload limit and number of active downloads;
- the phone says plainly when it is not connected, when a command was refused and in whose
  words, and when its pairing was revoked.

**Out, on purpose:**

- reaching the client from outside the home network — it needs a relay or a forwarded port,
  which is a service with accounts and a different project; a VPN the person already has works
  without this product knowing;
- TLS — the owner's answer of 2026-12-23 is a token per device on a home network; §8 records
  what that does not cover;
- the engine on the phone — that is B-41 and stays a placeholder; the phone is a client of
  `:wire` and has no sockets to peers;
- choosing where a torrent is saved, and moving one — the directory is in the backend's
  filesystem and the phone has no way to browse it;
- file priorities and the piece order from the phone — `:wire` has no request for a file's
  priority today, and the first version adds no engine-facing request;
- a notification when a download completes — it needs work in the background on the device,
  which nothing in this repository has proved;
- a tablet layout, a browser page (B-40, B-87 §4) and the app in a store.

## 3. Domain

| Entity | Identified by | Owned by | Notes |
|---|---|---|---|
| `Backend` | an instance id it generates once and keeps in its configuration directory | the person | the running client, a window or `serve`; has a display name, the machine's host name by default |
| `PairingCode` | its own value | `Backend` | one at a time, single use, expires; exists only in memory |
| `Device` | a device id the backend issues at pairing | `Backend` | a paired remote: display name, token, when it was paired, when it last connected; survives a restart of the backend |
| `Pairing` | the backend's instance id | the phone | what the phone keeps: the backend's addresses, port, name, its own device id and token; one in the first version |
| `Torrent` | info hash, forty lowercase hex characters | `Backend` | `wire.TorrentState`, unchanged |
| `Limits` | — (one per backend) | `Backend` | the three client-wide limits of `wire.Request.SetLimits` that a person sets: download, upload, active downloads |

Tenancy: none. One person, one backend, several of their devices. A device is not a role: every
paired device may do everything the first version offers. That is a decision (§8), and the
reason revocation is in scope.

## 4. Features

The scenarios are *target* — intended behaviour, to be verified against the code before the
feature document is merged as `active`. Refusal texts are the backend's own sentences; the
quoted ones below are design decisions, not observations.

### feature-remote-pairing: a phone is allowed in, and can be shut out

**Overview.** The client accepts remotes only after the person turns that on. It then shows a
code; a phone that presents the code within its lifetime becomes a paired device with a token
of its own, and from then on connects without the person doing anything. The person can see
the paired devices and revoke one.

**Business rules:**

- Accepting remotes is off until turned on, and turning it off closes every remote connection.
- With it off, the client listens on loopback only, exactly as `serve` does today
  (`docs/services/cli.md` §2).
- A connection from anywhere but loopback gets no snapshot and has no request carried out until
  it has presented a valid device token or a valid pairing code.
- A pairing code is used once, expires two minutes after it is shown, and there is one at a
  time; showing a new one cancels the old.
- A token is 256 bits from `SecureRandom`, issued once, and never shown again by the backend.
- Revoking a device closes its connection at once and refuses its token for ever.
- The paired devices survive a restart of the backend; a pairing code does not.
- A connection from loopback is governed by `--origin` as today and needs no token; a
  connection from any other address needs one, whatever its origin.
- The phone keeps one pairing. Forgetting it deletes the token from the phone; the backend
  keeps listing the device until it is revoked there.

**Modules:** `wire`, `control`, `cli`, `ui`, `remote`. **Screens:** screen-remote-settings,
screen-pairing. **Endpoints:** endpoint-remote-socket.

**Scenarios (target):**

- *A phone is paired by scanning* — Given the window with accepting remotes on and a code
  shown, when the phone scans it, then the phone shows the torrent list within two seconds and
  the window lists the device by its name.
- *A phone is paired by typing* — Given the same, when the person types the address and the
  code on the phone, then the result is the same as scanning.
- *An expired code is refused in words* — Given a code shown more than two minutes ago, when a
  phone presents it, then the backend answers `Refused` with "this code has expired; show a new
  one", closes, and lists no new device.
- *A code works once* — Given a code that paired one phone, when a second phone presents it,
  then it is refused in words and no device is listed.
- *An unpaired connection learns nothing* — Given accepting remotes on, when a program connects
  from another machine and sends any request without a token, then it receives no snapshot,
  one `Refused`, and the connection is closed.
- *A revoked phone is told so* — Given a paired phone showing the list, when the device is
  revoked in the window, then the phone's connection closes, its next attempt is answered
  `Refused` with "this device is no longer paired", and the phone returns to pairing.
- *Off means off* — Given accepting remotes turned off, when a paired phone tries to connect,
  then nothing answers on the network address.
- *A restart keeps the devices* — Given a paired phone, when the backend restarts, then the
  phone reconnects without pairing again.
- *`serve` pairs without a window* — Given `kachok serve --remote`, when it starts, then it
  prints the address, the code and the same content as a QR code to the terminal.

### feature-remote-control: the list and the toolbar, in a pocket

**Overview.** A paired phone shows what the client shows — the list, a torrent's details — at
the cadence the socket already has, one snapshot a second, and sends the requests the desktop
toolbar sends.

**Business rules:**

- The phone draws only what a snapshot says; it computes no state of its own. A row's state is
  a pure function of `wire.TorrentState`, and it is the same function for the list and the
  details.
- Totals — the two rates in the header — are the sum over the snapshot's torrents, computed in
  one place.
- A snapshot older than the newest one seen (`Snapshot.sequence`) is dropped.
- When the connection is lost the last snapshot stays on screen, marked as not current, and no
  command can be sent until a newer snapshot arrives.
- A request the backend refuses is shown with the backend's sentence, unedited.
- Remove with data always asks first; remove without data does not delete files.
- A magnet link is checked on the phone before it is sent; a `.torrent` is sent as its bytes.
- A torrent that leaves the snapshot while its details are open closes the details with a
  sentence, not an empty page.
- A limit of zero is no limit, as in `wire.Request.SetLimits`.

**Modules:** `wire`, `control`, `remote`. **Screens:** screen-torrents, screen-torrent-details,
screen-add-torrent, screen-remote-client. **Endpoints:** endpoint-remote-socket.

**Scenarios (target):**

- *The list follows a real download* — Given a torrent downloading from `:swarm`, when the
  phone is connected, then its row's percentage and rates change within two seconds of the
  window's, and the row becomes seeding when the window's does.
- *Pause from the phone is seen in the window* — Given a downloading torrent, when the person
  pauses it on the phone, then the window's row is paused on the next snapshot.
- *A magnet is added from the phone* — Given a valid magnet link pasted on the phone, when it
  is sent, then the torrent appears in both lists, saved to the backend's default directory.
- *A duplicate is refused in the backend's words* — Given a torrent already in the list, when
  the same `.torrent` is added from the phone, then the phone shows the backend's `Refused`
  sentence and the list is unchanged.
- *Remove with data deletes after a confirmation* — Given a completed torrent, when the person
  chooses remove with data and confirms, then the row leaves both lists and the files are gone;
  when they cancel, nothing changes.
- *The network goes away* — Given the phone showing the list, when the backend is stopped, then
  within five seconds the phone marks the list as not current, disables the commands, and
  recovers by itself when the backend is back.
- *A limit set on the phone is the client's limit* — Given no limits, when the person sets the
  download limit to 1 MiB/s on the phone, then the window's settings show it and the total rate
  stays under it.
- *Something that is not a magnet is not sent* — Given text that is not a magnet link, when the
  person tries to add it, then the phone says what is wrong and sends nothing.

## 5. Screens

The screen and state names are written once, here. The artboard, the reference PNG and the
viddik fixture are all `<PascalName>_<State>`.

### screen-remote-settings: Remote control, in the window's settings (`RemoteSettings`)

| | |
|---|---|
| Platforms | desktop |
| Entry | desktop: Settings → Remote control |
| Parent feature | feature-remote-pairing |
| Calls | no API — it reads and changes the backend it is part of |
| Sizes | 744×912, the size of the existing `settings` fixtures (`ui/src/desktopTest`) |
| Source | filled in by the implementer |

| State | Artboard | What is visible |
|---|---|---|
| Off | `RemoteSettings_Off` | the switch off, one sentence on what turning it on allows, nothing else |
| Pairing | `RemoteSettings_Pairing` | the switch on, the address, a QR code, the code as text, the time it has left, "Show a new code", no devices yet |
| Devices | `RemoteSettings_Devices` | the switch on, two paired devices with name, paired date and last connection, a revoke action on each, "Pair another device" |
| RevokeDialog | `RemoteSettings_RevokeDialog` | the devices behind a dialog naming the device, with what revoking does, Revoke and Cancel |
| BindFailed | `RemoteSettings_BindFailed` | the switch on, the system's own error for the port verbatim, no code |

Dark variants: none — the design is dark only (`docs/design/design-tokens.md` §1).

**Actions:** switch → Off ⇄ Pairing or Devices; "Show a new code" → Pairing with a fresh code;
revoke → RevokeDialog → Devices or Pairing; "Pair another device" → Pairing.

### screen-pairing: Pairing (`Pairing`)

| | |
|---|---|
| Platforms | android, ios |
| Entry | android: the start destination when there is no pairing; ios: the same |
| Parent feature | feature-remote-pairing |
| Calls | endpoint-remote-socket (`pair`) |
| Sizes | 390×844 phone |
| Source | filled in by the implementer |

| State | Artboard | What is visible |
|---|---|---|
| Welcome | `Pairing_Welcome` | what this app is in one sentence, where to find the code on the computer, "Scan the code", "Type it instead" |
| Manual | `Pairing_Manual` | an address field, a code field, Pair, a way back |
| Connecting | `Pairing_Connecting` | the address being tried, a progress indicator, Cancel |
| Refused | `Pairing_Refused` | the backend's sentence verbatim, "Try again" |
| Unreachable | `Pairing_Unreachable` | the address that did not answer, that the phone and the computer must be on one network, "Try again" |

Dark variants: none.

**Actions:** "Scan the code" → the system's scanner, which is not an artboard → Connecting;
Pair → Connecting; Connecting → screen-torrents, Refused or Unreachable.

### screen-torrents: Torrents (`Torrents`)

| | |
|---|---|
| Platforms | android, ios |
| Entry | the start destination when there is a pairing |
| Parent feature | feature-remote-control |
| Calls | endpoint-remote-socket (`hello`, snapshots, `pause`, `resume`, `remove`, `removeWithData`) |
| Sizes | 390×844 phone |
| Source | filled in by the implementer |

| State | Artboard | What is visible |
|---|---|---|
| Connecting | `Torrents_Connecting` | the backend's name, a progress indicator, no rows |
| Empty | `Torrents_Empty` | the backend's name, "Nothing here yet", the add action |
| Content | `Torrents_Content` | the backend's name and the two total rates; one row per torrent of §5a with name, state glyph, progress, rates; the add action |
| Stale | `Torrents_Stale` | the same rows dimmed, a docked banner "Not connected — trying again", commands disabled |
| RowActions | `Torrents_RowActions` | a sheet over the list for one row: Pause or Resume, Remove, Remove with data |
| RemoveDialog | `Torrents_RemoveDialog` | the confirmation for remove with data, naming the torrent and saying the files are deleted |
| Refused | `Torrents_Refused` | the list with the backend's sentence docked above it until dismissed |

Dark variants: none.

**Actions:** tap a row → screen-torrent-details; long press or the row's menu → RowActions;
add → screen-add-torrent; the header's menu → screen-remote-client; a revoked token →
screen-pairing in `Refused`.

### screen-torrent-details: One torrent (`TorrentDetails`)

| | |
|---|---|
| Platforms | android, ios |
| Entry | from a row of screen-torrents |
| Parent feature | feature-remote-control |
| Calls | endpoint-remote-socket (snapshots, `pause`, `resume`) |
| Sizes | 390×844 phone |
| Source | filled in by the implementer |

| State | Artboard | What is visible |
|---|---|---|
| Files | `TorrentDetails_Files` | name, state, progress, sizes and rates; the Files tab: each file's path, length and verified share |
| Peers | `TorrentDetails_Peers` | the same header; the Peers tab: address, client, rate |
| Trackers | `TorrentDetails_Trackers` | the same header; the Trackers tab: url, status, the tracker's own message |
| Error | `TorrentDetails_Error` | the header in the error role with `sessionError` verbatim |
| Gone | `TorrentDetails_Gone` | "This torrent was removed", a way back to the list |

Dark variants: none.

**Actions:** tabs switch Files, Peers, Trackers; pause or resume in the header; back →
screen-torrents.

### screen-add-torrent: Add a torrent (`AddTorrent`)

| | |
|---|---|
| Platforms | android, ios |
| Entry | the add action of screen-torrents; android: also a `magnet:` link or a `.torrent` opened with the app — see §10 |
| Parent feature | feature-remote-control |
| Calls | endpoint-remote-socket (`addMagnet`, `addTorrent`) |
| Sizes | 390×844 phone |
| Source | filled in by the implementer |

| State | Artboard | What is visible |
|---|---|---|
| Empty | `AddTorrent_Empty` | a field for a magnet link, "Choose a .torrent file", Add disabled |
| Magnet | `AddTorrent_Magnet` | a valid link in the field, its info hash below it, Add enabled |
| File | `AddTorrent_File` | the chosen file's name and size, Add enabled |
| Invalid | `AddTorrent_Invalid` | the text that is not a magnet link, what is wrong with it, Add disabled |
| Refused | `AddTorrent_Refused` | the backend's sentence verbatim, the input kept |

Dark variants: none.

**Actions:** "Choose a .torrent file" → the system's file picker, not an artboard; Add →
screen-torrents, or Refused.

### screen-remote-client: This client (`RemoteClient`)

| | |
|---|---|
| Platforms | android, ios |
| Entry | the header's menu of screen-torrents |
| Parent feature | feature-remote-control |
| Calls | endpoint-remote-socket (`setLimits`) |
| Sizes | 390×844 phone |
| Source | filled in by the implementer |

| State | Artboard | What is visible |
|---|---|---|
| Content | `RemoteClient_Content` | the backend's name and address; download limit, upload limit, active downloads, each with its value or "No limit"; "Forget this client" |
| Editing | `RemoteClient_Editing` | one limit being edited: a number field with its unit, Set, "No limit" |
| ForgetDialog | `RemoteClient_ForgetDialog` | what forgetting does and that the computer still lists the phone until it is revoked there; Forget and Cancel |

Dark variants: none.

**Actions:** tap a limit → Editing → Content; "Forget this client" → ForgetDialog →
screen-pairing in `Welcome`.

### 5a. Sample data

| Entity | Values |
|---|---|
| `Backend` | name `study-pc`, address `192.168.0.20`, port `6890`; totals 4.3 MiB/s down, 1.9 MiB/s up |
| `PairingCode` | `K7Q2-M4XD`, 1 min 40 s left; the QR code's text `kachok://pair?host=192.168.0.20&port=6890&code=K7Q2M4XD` — sample, the format is the implementer's |
| `Device` | `Pixel 8` — paired 2026-12-20, last connected 2026-12-23 09:14; `iPhone 15` — paired 2026-12-22, last connected 2026-12-22 21:40 |
| `Torrent`, downloading | `debian-13.1.0-amd64-DVD-1.iso`, 3.9 GiB, 42 %, 4.3 MiB/s down, 812 KiB/s up, 31 peers |
| `Torrent`, seeding | `Sintel-2010-1080p-DCP.tar`, 12.4 GiB, 100 %, 0 down, 1.1 MiB/s up, 7 peers |
| `Torrent`, paused | `Лекции по алгоритмам 2024`, 2.1 GiB, 68 %, no rates |
| `Torrent`, checking | `fedora-workstation-45-x86_64.iso`, 2.4 GiB, verified 310 of 1 150 pieces |
| `Torrent`, metadata | info hash `e4f2c1a9d3b7…6f08`, no name, no size |
| `Torrent`, error | `archlinux-2026.09.01-x86_64.iso`, 1.3 GiB, 17 %, `sessionError` "No space left on device" |
| Files of the downloading torrent | `debian-13.1.0-amd64-DVD-1.iso`, 3.9 GiB, 42 % |
| Files of the seeding torrent | `Sintel/reel_1.mxf` 4.1 GiB, `Sintel/reel_2.mxf` 4.2 GiB, `Sintel/audio.mxf` 4.1 GiB, each 100 % |
| Peers of the downloading torrent | `203.0.113.17:51413` `qBittorrent 5.1` 1.9 MiB/s; `198.51.100.4:6881` `Transmission 4.1` 1.6 MiB/s; `192.0.2.200:40112` `libtorrent 2.0` 0.8 MiB/s |
| Trackers of the downloading torrent | `udp://tracker.example.org:6969` — working, "31 peers"; `http://tracker.example.net/announce` — failed, "connection refused" |
| `Limits` | download 5 MiB/s, upload no limit, active downloads 3 |
| Refusal shown in `Torrents_Refused`, `AddTorrent_Refused` | "this torrent is already in the list" |
| Refusal shown in `Pairing_Refused` | "this code has expired; show a new one" |
| Error shown in `RemoteSettings_BindFailed` | `Address already in use: bind` |
| `AddTorrent_Magnet` | `magnet:?xt=urn:btih:e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08&dn=example` |
| `AddTorrent_File` | `debian-13.1.0-amd64-DVD-1.iso.torrent`, 148 KiB |
| `AddTorrent_Invalid` | `https://example.org/file.iso` — "this is a web address, not a magnet link" |
| Subjects of the dialogs | `Torrents_RowActions`, `Torrents_RemoveDialog`: the seeding torrent; `RemoteSettings_RevokeDialog`: `iPhone 15`; `RemoteClient_Editing`: the download limit |
| Today | 2026-12-23 |

The names of the torrents are the ones the `ui` fixtures already draw, where one exists.

## 6. The socket

There is no REST surface. What a remote speaks is the WebSocket `serve` already has and the
JSON of `:wire` (`wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`), plus
three messages. "Tier" is who the connection has proved to be.

### endpoint-remote-socket: the socket a remote connects to

Contract class: `wire: Request`, `wire: Reply`. Service: `control` (moved from `cli`, §7).

| Message | Direction | Tier | Request | Response | Refusals | New? |
|---|---|---|---|---|---|---|
| `pair` | remote → backend | anyone who can reach the port | code, device name | `paired`: device id, token, backend name | code expired or used; accepting remotes off | new |
| `hello` | remote → backend | anyone who can reach the port | device id, token, protocol version | `welcome`: backend name, protocol version; then snapshots | not paired; revoked; version the backend cannot speak | new |
| `snapshot` | backend → remote | paired device; loopback page with an allowed origin | — | `wire.Snapshot`, once a second and once on welcome | — | existing |
| `pause`, `resume` | remote → backend | paired device; loopback | info hash | next snapshot | unknown torrent | existing |
| `remove`, `removeWithData` | remote → backend | paired device; loopback | info hash | next snapshot | unknown torrent | existing |
| `addMagnet`, `addTorrent` | remote → backend | paired device; loopback | link, or bytes as base64; a remote sends no directory | next snapshot | already in the list; not a torrent; not a magnet | existing |
| `setLimits` | remote → backend | paired device; loopback | the three limits, null leaves one as it is | next snapshot | a negative value | existing |
| `recheck`, `announce`, `sequential`, `move` | remote → backend | loopback only in the first version | as today | as today | from a paired device: "not available to a remote" | existing, newly restricted |

Wire conventions, once: JSON through `kotlinx.serialization` with `encodeDefaults` on (as
`docs/services/cli.md` §2 says and why); a refusal is `Reply.Refused` with the request's name
and a sentence, never silence; a connection that has not said `pair` or `hello` within five
seconds is closed; ordering is `Snapshot.sequence`, never a clock.

## 7. Modules and services

| Module | Role | Stack | Storage / config | Depends on | Publishes | New or existing |
|---|---|---|---|---|---|---|
| `wire` | the contract: snapshot, requests, replies; gains `pair`, `hello` and their replies | KMP; `jvm()` today, plus `android` when `remote` exists and `ios` at its stage | — | serialization | — | existing, extended |
| `control` | the ways in that are not a window; gains the socket and its backend, the device registry and the remote listener | Kotlin JVM, JDK 25 | `<config>/remote/`: the instance id and one record per device, readable by the user only | `engine`, `wire` | nothing; linked into `cli` and `ui` | existing, extended |
| `cli` | `serve` keeps its contract and gains `--remote`; the socket's code leaves for `control` | Kotlin JVM | — | `control` | the run-time image | existing, changed |
| `ui` | the window; gains Settings → Remote control | Compose Multiplatform, `jvm("desktop")` | the switch in the stored preferences | `control` | installers | existing, extended |
| `remote` | the phone's app: screens, state holders, the socket client | Compose Multiplatform: `android`, a `jvm("desktop")` target that exists for viddik fixtures and for running the app on a desk, `ios` at its stage | the pairing, in the platform's protected storage | `wire` only | an APK; an iOS app at its stage | new |

`remote` does not depend on `engine` or `ui`: `engine` has one `jvm()` target on JDK 25
(`engine/build.gradle.kts`, `gradle.properties` `sborka.jvmFloor=25`) and `ui`'s common code
is written against the engine's types (B-80, "the UI cannot be more common than the engine it
drives").

Deploy: the window and `serve` ship as they do. Where a person gets the APK is not decided —
§10.

## 8. Decisions and hypotheses

| Decision / claim | Why | Verified against / *hypothesis* |
|---|---|---|
| The remote is a client of `:wire`, not the engine on a phone | the engine is JVM-only and B-41 is a placeholder; `:wire` was written for a client that "may not be on the machine the backend runs on" | the class comment of `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`; `docs/backlog/B-41-android-and-ios-targets.md` |
| `kachok serve` is a WebSocket on `127.0.0.1` only, no authentication, origins opt-in | — (existing behaviour) | `docs/services/cli.md` §2 |
| The window serves no socket today; the socket's code is in `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/` | — (existing behaviour) | `git ls-tree` at `f118a2e`: `serve/Backend.kt`, `Serve.kt`, `WebSocket.kt`, `WebSocketServer.kt` |
| The listener serves both the window and `serve`, from `control`, over a `TorrentSet` it does not own | owner's answer, 2026-12-23; the same cut B-117 made for MCP, and `ui` may not depend on `cli` | `docs/services/control.md` §1 |
| Pairing by a QR code, a token per device, no TLS, home network | it is the least that makes a network address safe to open, and a token per device is what can be revoked | the owner's answer, 2026-12-23 |
| What that does not cover: anyone who can read the network's traffic reads the token and the list, and anyone who can alter it can send commands | it is the price of no TLS and is to be written into `control.md` as the lock's security paragraph is | follows from cleartext; *hypothesis* until the listener's item states it against the code |
| Authentication arrives before the bind address does | B-87 §3 rejects "the loopback decision with a `--bind` flag on it" in advance | `docs/backlog/B-87-a-server-with-a-web-face.md` §3 |
| Every paired device may do everything a remote may do | one person; a role per device is a second product | *hypothesis* — a default taken in this brief; the owner was not asked |
| `recheck`, `announce`, `sequential`, `move` and a save directory are refused to a remote | none has a control on the phone; `move` and a directory name paths the phone cannot see | the reason is read from `Protocol.kt`: `Move.directory` and `AddTorrent.directory` are "in the backend's own filesystem"; the refusal itself is *hypothesis* — a default taken in this brief |
| Android first, iOS as its own stage with the same code | an emulator and viddik's Android matrix exist today; iOS adds a second build host to every acceptance | the owner's answer, 2026-12-23 |
| A code lives two minutes and there is one at a time; a connection has five seconds to say `pair` or `hello`; a token is 256 bits | short enough to read off a screen once, long enough to type | *hypothesis* — defaults taken in this brief |
| The socket stays hand-rolled; no server stack enters the run-time image | the image's module list is guarded by `scripts/verify_runtime_image.sh` | `docs/backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md`, "The codec, and why it is written here" |
| Kotlin 2.5.0, Compose Multiplatform 1.13.0, AGP 9.5.3, from sborka's catalog | the repository takes its compiler and Compose from sborka `0.5.0.162` | `gradle/libs.versions.toml` at `f118a2e`; sborka's catalog on its `origin/main` — which of its two catalog files this build receives is *hypothesis* |
| The phone's socket client is Ktor's WebSocket client | it is multiplatform and in sborka's catalog | *hypothesis* — the catalog lists `ktor`; that its client engine handles a 1 Hz JSON stream on Android and iOS is not checked |
| Android refuses cleartext `ws://` unless the app's network security configuration allows it | the home-network decision means `ws://` | *hypothesis* — read the Android documentation for the target API before the `remote` module item |
| iOS asks for local-network permission and restricts cleartext | the same | *hypothesis* — for the iOS stage |
| A QR code can be drawn in the window and in a terminal without a new dependency in the run-time image | the image is measured | *hypothesis* — an encoder is a few hundred lines or a library; decide in the item |
| The phone scans a QR code through a platform scanner behind one `expect` | typing is always available, so the scanner is a convenience | *hypothesis* — which scanner on Android, and whether it needs the camera permission |
| Fonts: Source Serif 4, Archivo with its Onest Cyrillic companion, JetBrains Mono | references and goldens must share families; these are the window's | `docs/design/design-tokens.md` §2 |
| The phone is dark only, in the Material kit's default seed | the design is dark and the seed is its hand-written reference | `docs/design/design-tokens.md` §1 |
| The desktop calibration's heights do not apply to the phone | 28 dp rows and a 24 dp status bar are "desktop numbers" by the design's own words | `docs/design/design-tokens.md` §3 |
| Screenshot parity and the edit loop: viddik 0.10.0 (`viddikDesignParity`, `viddikLoop`) | the client items are accepted against the design, and §11 measures the loop | `youndie/viddik@7f14e22f612af0db407ae6cf32231dcae65fc012!/docs/loop.md`, tag `v0.10.0`; this repository pins `0.9.1.81` |
| docs-bootstrap v0.5.0: an analysis sheet per feature before its items, a walk as its last item | §11 measures both | `youndie/docs-bootstrap@6f8b941500dd7cfd92651169c77b7d3bbd841fda!/templates/analysis.md` and `SKILL.md` §7 beside it, tag `v0.5.0`; this repository pins `v0.4.2` |
| Mutation testing through `io.github.youndie.sborka.mutation` | `wire` already applies it | `wire/build.gradle.kts` at `f118a2e` |

## 9. Backlog seeds

Ordered by dependency. The seeds of the second feature are provisional: docs-bootstrap fills
the analysis sheet for one feature at a time, just before its work, and that sheet is allowed
to change them.

| Stage id | Stage | What it is |
|---|---|---|
| `remote-0-ground` | Remote 0 — The ground | The study is pre-registered and the tools it measures are the versions it names. |
| `remote-1-door` | Remote 1 — The door | A client that accepts remotes refuses everything unpaired; a phone can be paired and revoked; walked. |
| `remote-2-control` | Remote 2 — The list in a pocket | A paired phone shows the list and does what the toolbar does; walked. |
| `remote-3-out` | Remote 3 — Out of the repository | A person can install it; the study has its verdicts; iOS. |

| # | Title | Priority | Size | Stage | Feature | Blocked by | Acceptance |
|---|---|---|---|---|---|---|---|
| 1 | study: the pipeline study is pre-registered and its ledger exists | P1 | S | `remote-0-ground` | — | — | §11's questions, thresholds and stop rules are frozen before any item of stage 1 starts; an item template carries the ledger fields; each harness has failed once on purpose |
| 2 | tooling: docs-bootstrap v0.5.0 and viddik 0.10.0 | P1 | S | `remote-0-ground` | — | — | `make check` passes at v0.5.0; `viddik show "main - window"` answers `rendered` for `:ui`; `viddikVerify` passes on the unchanged goldens |
| 3 | control: the socket and its backend move from `:cli` to `:control` | P1 | M | `remote-1-door` | feature-remote-pairing | 1 | `kachok serve` behaves as `cli.md` §2 says; the socket's and the backend's tests pass from their new module; the run-time image's module list is unchanged |
| 4 | wire: `pair`, `hello`, their replies and a protocol version | P1 | S | `remote-1-door` | feature-remote-pairing | 1 | the messages round-trip through JSON; an unknown version is a refusal in words; `:wire:mutationTest` leaves no survivor in the new code |
| 5 | control: the device registry — codes, tokens, revocation, on disk | P1 | M | `remote-1-door` | feature-remote-pairing | 4 | a code works once and expires; a token survives a restart and a revoked one does not; a record another user cannot read; no surviving mutant in the registry |
| 6 | control: the listener refuses everything unpaired | P1 | M | `remote-1-door` | feature-remote-pairing | 3, 5 | from another address, no snapshot and no request before a valid `hello`; with accepting remotes off nothing listens beyond loopback; a revoked device's connection closes; a refusal and a silent backend are each a sentence the caller reads |
| 7 | cli: `serve --remote` turns the listener on and prints how to pair | P2 | S | `remote-1-door` | feature-remote-pairing | 6 | the address, the code and a QR code are on the terminal; a phone pairs with what was printed |
| 8 | design: references for `RemoteSettings_*` and `Pairing_*` | P1 | S | `remote-1-door` | feature-remote-pairing | — | one PNG per artboard of §5, at the sizes of §5 |
| 9 | ui: Settings → Remote control in the window | P1 | M | `remote-1-door` | feature-remote-pairing | 2, 6, 8 | the switch turns the listener on and off; a code is shown and renewed; a device is listed and revoked; a port that cannot be bound is the system's own sentence; `viddikDesignParity` within tolerance for every `RemoteSettings_*` |
| 10 | remote: the module — targets, theme, fonts, the socket client, fixtures at 390×844 | P1 | L | `remote-1-door` | feature-remote-pairing | 2, 4 | the app starts on an Android emulator and on a desk; `:wire` has the target `remote` needs; one fixture renders through `viddikLoop` |
| 11 | remote: the pairing screen, by scanning and by typing | P1 | M | `remote-1-door` | feature-remote-pairing | 6, 8, 10 | each scenario of feature-remote-pairing that names the phone passes against a real backend; a refused code and an unreachable address are sentences; parity for every `Pairing_*` |
| 12 | walk: feature-remote-pairing on the running window, `serve` and an emulator | P1 | S | `remote-1-door` | feature-remote-pairing | 7, 9, 11 | every control pressed and every state reached as the person at the computer and as the person with the phone, one command refused and one made with the backend down; what it found is filed as items |
| 13 | design: references for `Torrents_*`, `TorrentDetails_*`, `AddTorrent_*`, `RemoteClient_*` | P1 | M | `remote-2-control` | feature-remote-control | — | one PNG per artboard of §5, at 390×844 |
| 14 | remote: the list — rows, totals, the stale state, row actions | P1 | L | `remote-2-control` | feature-remote-control | 12, 13 | the list follows a real download from `:swarm`; pause, resume, remove and remove with data reach the window; a lost connection is `Stale` and recovers; the row-state function has no surviving mutant; parity for every `Torrents_*` |
| 15 | remote: one torrent's details | P2 | M | `remote-2-control` | feature-remote-control | 14 | files, peers and trackers are the snapshot's; a torrent removed elsewhere closes the page with a sentence; parity for every `TorrentDetails_*` |
| 16 | remote: adding a magnet and a `.torrent` | P1 | M | `remote-2-control` | feature-remote-control | 14 | both reach the backend's default directory; text that is not a magnet is not sent; a duplicate is the backend's sentence; no surviving mutant in the link check; parity for every `AddTorrent_*` |
| 17 | remote: this client — the limits, forgetting | P2 | M | `remote-2-control` | feature-remote-control | 14 | a limit set on the phone is in the window's settings; zero is no limit; forgetting returns to pairing and deletes the token; parity for every `RemoteClient_*` |
| 18 | walk: feature-remote-control on the running window and an emulator | P1 | S | `remote-2-control` | feature-remote-control | 15, 16, 17 | as #12, for the second feature |
| 19 | distribution: an installable APK from `distributions.yml` | P2 | M | `remote-3-out` | — | 18 | a release carries an APK a person can install; the README says where it is and what it is signed with |
| 20 | study: the verdicts | P1 | S | `remote-3-out` | — | 18 | one verdict per question of §11 from the ledger and the raw logs: green, grey, red or not measured |
| 21 | ios: targets for `:wire` and `:remote`, the app on a simulator, a walk | P3 | L | `remote-3-out` | — | 18 | both features' phone scenarios pass on an iOS simulator; what the walk found is filed |

## 10. Open questions

- [ ] Where a person gets the APK, and what signs it — the owner. Until answered, #19 has no
      acceptance anybody can meet.
- [ ] The listener's default port, and whether the person may change it — the owner; `6890` in
      §5a is sample data, not a proposal checked against anything.
- [ ] Whether a `magnet:` link or a `.torrent` opened on the phone starts the app at
      screen-add-torrent in the first version — the owner. It is the gesture a phone makes
      natural and it is an Android manifest entry plus a second entry into one screen.
- [ ] What a magnet without metadata looks like on the wire — the implementer of #14.
      `TorrentState` has no field that says "no metadata yet"; the window knows it from the
      engine's own types.
- [ ] Whether the phone's theme is `ui`'s `theme` package moved to a module both can depend on,
      or its own — the implementer of #10. It depends on whether that package imports anything
      of the engine, which was not read for this brief.
- [ ] The minimum Android version — the implementer of #10, from what Compose Multiplatform
      1.13.0 and the chosen scanner require.
- [ ] What the backend's name is on a machine whose host name is `localhost` or unset — the
      analysis sheet of feature-remote-pairing.

## 11. The study that rides on this work

Three tools changed on the day this brief was written, and each makes a claim this work can
test on itself. The study adds a ledger, not code. It is pre-registered by seed #1 with
`research-method:measurement-study` — what follows is the draft that seed freezes, and a
number collected before the freeze does not count.

| # | Question | What is recorded | Proposed threshold |
|---|---|---|---|
| RQ1 | Of the gaps of a feature — an owner missing, two places disagreeing, a life cycle or a refusal nobody decided — how many did the analysis sheet name before the items were written, how many did the walk find, and how many surfaced later? | every gap item carries `found_by`: `analysis`, `walk`, `review`, `ci`, `user`; the sheet's open cells are counted when it is filled | green: the sheet named at least 40 % of all gaps known when #20 is written, on both features; red: under 20 % on either. docs-bootstrap's own study found 38 % and 58 % in retrospect and left the prospective question open |
| RQ2 | What does the walk find that the sheet and the tests did not? | per walk: minutes spent, items opened, and for each whether a test or the sheet could have named it | no threshold — the walk's effect "was not measured" upstream; this is its first count. Reported as counts, and as *not measured* if a walk was skipped |
| RQ3 | How long is edit → picture for an agent with `viddikLoop`, against `viddikRecord --component … --force` on the same fixture? | `time` from `answer.json` for every `show`; a `viddikRecord` of the same fixture interleaved every tenth `show`, on the same machine, with what else the machine was doing | green: the loop's median is at most half the record's; red: not below it. viddik's own table says 0.57 s against 1.65 s on an idle machine |
| RQ4 | Does the loop ever show an old picture? | at the end of every item, each fixture the item touched is recorded with `viddikRecord` and compared with the loop's last picture, byte for byte | green: zero differences; red: one |
| RQ5 | What do surviving mutants buy? | per item: mutants, survivors at the first `mutationTest`, tests added because of one, defects in product code found that way, wall time | no threshold; counts, with the wall time as the price |

Stop rules, proposed: an item whose ledger was not filled when it merged is *not measured* and
is never reconstructed from memory; two such items in a row end the study for that question;
the ledger may cost ten minutes an item and no more.

What this cannot show: there is no arm without the sheet, without the loop or without the
mutants — it is one project, built once. RQ1 is a share, not an effect; RQ3 is the only
comparison with a control in it.
