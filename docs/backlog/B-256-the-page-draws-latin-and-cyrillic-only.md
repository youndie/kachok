---
id: B-256
title: "The page draws a Japanese name as boxes"
status: open
priority: P2
size: M
stage: remote-4-web
found_by: development
---

# B-256 — The page draws a Japanese name as boxes

Seen on 2026-12-25 in the page of [B-253](B-253-the-remote-is-built-for-a-browser.md): a torrent named in Japanese is a row of boxes, where the
window and the phone's app show it. Compose draws the page itself and knows only the faces it was given, which are Latin and Cyrillic.
The browser has the system's fonts and does not hand them to a page of a cleartext address.

- What there is to choose from: a face of the missing scripts among the page's files, fetched only when a name needs it (one for
  Chinese, Japanese and Korean is several megabytes); the same made on the computer out of a font it has; or the browser drawing such a
  line itself into a picture.
- AC: names in Chinese, Japanese, Korean, Arabic, Hebrew and with emoji are readable in the list and on a torrent's page.
- AC: whoever has none of them fetches nothing more than today.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/theme/RemoteTheme.kt`
