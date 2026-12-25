---
id: B-257
title: "On a computer the page answers a right click and Escape"
status: done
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
- ~~AC: the browser's menu still opens on a text field: pasting depends on it over a cleartext address.~~ It never did, see below.
- AC: the phone's app is what it was.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/TorrentRow.kt`,
  `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/BrowserBack.kt`

## What was done

The row listens for the second button in common code, so a mouse that is connected to a phone does the same. *Escape* is listened for beside the browser's
*back* and does the same to the model.

Walked on 2026-12-25 with the packaged application and Chrome 159 at the computer's address: a right click on the second row opens the second torrent's sheet
and no menu of the browser; *Escape* closes the sheet, the question whether to remove, and the page for adding while its field is in use; held down it closes
one thing; with nothing open it leaves the address and the history as they are; a click opens what it opened.

- **The third criterion was wrong.** Compose keeps the browser's menu away from the whole page and shows its own on a field, a white box with *Select all* and
  no *Paste*. *Escape* closed that box and the page under it at once, so the box is not shown any more. Pasting with the mouse is
  [B-258](B-258-paste-with-the-mouse.md).
- **Found and mended here:** a change in the page's JavaScript did not reach the application that was built next, because neither the step that optimises
  the module nor the packaging looked at it. A build from nothing was right. Both have it among their inputs now, and a change of that kind alone was seen to arrive.
- The right click is held by `remote RemoteAppTest#theRightButtonOpensWhatCanBeDoneAndNothingElse`. *Escape* has no test: none runs in a browser.
- No mutant falls on the changed lines. By hand: listening to any button, and to more than the press, each fails that test.
