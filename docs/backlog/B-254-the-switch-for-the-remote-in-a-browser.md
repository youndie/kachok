---
id: B-254
title: "The switch for the remote in a browser, and its link"
status: open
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
