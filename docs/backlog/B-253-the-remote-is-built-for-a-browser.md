---
id: B-253
title: "The remote is built for a browser, and a link lets it in"
status: open
priority: P1
size: L
stage: remote-4-web
blocked_by: [B-252]
---

# B-253 — The remote is built for a browser, and a link lets it in

`:remote` has an Android and a desktop target. Its screens, its model and its socket's client are common code, so a browser
needs what the activity gives the phone: a place to keep the pairing, a file to choose, whether anybody is looking.

- **The decision and its reason.** A `wasmJs` target in `:wire` and in `:remote`, and in `:remote` the page itself. The page knows
  its computer: it is the one that served it. So it has no scanner and asks for no address, only for the code, and with a code
  in the link it asks for nothing.
- **The link is `http://192.168.0.20:6890/#host=10.0.0.7&code=K7Q2M4XD`**, made and read in `:wire`, and the app's scanner takes it
  too. The page takes the code out of the address bar as soon as it has read it.
- **Opened again, the page connects with what it kept**, in the browser's storage for that address. A link opened in a browser
  that is let in already pairs it again as the same device.
- The column is as wide as a phone's is at most; a wide layout is not drawn. Not covered: the switch, an installable page
  (a cleartext address may not be one), a `magnet:` that opens in it (the same).

- AC: against a running listener, in a real browser and at the computer's address on the network: opened by the link it shows
  the list without a press; reloaded it does so again; the code is not in the address bar.
- AC: opened without a code by a browser that is not let in, it asks for the code and says where that is. Revoked, it is
  back there with the computer's sentence.
- AC: a torrent is paused, removed, and added by a link that was pasted and by a file.
- AC: connected only while the page can be seen. The browser's *back* closes what is open and then leaves.
- AC: the phone's own fixtures and tests are what they were.
- Anchors: `remote/build.gradle.kts`, `wire/build.gradle.kts`,
  `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/PairingLink.kt`,
  `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt`
