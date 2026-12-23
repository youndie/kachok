---
id: feature-remote-pairing
title: A phone is allowed in, and can be shut out
type: feature
status: draft
owner: unassigned
involved_services:
  - control
  - cli
  - ui
  - remote
client_entries:
  - screen-remote-settings
  - screen-pairing
api: []
tags: [phone-remote, security]
---

# A phone is allowed in, and can be shut out

> **Target.** Nothing here is built. The items are the `remote-1-door` stage of
> [the backlog](../../backlog.md); the reasons are research
> [D17 and D18](../research/research-architecture.md#d17-a-phone-is-a-client-of-wire-and-the-socket-moves-to-control).
> `api: []` because this product has a socket and not a REST surface: the messages are
> [control](../services/control.md) §2.

## 1. Overview

The client accepts remotes only after the person turns that on. It then shows a code; a phone that
presents the code within its lifetime becomes a paired device with a token of its own, and from then
on connects without the person doing anything. The person can see the paired devices and revoke one.

| Entity | Identified by | Owned by | What it is |
|---|---|---|---|
| Backend | an instance id it generates once and keeps in its configuration directory | the person | the running client, a window or `serve`; has a display name, the machine's host name by default |
| Pairing code | its own value | the backend | one at a time, single use, expires; exists only in memory |
| Device | a device id the backend issues at pairing | the backend | a paired remote: display name, token, when it was paired, when it last connected |
| Pairing | the backend's instance id | the phone | what the phone keeps: the backend's address, port and name, its own device id and token; one in the first version |

Nobody has an account and a device is not a role: every paired device may do everything a remote may
do, which is why revocation is part of the feature (research D19).

## 2. Business rules

**The switch**

* Accepting remotes is off until turned on, and turning it off closes every remote connection.
* It is remembered: a client that starts with it on listens before any window is drawn, hidden in the
  tray included.
* With it off nothing listens beyond loopback: `serve` keeps the loopback socket it has today, and
  the window opens no socket that speaks this contract at all.
* Off is not a way to revoke. The devices stay paired and connect again when it is turned on.
* The switch is the window's and `--remote` is one run of `serve`'s; neither writes the other. A
  window whose switch is off and that takes the engine from a `serve --remote` ends that phone's
  connection, and the phone sees what off always looks like.

**The address**

* The port is the same at every start. It is kept beside the instance id, and a port that is taken is
  an error in the system's words and not a reason to take another: the phones know this one.
* The addresses are the computer's private IPv4 addresses on interfaces that are up, read again each
  time a code is shown. A computer with none shows no code and says why.
* The port is never mapped on the router (research D18).

**Who is let in**

* The listener a connection arrived at decides, not the address it came from. The network listener
  asks everybody for a token or a code, this computer's own programs included; `serve`'s loopback
  socket is a separate one, governed by `--origin` as today. *This used to say that a connection from
  loopback needs no token wherever it arrives; it cannot, because a proxy or an emulator on the
  computer would then turn a stranger into the owner.*
* Until it has presented a valid token or code a connection gets no snapshot and has no request
  carried out, and it has five seconds.
* A code is eight characters of an alphabet without look-alikes; case, spaces and the dash do not
  matter. It is used once, expires two minutes after it is shown, and there is one at a time; showing
  a new one cancels the old.
* In the window a code lives only while it can be seen: at zero a new one takes its place, and when
  the section leaves the screen it is cancelled.
* Five wrong codes cancel the one that is shown.
* A token is 256 bits from `SecureRandom`, issued once, and never shown again by the backend, which
  keeps only its SHA-256.

**The devices**

* A phone is a device from its first `hello`, not from the answer to `pair`: an answer lost on the
  way leaves a used code and no device.
* A phone that is paired again with the same client replaces its own record.
* Revoking a device closes its connection at once and refuses its token for ever. It deletes the
  record, so a revoked device and one that never existed are told the same.
* The paired devices survive a restart of the backend; a pairing code does not. A record that cannot
  be read costs that device its pairing and nobody else's.
* One connection per device; a newer one closes the older.

**The phone**

* It keeps one pairing. Forgetting it deletes the token from the phone; the backend keeps listing the
  device until it is revoked there.
* Only "no longer paired" deletes the pairing. A version it cannot speak, or a silence, does not.
* It gives the backend five seconds to connect and answer, over all the addresses together.
* When the remembered address has not answered for half a minute it offers to pair again; the old
  pairing stays until the new one is made.

Every number above, and every rule after the brief's own nine, is a default nobody has confirmed: the
brief's (research D18) and those of this feature's analysis of 2026-12-23.

## 3. Flow

1. The person turns accepting remotes on. The listener binds, a code is made, the screen shows the
   addresses, the QR code and the code.
2. The phone connects to every address it was given and stays with the first that answers. It sends
   `pair` with the code, its name, its protocol version and, if it has one, its old device id. The
   backend answers `paired` with a device id, a token and its own name.
3. The phone sends `hello` on the same connection. The device is listed, `welcome` and snapshots
   follow.
4. From then on the phone connects and sends `hello` with the device id, the token and its version.
5. Revoked, the phone is closed at once, and its next `hello` is refused in words.

## 4. Code anchors

What exists, and is where the work starts. The new code is named by the items that write it.

| Module | Code |
|---|---|
| wire | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` — the contract the four new messages join |
| cli | `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/` — the socket and its backend, before they move |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/ConfigDirectory.kt` — where the devices will be kept |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/SingleInstance.kt` — the other secret this client keeps, and how |
| ui | `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/Settings.kt` — the screen the section joins |

## 5. Scenarios (BDD / test cases)

All of them are *target*. A refusal in quotation marks is a design decision and not an observation.

### Scenario: A phone is paired by scanning
* **Given:** the window with accepting remotes on and a code shown.
* **When:** the phone scans it.
* **Then:** the phone shows the client it is paired with within two seconds, and the window lists the
  device by its name.
* **Note:** the brief says "shows the torrent list". The list is an item of the next stage; until it
  exists this is accepted against the page that stands in for it, and again after.

### Scenario: A phone is paired by typing
* **Given:** the window with accepting remotes on and a code shown.
* **When:** the person types the address and the code on the phone.
* **Then:** the result is the same as scanning.

### Scenario: An expired code is refused in words
* **Given:** a code shown more than two minutes ago.
* **When:** a phone presents it.
* **Then:** the backend answers `Refused` with "this code has expired; show a new one", closes, and
  lists no new device.

### Scenario: A code works once
* **Given:** a code that paired one phone.
* **When:** a second phone presents it.
* **Then:** it is refused in words and no device is listed.

### Scenario: A mistyped code is refused in words
* **Given:** a code shown.
* **When:** a phone presents another one.
* **Then:** the backend answers `Refused` with "this is not the code on the screen; check it and try
  again", and the code that is shown is still good.

### Scenario: Guessing cancels the code
* **Given:** a code shown.
* **When:** five wrong ones have been presented.
* **Then:** the code that was shown is refused too, and the window shows a new one.

### Scenario: A code that runs out in view is replaced
* **Given:** the window showing a code.
* **When:** its two minutes pass and nobody has used it.
* **Then:** the window shows a new one, and the old one is refused as expired.

### Scenario: This computer's own programs need a token on the network port
* **Given:** accepting remotes on.
* **When:** a program on the same computer connects to the network port and sends a request.
* **Then:** it is refused like any other unpaired connection.

### Scenario: An unpaired connection learns nothing
* **Given:** accepting remotes on.
* **When:** a program connects from another machine and sends any request without a token.
* **Then:** it receives no snapshot, one `Refused`, and the connection is closed.

### Scenario: A revoked phone is told so
* **Given:** a paired phone showing the list.
* **When:** the device is revoked in the window.
* **Then:** the phone's connection closes, its next attempt is answered `Refused` with "this device
  is no longer paired", and the phone returns to pairing.

### Scenario: Off means off
* **Given:** accepting remotes turned off.
* **When:** a paired phone tries to connect.
* **Then:** nothing answers on the network address.

### Scenario: A restart keeps the devices
* **Given:** a paired phone.
* **When:** the backend restarts.
* **Then:** the phone reconnects without pairing again.

### Scenario: serve pairs without a window
* **Given:** `kachok serve --remote`.
* **When:** it starts.
* **Then:** it prints the address, the code and the same content as a QR code to the terminal.

## 6. Out of scope

* Reaching the client from outside the home network. A VPN the person already has works without this
  product knowing.
* TLS; what that leaves open is research D18.
* Finding the computer by itself, and IPv6 addresses.
* A role per device.
