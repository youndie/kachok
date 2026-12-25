---
id: B-258
title: "A link can be pasted into the page with the mouse"
status: open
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
