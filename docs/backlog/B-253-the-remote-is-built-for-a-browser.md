---
id: B-253
title: "The remote is built for a browser, and a link lets it in"
status: done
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

## What was done

The model took one thing more, `ServedFrom`: the computer a page came from, and the code in its link. The rest is what a browser gives in the
place of the activity, in `wasmJsMain`. How the page behaves is [remote](../services/remote.md) §2, "The page".

**Walked through** on 2026-12-25 in Chrome 159 without a window, at the computer's address on the network, against `kachok serve --remote`
with the page switched on by hand:

- opened by its link, the list after 1.0 s and after 0.4 s when loaded again; the address bar has no code;
- opened without one, the code asked for; a wrong one refused in the computer's words; the right one typed in small letters taken;
- a `.torrent` chosen, a link pasted with the keys, a torrent paused, resumed and removed;
- *back* closed a torrent's page and the sheet over the list, one at a time; what was closed on the page took its entry with it;
- a tab that is not seen hung up, and connected again when it was;
- revoked, the page asks for the code with "this device is no longer paired" over it;
- a new link in the same browser left one device in the list and not two.

Not tried here: a phone's browser, Safari and Firefox ([B-255](B-255-the-walk-through-the-remote-in-a-browser.md)).

**Mutants** of the changed lines: 36 of `:wire`, all killed; 65 of `:remote`, 61 killed. Of the four that lived one was a missing assertion: that somebody
who typed a wrong code is told so though the old pairing is there. The others are defaults: one that no code uses and the word "phone", which
the pictures hold.

- **Found in Safari on an iPhone (the simulator's), and mended here:** its first start asks about the search engine over the page. The page ran behind the
  question, spent the code, was frozen and loaded again without one. Nothing begins now before the page is seen.
- **Where the app says "this phone" the page says "this browser".** The settings' row still says *phones*
  ([B-254](B-254-the-switch-for-the-remote-in-a-browser.md)).
- **Found:** a name in another script is boxes, [B-256](B-256-the-page-draws-latin-and-cyrillic-only.md).
