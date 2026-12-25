---
id: feature-remote-web
title: The list, in any browser of the house
type: feature
status: active
owner: unassigned
involved_services:
  - control
  - ui
  - remote
client_entries:
  - screen-remote-settings
  - screen-pairing
  - screen-torrents
api: []
tags: [phone-remote, security]
---

# The list, in any browser of the house

`api: []` because this product has a socket and not a REST surface: the messages are
[control](../services/control.md) §2. The reasons are research
[D22](../research/research-architecture.md#d22-the-remote-is-also-a-page-and-the-client-serves-it).

## 1. Overview

The phone's app is also a page. The person switches it on in the settings of the window, and any browser of the home network
finds it at the computer's address, with nothing installed. The link beside the code opens it already let in, and the browser remembers that.

What it shows once it is in is [the app's](feature-remote-control.md), and who is let in is decided
[as for a phone](feature-remote-pairing.md). This document has what is different.

## 2. Business rules

* There is a page only while remotes are accepted and the second switch, *Open the remote in a browser too*, is on. It is off until somebody turns
  it on, and is remembered.
* It is at the port the phones use, by the computer's address. Under a name it is refused, because whoever owns a name can make it point here.
* **The page itself is for everybody on the network, and is nothing without a code.** A browser is let in as a phone is: with a code that is used
  once, and from then on with a token of its own.
* The link carries the code after `#`, which a browser sends to nobody. The page takes it out of the address.
* With the switch on, the QR code is that link. The app's own scanner reads it too, so there is one code for both.
* A browser is a device: listed as "Chrome on Linux", and revoked like a phone.
* Turned off, the browsers are hung up on and stay devices; the phones notice nothing. Turned on again, a page that was left open is back by itself.
* A page of any other site can neither connect nor show this one in a frame.
* `kachok serve --remote` has no page, and neither has a build that was made without one, which says so in the settings.

## 3. Code anchors

| Module | Code |
|---|---|
| ui | `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/RemoteControl.kt` — the switch and the link |
| ui | `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/PackagedPage.kt` — where the page lies |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/socket/WebPage.kt` — the files, and under which address |
| control | `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteListener.kt` — what is hung up on when the page goes |
| wire | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/PairingLink.kt` — both links |
| remote | `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/Main.kt` — the page |

## 4. Scenarios (BDD / test cases)

The class of a test is named once with its module. *By hand* is the packaged application on macOS and a Chrome 149 on a Linux computer of the
same network, 2026-12-25 ([B-254](../backlog/B-254-the-switch-for-the-remote-in-a-browser.md)).

### Scenario: The link is opened on another computer
* **Given:** both switches on, and the settings open.
* **When:** the link is opened in a browser of the network.
* **Then:** the list is there without a press, the code is not in the address, and the settings show the browser as connected.
* **Automated:** in halves, `ui RemoteControlTest#turnedOnTheAddressIsAPageAndTheCodeALinkToIt` and
  `remote RemoteModelTest#aPageWithACodeInItsLinkIsLetInWithoutAPress`. The whole way is by hand.

### Scenario: The address is typed without the link
* **Given:** a browser that was never let in.
* **When:** it opens the address and the port.
* **Then:** the page asks for the code that is on the computer's screen, and for nothing else.
* **Automated:** `remote RemoteModelTest#aPageThatIsNotLetInAsksForTheCodeAlone`

### Scenario: The page is opened again
* **Given:** a browser that was let in.
* **When:** the address is opened, or an old link whose code was used.
* **Then:** the list is there.
* **Automated:** `remote RemoteModelTest#aSpentLinkDoesNotKeepOutABrowserThatIsLetIn`

### Scenario: The switch is turned off
* **Given:** a browser and a phone that are connected.
* **When:** *Open the remote in a browser too* is turned off, and later on again.
* **Then:** the browser says "Not connected" and the address has no page; the phone stays connected. On again, the browser is back by itself.
* **Automated:** `ui RemoteControlTest#turnedOffTheBrowserIsHungUpOnAndThePhoneIsNot`

### Scenario: A browser is revoked
* **Given:** a browser that is connected.
* **When:** *Revoke* is pressed in its row, or `kachok remote revoke` is run.
* **Then:** its page says "this device is no longer paired", forgets what it kept, and asks for a code.
* **Automated:** the computer's half as for a phone, `ui RemoteControlTest#revokingAsksFirstAndThenHangsUp`. The page is by hand.

### Scenario: Another site tries
* **Given:** a browser that was let in, on a page of another site.
* **When:** that page opens a socket to the computer, or puts the remote into a frame.
* **Then:** the socket is refused before a word was said, and the browser shows no frame.
* **Automated:** `control ListenersPageTest#aPageOfAnotherOriginIsForbidden`, `#underANameThereIsNoPage` and
  `#noOtherSiteMayFrameItAndItRunsNoScriptButItsOwn`

### Scenario: The computer was started again
* **Given:** the switch on.
* **When:** kachok is quit and started.
* **Then:** the page is there.
* **Automated:** `ui StoredPreferencesTest#whatWasChangedComesBack` and `ui RemoteClientTest#startedAgainItGivesBrowsersThePageAsItDidBefore`

## 5. Known gaps

* **The computer's address changes**: to the browser that is another site, with nothing kept, and it has to be let in again. The app knows several
  addresses; a page knows its own.
* **Names in other scripts than Latin and Cyrillic** are drawn as boxes ([B-256](../backlog/B-256-the-page-draws-latin-and-cyrillic-only.md)).
* **With a mouse** the actions of a torrent open by holding the button down on its row, and *Escape* closes nothing
  ([B-257](../backlog/B-257-the-page-knows-a-finger-and-not-a-mouse.md)).

## 6. Out of scope

* Reaching the computer from outside the home network, and TLS (research D18).
* A layout for a wide window, a page that can be installed, `magnet:` links that open it.
