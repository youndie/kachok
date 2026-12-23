---
id: feature-remote-pairing
title: A phone is allowed in, and can be shut out
type: feature
status: active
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

`api: []` because this product has a socket and not a REST surface: the messages are
[control](../services/control.md) §2. The reasons are research
[D17 and D18](../research/research-architecture.md#d17-a-phone-is-a-client-of-wire-and-the-socket-moves-to-control).

## 1. Overview

The client accepts remotes only after the person turns that on. It then shows a code; a phone that
presents the code within its lifetime becomes a paired device with a token of its own, and from then
on connects without the person doing anything. The person can see the paired devices and revoke one.

What a paired phone shows is one page: the computer, how the connection stands, and how many torrents
there are. The list itself is [B-207](../backlog/B-207-the-list-on-the-phone.md).

| Entity | Identified by | Owned by | What it is |
|---|---|---|---|
| Backend | an instance id it generates once and keeps in its configuration directory | the person | the running client, a window or `serve`; its display name is the machine's host name, or its address where that says nothing |
| Pairing code | its own value | the backend | one at a time, single use, expires; exists only in memory |
| Device | a device id the backend issues at pairing | the backend | a paired remote: display name, token, when it was paired, when it last connected |
| Pairing | the backend's instance id | the phone | what the phone keeps: the backend's addresses, port and name, its own device id and token; one in this version |

Nobody has an account and a device is not a role: every paired device may do everything a remote may
do, which is why revocation is part of the feature (research D19).

## 2. Business rules

**The switch**

* Accepting remotes is off until turned on, and turning it off closes every remote connection.
* It is remembered: a client that starts with it on listens, hidden in the tray included.
* With it off nothing listens beyond loopback: `serve` keeps its loopback socket, and the window
  opens no socket that speaks this contract at all.
* Off is not a way to revoke. The devices stay paired and connect again when it is turned on. One is
  revoked while it is off all the same, in the window and with `kachok remote revoke`, and with no client
  running at all.
* The switch is the window's and `--remote` is one run of `serve`'s; neither writes the other.
* A window that takes the engine from a `serve --remote` ends that phone's connection. With its switch
  on the phone is back by itself; with it off the phone sees what off always looks like.

**The address**

* The port is the same at every start, 6890 unless `<config>/remote/instance.properties` says another.
  A port that is taken is an error in the system's words and not a reason to take another: the phones
  know this one.
* The addresses are the computer's private IPv4 addresses on interfaces that are up, read again each
  time a code is shown. A computer with none shows no code and says why.
* The port is never mapped on the router (research D18).

**Who is let in**

* The listener a connection arrived at decides, not the address it came from. The network listener
  asks everybody for a token or a code, this computer's own programs included; `serve`'s loopback
  socket is a separate one, governed by `--origin`.
* Until it has presented a valid token or code a connection gets no snapshot and has no request
  carried out, and it has five seconds.
* A code is eight characters of an alphabet without look-alikes; case, spaces and the dash do not
  matter. It is used once, expires two minutes after it is shown, and there is one at a time; showing
  a new one cancels the old.
* In the window a code lives only while it can be seen: at zero a new one takes its place, and when
  its row leaves the screen it is cancelled. `serve` prints one when it starts, and `kachok remote code`
  asks for the next.
* Five wrong codes cancel the one that is shown.
* A token is 256 bits from `SecureRandom`, issued once, and never shown again by the backend, which
  keeps only its SHA-256.

**The devices**

* A phone is a device from its first `hello`, not from the answer to `pair`: an answer lost on the
  way leaves a used code and no device.
* A phone that pairs again while it still has a pairing replaces its own record. One that has forgotten
  the client has no id to say, and is a second row until the first is revoked.
* Revoking a device closes its connection at once and refuses its token for ever. It deletes the
  record, so a revoked device and one that never existed are told the same.
* The paired devices survive a restart of the backend; a pairing code does not. A record that cannot
  be read costs that device its pairing and nobody else's.
* One connection per device; a newer one closes the older.

**The phone**

* It keeps one pairing. Forgetting it deletes the token from the phone; the backend keeps listing the
  device until it is revoked there.
* It is connected while the app can be seen, and not after.
* Only "no longer paired" deletes the pairing. A version it cannot speak, or a silence, does not.
* It gives the backend five seconds to connect and answer, over all the addresses together.
* When the backend has not answered for half a minute it offers to pair again; the old pairing stays
  until the new one is made.

The owner confirmed the port, 6890, on 2026-12-23. The other numbers are defaults nobody has confirmed: the brief's
(research D18) and those of this feature's analysis of the same day.

## 3. Flow

1. The person turns accepting remotes on. The listener binds, a code is made, the screen shows the
   addresses, the QR code and the code.
2. The phone connects to every address it was given and stays with the first that answers. It sends
   `pair` with the code, its name, its protocol version and, if it has one, its old device id. The
   backend answers `paired` with a device id, a token and its own name.
3. The phone sends `hello` on the same connection. The device is listed, `welcome` and snapshots
   follow, and the phone keeps the pairing.
4. From then on the phone connects and sends `hello` with the device id, the token and its version.
5. Revoked, the phone is closed at once, and its next `hello` is refused in words.

## 4. Code anchors

| Module | Code |
|---|---|
| wire | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` — `Pair`, `Hello`, `Paired`, `Welcome` and the reasons of a `Refused` |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/remote/` — the listener, the codes, the devices, the addresses and the QR code |
| cli | `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/` — `serve --remote` and `kachok remote` |
| ui | `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/RemoteControl.kt` — what decides the window's section |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` — what the phone shows and keeps |
| remote | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/net/BackendClient.kt` — how it asks, waits and asks again |

## 5. Scenarios (BDD / test cases)

The class of a test is named once with its module; the package follows from the anchors above. *Manual* is what only a
phone and a computer together show, and what the last walk through it found is in
[B-205](../backlog/B-205-the-walk-through-pairing.md).

### Scenario: A phone is paired by scanning
* **Given:** the window with accepting remotes on and a code shown.
* **When:** the phone scans it.
* **Then:** the phone shows the computer it is paired with within two seconds, and the window lists the
  device by its name.
* **Automated:** in halves. `ui RemoteSectionTest#aCameraReadsTheCodeInEverySkin` reads the code back from
  the window's picture, `remote RemoteModelTest#aCodeThatWasScannedIsAskedForAtEveryAddressInIt` takes it from
  there. The camera between them is manual.

### Scenario: A phone is paired by typing
* **Given:** the window with accepting remotes on and a code shown.
* **When:** the person types the address and the code on the phone, capitals, dash and port or not.
* **Then:** the result is the same as scanning.
* **Automated:** `remote RemoteModelTest#anAddressMayHaveAPortAndMayNot`,
  `control PairingCodesTest#caseSpacesAndDashesDoNotMatter`,
  `control RemoteListenerTest#aPhoneWithTheCodeIsLetInAndSentTheState` and
  `ui RemoteControlTest#aPairedPhoneAppearsByItselfAndIsConnectedWhileItIs`

### Scenario: An expired code is refused in words
* **Given:** a code shown more than two minutes ago.
* **When:** a phone presents it.
* **Then:** the backend answers `Refused` with "this code has expired; show a new one", closes, and
  lists no new device.
* **Automated:** `control RemoteListenerTest#aRefusedCodeSaysWhichItWas` and
  `control PairingCodesTest#aCodeLivesTwoMinutesAndNotLonger`

### Scenario: A code works once
* **Given:** a code that paired one phone.
* **When:** a second phone presents it.
* **Then:** the backend answers "this code has already been used; show a new one" and no device is listed.
* **Automated:** `control RemoteListenerTest#aRefusedCodeSaysWhichItWas` and
  `control PairingCodesTest#ofTwoPhonesAtOnceOneIsLetIn`

### Scenario: A mistyped code is refused in words
* **Given:** a code shown.
* **When:** a phone presents another one.
* **Then:** the backend answers `Refused` with "this is not the code on the screen; check it and try
  again", the phone shows that sentence, *Try again* leads back to what was typed, and the code that is
  shown is still good.
* **Automated:** `control RemoteListenerTest#aRefusedCodeSaysWhichItWas` and
  `remote RemoteModelTest#aRefusalIsShownWordForWordAndLeadsBackToWhereItWasTriedFrom`

### Scenario: Guessing cancels the code
* **Given:** a code shown.
* **When:** five wrong ones have been presented.
* **Then:** the code that was shown is refused too, and the window shows a new one.
* **Automated:** `control PairingCodesTest#fiveWrongCodesCancelTheOneThatIsShown` and
  `ui RemoteControlTest#aCodeThatWasGuessedAtIsFollowedByAnother`

### Scenario: A code that runs out in view is replaced
* **Given:** the window showing a code.
* **When:** its two minutes pass and nobody has used it.
* **Then:** the window shows a new one, and the old one is refused as expired.
* **Automated:** `ui RemoteControlTest#aCodeThatRanOutIsFollowedByAnother`

### Scenario: A code nobody sees opens nothing
* **Given:** the window showing a code.
* **When:** its row is scrolled away, the settings are left, or the window goes to the tray.
* **Then:** a phone that presents it is told that it has expired.
* **Automated:** `ui RemoteControlTest#aCodeNobodySeesOpensNothing`,
  `ui RemoteSectionTest#aRowOfWhichLessThanHalfIsOnTheScreenIsNotSeen` and
  `ui RemoteClientTest#theSwitchOpensAndClosesThePortAndTheTrayEndsTheCode`

### Scenario: This computer's own programs need a token on the network port
* **Given:** accepting remotes on.
* **When:** a program on the same computer connects to the network port and sends a request.
* **Then:** it is refused like any other unpaired connection.
* **Automated:** `control RemoteListenerTest#aRequestBeforeAHelloIsNamedInItsRefusal`, whose clients are all
  on this computer

### Scenario: An unpaired connection learns nothing
* **Given:** accepting remotes on.
* **When:** a program connects from another machine and sends any request without a token.
* **Then:** it receives no snapshot, one `Refused`, and the connection is closed.
* **Automated:** `control RemoteListenerTest#aStrangerLearnsNothingAndIsHungUpOn` and
  `#aStrangerHasFiveSecondsFourKibibytesAndOnePlaceOfEight`

### Scenario: A revoked phone is told so
* **Given:** a paired phone showing the computer's page.
* **When:** the device is revoked, in the window or with `kachok remote revoke`.
* **Then:** the phone's connection closes, its next attempt is answered `Refused` with "this device
  is no longer paired", and the phone returns to pairing with that sentence.
* **Automated:** `control RemoteListenerTest#aRevokedPhoneIsClosedAtOnceAndToldSoAtItsNextHello`,
  `ui RemoteControlTest#revokingAsksFirstAndThenHangsUp` and
  `remote RemoteModelTest#revokedOnTheComputerThePhoneIsBackAtPairingWithNothingKept`

### Scenario: A lost phone is thrown out without letting it in
* **Given:** a paired phone that was lost, and the switch turned off.
* **When:** the device is revoked, and the switch is turned on again.
* **Then:** the phone's first attempt is answered `Refused` with "this device is no longer paired".
* **Automated:** `ui RemoteControlTest#aPhoneIsRevokedWhileTheSwitchIsOff` and
  `#theCommandRevokesWhileTheSwitchHasNeverBeenOn`, `control
  RemoteDeskTest#whileNobodyMayConnectAPhoneIsRevokedAndNothingElseIsAnswered`, and
  `cli RemoteTest#whileNothingRunsTheDevicesAreReadAndOneIsRevoked`

### Scenario: Off means off
* **Given:** accepting remotes turned off.
* **When:** a paired phone tries to connect.
* **Then:** nothing answers on the network address, the phone says "no answer, still trying", and turned on
  again it is connected without pairing.
* **Automated:** `control RemoteListenerTest#offMeansThatNothingListensAndEverybodyIsToldGoodbye` and
  `ui RemoteControlTest#offClosesThePhoneAndOnAgainItComesBackWithoutPairing`

### Scenario: A restart keeps the devices
* **Given:** a paired phone.
* **When:** the backend restarts, or the app does.
* **Then:** the phone reconnects without pairing again.
* **Automated:** the backend, by `control RemoteDevicesTest#aTokenWorksAfterARestartAndARevokedOneDoesNot` and
  `cli ServeRemoteTest#aPhoneIsLetInWithWhatWasPrintedAndAgainAfterARestart`; the app, by
  `remote RemoteModelTest#aPairedPhoneConnectsByItselfAndOnlyWhileSomebodyLooks` over a store that is not
  Android's. Android's own is manual.

### Scenario: serve pairs without a window
* **Given:** `kachok serve --remote`.
* **When:** it starts.
* **Then:** it prints the addresses, the code and the same content as a QR code to the terminal.
* **Automated:** `cli ServeRemoteTest#aPhoneIsLetInWithWhatWasPrintedAndAgainAfterARestart` and
  `#everyAddressIsPrinted`

### Scenario: The port is taken
* **Given:** another program at port 6890.
* **When:** accepting remotes is turned on, or `serve --remote` starts.
* **Then:** the system's sentence is shown and no other port is tried; the window tries again when the switch is
  turned off and on, and `serve` ends.
* **Automated:** `ui RemoteControlTest#aTakenPortIsTheSystemsSentenceAndOffAndOnTriesAgain` and
  `cli ServeRemoteTest#aTakenPortEndsTheCommandWithTheSystemsSentence`

### Scenario: The computer is on no network
* **Given:** a computer without a private address.
* **When:** accepting remotes is on.
* **Then:** there is a sentence instead of a code, and in the window a code as soon as there is an address.
* **Automated:** `ui RemoteControlTest#withoutANetworkThereIsNoCodeUntilThereIsOne` and
  `cli ServeRemoteTest#onNoNetworkItSaysSoAndShowsNoCode`

### Scenario: A phone pairs a second time
* **Given:** a phone that is paired, and a computer that has not answered for half a minute.
* **When:** the person presses *Pair again* and gives the new code.
* **Then:** the computer has one row for this phone, and until the new pairing is made the old one is kept.
* **Automated:** `remote RemoteModelTest#pairingAgainKeepsTheOldPairingUntilThereIsANewOne` and
  `control RemoteListenerTest#aPhoneThatPairsAgainShutsItsOldSelfOut`

### Scenario: A phone that sleeps does not hold up another
* **Given:** two paired phones.
* **When:** one is put away for ten minutes.
* **Then:** the other's connection and its count of torrents go on; the first is connected again when it is
  taken out.
* **Automated:** the computer's half, by `control RemoteListenerTest#aClientThatNeverReadsDoesNotHoldUpTheOthers`.
  The phones are manual.

### Scenario: A window takes the engine from a running serve
* **Given:** `serve --remote` with a phone on it.
* **When:** the window is started.
* **Then:** `serve` stops and says so. With the window's switch on the phone is connected to the window by
  itself; with it off the phone says "no answer, still trying".
* **Automated:** that `serve` stops, by `cli ServeRemembersTest#aWindowGetsTheListAndLetsInWhomServeLetIn`; the phone is
  manual.

## 6. Out of scope

* Reaching the client from outside the home network. A VPN the person already has works without this
  product knowing.
* TLS; what that leaves open is research D18.
* Finding the computer by itself, and IPv6 addresses.
* A role per device.
