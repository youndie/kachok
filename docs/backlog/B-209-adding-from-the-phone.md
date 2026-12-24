---
id: B-209
title: "Adding a magnet and a `.torrent` from the phone"
status: done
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
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/adding/AddScreen.kt`,
  `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`

## What was done

The page is [screen-add-torrent](../screens/screen-add-torrent.md). *Add a torrent* in the list opens it.

**Decided while drawing it**, because neither the canvas nor D21 says it:

- A change of two characters or more is a paste, and is judged at once. One by one, or a word of the keyboard's that begins as a link does,
  is not judged until the field is left. Putting the keyboard away leaves it.
- An `added` after the five seconds closes the page too: it was only late. Not when the link was changed meanwhile.
- A refusal that comes after the page was left is said over the list.
- What the computer refused can be sent again as it is: it may have been removed there meanwhile.
- While it is sent nothing on the page can be changed.

**Found on the way:** JetBrains Mono's alternates were on in every picture of the app, though the setting that turns them off was there. It was
spelled as in CSS, which Android reads and Skia does not. The parity of `TorrentDetails_Trackers` went from 2.57 to 2.54 %, and its golden is new.

**Parity:** `Empty` 1.68, `Magnet` 2.37, `File` 2.13, `Invalid` 2.68, `Refused` 2.85 %.

**Mutants:** 172 on the first run, 155 killed; 14 of the other 17 were holes in the tests. On the last run 131 of 134. Two of the three
ask what happens to an answer that was none and names no request, which nobody makes, and the third is whether the keyboard corrects a link.

**The live run**, on an emulator with Android 16 against `kachok serve --remote`:

- A magnet and a `.torrent` came into the list, and the torrent's files into the computer's directory. The magnets had no tracker, so
  nothing was fetched for them.
- A file chosen after Android had made the activity anew, and one after the whole app was killed behind the picker, were on the page. So was
  the link, after the picker was left without a file and after the phone was turned.
- The same file again: "this set already has Folder of two". Seven mebibytes: "The file is too large." A text file: the computer's sentence.
- With `serve` stopped in the middle of an addition the page said that the computer did not answer and kept the link; when `serve` went
  on, the word came and the page led to the list.
- Not tried: a real phone, and a picker whose files are in a cloud.
