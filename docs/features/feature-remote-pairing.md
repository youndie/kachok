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

* Accepting remotes is off until turned on, and turning it off closes every remote connection.
* With it off nothing listens beyond loopback: `serve` keeps the loopback socket it has today, and
  the window opens no socket that speaks this contract at all.
* A connection from anywhere but loopback gets no snapshot and has no request carried out until it
  has presented a valid device token or a valid pairing code.
* A pairing code is used once, expires two minutes after it is shown, and there is one at a time;
  showing a new one cancels the old.
* A token is 256 bits from `SecureRandom`, issued once, and never shown again by the backend.
* Revoking a device closes its connection at once and refuses its token for ever.
* The paired devices survive a restart of the backend; a pairing code does not.
* A connection from loopback is governed by `--origin` as today and needs no token; a connection
  from any other address needs one, whatever its origin.
* The phone keeps one pairing. Forgetting it deletes the token from the phone; the backend keeps
  listing the device until it is revoked there.

Two minutes, five seconds and 256 bits are defaults nobody has confirmed (research D18).

## 3. Flow

1. The person turns accepting remotes on. The listener binds, a code is made, the screen shows the
   address, the QR code and the code.
2. The phone connects, sends `pair` with the code and its name. The backend answers `paired` with a
   device id, a token and its own name, and lists the device.
3. From then on the phone connects and sends `hello` with the device id, the token and its protocol
   version; the backend answers `welcome` and snapshots follow.
4. Revoked, the phone is closed at once, and its next `hello` is refused in words.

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
* **Then:** the phone shows the torrent list within two seconds, and the window lists the device by
  its name.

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
* A role per device.
