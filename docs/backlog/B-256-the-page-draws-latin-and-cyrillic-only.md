---
id: B-256
title: "The page draws a Japanese name as boxes"
status: done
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

## What was done

The browser writes such a text itself, on a canvas that nobody sees, and Compose draws the picture. The other two ways were left: a face for each script is megabytes
that the application would carry and a phone would fetch, and one made out of the computer's fonts would hand their files to others.

- The page decides by the letters: a text of which every letter is in all of the app's faces is Compose's, as before. The phone's app and the window know nothing of this.
- The lines are broken by the browser's own knowledge of words, the last one ends in an ellipsis, and what is written from right to left stands at the right.
- Everything that comes from outside goes the same way: names, files, trackers and what they answered, sentences of the computer, its own name.

Walked on 2026-12-25 with the packaged application, a torrent and seven magnets named in other scripts, in Chrome 159 on macOS and Chrome 149 on Linux: names in Chinese,
Japanese, Korean, Arabic, Hebrew, Thai, Hindi, Greek and with emoji are readable in the list, on a torrent's page, among its files and in the sheet.

- **What is fetched:** without such a name nothing more than before. With one, the page asks for its four own faces again, which the browser has already.
- **What it costs:** 2 to 9 ms for a text and 21 to 50 ms for the first of a page, on this mac. It is drawn once: three seconds of the list brought no picture anew.
- **Not tried:** Safari, Firefox, a real phone. A browser that is set to hide what it is may spoil what a page reads back from a canvas, and then these names with it.

Which texts are left to the browser, and where what it drew stands, is held by `remote WordsTest`. What the browser does has no test: none runs in one.
