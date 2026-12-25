---
id: B-258
title: "A link can be pasted into the page with the mouse"
status: done
priority: P3
size: M
stage: remote-4-web
blocked_by: []
---

# B-258 — A link can be pasted into the page with the mouse

Seen on 2026-12-25 in the page of [B-253](B-253-the-remote-is-built-for-a-browser.md): a right click on the field for a magnet link offers no *Paste*. The page is
drawn on a canvas, which the browser takes for a picture, and over a cleartext address a page may not read the clipboard itself. The keys paste.

- What there is to choose from: a real text field of the browser over the drawn one, whose menu is then the browser's; or a line under the field that
  says which keys to press.
- AC: whoever has only a mouse gets a copied link into the field, or is told how.
- AC: the same on a phone whose keyboard does not offer what was copied.
- Anchors: `remote/src/wasmJsMain/kotlin/io/github/youndie/kachok/remote/Main.kt`

## What was done

The line inside the field's frame is an `<input>` of the browser's in the page, and Compose's everywhere else. It looks as the drawn one did: the same face from the
same file, the same colours and caret. All of the frame's height is pressable.

Walked on 2026-12-25 with the packaged application and Chrome 159:

- A right click on the field brings the browser's menu, on the canvas beside it none. So does a long press, with touches sent by the developer tools.
- A link that was cut out of the field and pasted back by the browser's own command is read, its info hash is shown, and *Add* adds it (the pasting in Chrome on Linux).
- What was there still is: a wrong link is said when the field is left, by a press beside it or *Enter*; *Escape* closes the page; the page scrolls with the field in it.
- Not tried: a real phone, Safari, Firefox.

What the page hears from such a field is held by `remote RemoteAppTest#aFieldThatSomebodyElseEditsSaysTheSame`. The `<input>` itself has no test: none runs in a browser.
