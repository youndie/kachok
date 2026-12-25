---
id: B-257
title: "On a computer the page answers a right click and Escape"
status: open
priority: P2
size: S
stage: remote-4-web
blocked_by: []
---

# B-257 — On a computer the page answers a right click and Escape

Seen on 2026-12-25 in the walk of [B-255](B-255-the-walk-through-the-remote-in-a-browser.md): the page's screens are a phone's. With a mouse a torrent's actions
open by holding the button down on its row, which nobody tries; a right click does nothing. *Escape* closes neither the sheet nor a torrent's page, though
the browser's *back* does.

- AC: a right click on a row opens what a long press opens, and the browser's own menu stays away there.
- AC: *Escape* closes what *back* closes, one thing at a time, and does not leave the page.
- AC: the browser's menu still opens on a text field: pasting depends on it over a cleartext address.
- AC: the phone's app is what it was.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/TorrentRow.kt`,
  `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/BrowserBack.kt`
