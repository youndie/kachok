---
id: B-209
title: "Adding a magnet and a `.torrent` from the phone"
status: open
priority: P1
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-207, B-216]
---

# B-209 — Adding a magnet and a `.torrent` from the phone

A link or a file opened elsewhere on the phone leads here too, and that is [B-238](B-238-a-link-or-a-file-opened-on-the-phone.md)'s. Where the torrent is saved is not said: it is the computer's own directory.

- AC: a magnet and a `.torrent` both reach the backend's default directory and both lists.
- AC: text that is not a magnet is not sent, and the phone says what is wrong with it. Nor is a file over the contract's limit.
  The app's own sentences begin with a capital and end with a full stop, in Archivo; the computer's are as they came, in JetBrains Mono.
- AC: a link takes the place of a chosen file, and a file that of a link.
- AC: the page leads to the list when the backend says `added`, and not before; five seconds without it are "did not answer".
- AC: what was typed is there after the phone was turned, and after Android closed the app behind the file picker.
- AC: a duplicate shows the backend's sentence and keeps the input; so does a backend that does not
  answer.
- AC: parity for every `AddTorrent_*`, and goldens for what the canvas only describes ([B-206](B-206-references-for-the-list-and-what-hangs-off-it.md)).
- Anchors: `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`
