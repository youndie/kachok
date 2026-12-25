---
id: B-254
title: "The switch for the remote in a browser, and its link"
status: done
priority: P1
size: M
stage: remote-4-web
blocked_by: [B-252, B-253]
---

# B-254 — The switch for the remote in a browser, and its link

Nobody can turn the page on, and the application does not carry it.

- **The decision and its reason.** A second row under *Allow phones to control this client*, off by default, remembered like the
  first and of use only with it. With it on the section shows the link beside the code, with a way to copy it and to open it on
  this computer, and the QR code is that link.
- **The page is built with the application** and lies among its files, so that the tests of the window do not wait for a WebAssembly
  build. A client that was started without them says that this build has no page.
- Turning it on or off does not hang up on the phones that are connected. A browser that was let in stays a device when it is
  turned off, and is told nothing new: its socket is refused.
- Not covered: `kachok serve --remote`, which has no settings.

- AC: in the packaged application the row is turned on, the link is opened on another device of the network, and the list is there.
- AC: turned off, the page does not open and a browser that was connected is hung up on; a phone stays connected.
- AC: after a restart it is as it was left.
- AC: the browser is in the list of devices under a name that says which browser it is, and *Revoke* throws it out.
- AC: a check that runs on the packaged application fails when the page is not in it.
- Anchors: `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/RemoteControlSection.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/RemoteControl.kt`, `ui/build.gradle.kts`

## What was done

The switch is a wish that `RemoteControl` keeps, like the first one; `RemoteListener.page` is set from it and the link from `PairingLink.page`.
`:remote:packPage` drops the source map and puts a `.gz` beside each file; the application gets the directory as its resources, and finds it
where the launcher says.

- [x] *Another device:* the packaged application on macOS, the row turned on, the link opened by a Chrome 149 on a Linux computer of the network. The list
  was there 2.1 s after the press, with nothing kept; 5.2 MB went over the network. The window named it "Chrome on Linux, connected now".
- [x] *Off:* the address answers 426, and the page that was open says "Not connected — trying again". On again it was back in a few seconds without
  a press. That a phone stays connected is a test, `turnedOffTheBrowserIsHungUpOnAndThePhoneIsNot`.
- [x] *After a restart* the page is there.
- [x] *Revoke* threw it out within two seconds: the page asks for a code and says why.
- [x] *The check:* the preflight names the page and every file its first one and its script ask for. With the page taken out of the image, and with one
  file taken out, it failed.
- **A build without the page has the row, with a sentence, and it cannot be pressed.** Without a row somebody who reads the documentation would look for it.
- **The heap** of the window was at 18 of 64 MiB with the page being sent.
- **Broken by hand** (`:ui` has no mutation run): the page not given at the switch, not given when the port opens, a link while the page is off, the row with
  the first switch off, a row that says on without a page, the switch not written down, not read again at a start, and the buttons in one line, where the
  wider face of the Classic skin pushed *Open it here* out. Eight, each caught; two of the tests were written for it.
- **Not pressed in the real window:** *Copy the link* and *Open it here*, which would have changed the clipboard and the browser of whoever uses that
  computer. That a press asks for them is a test.
