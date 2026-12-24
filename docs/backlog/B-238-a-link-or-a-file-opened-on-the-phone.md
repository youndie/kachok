---
id: B-238
title: "A magnet link or a `.torrent` opened on the phone leads to the add page"
status: done
priority: P2
size: S
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-209]
---

# B-238 — A magnet link or a `.torrent` opened on the phone leads to the add page

The owner's answer to [research Open question 8](../research/research-architecture.md): the first version does this. The page is
[B-209](B-209-adding-from-the-phone.md)'s; this item is the second way into it.

- AC: a `magnet:` link tapped in a browser and a `.torrent` tapped in a file manager offer kachok and open the add page with
  the link or the file in it.
- AC: nothing is sent before *Add* is pressed: any page in a browser can open a link.
- AC: a file is told by its name as well as by its type: not every file manager says `application/x-bittorrent`.
- AC: a file over the contract's limit, and one that cannot be read, are said so on that page.
- AC: with the app open already, a second link takes the place of the first and does not open a second copy of the app.
- AC: on a phone that is not paired it leads to pairing, and the link or the file is on the add page after that.
- AC: tried on a phone or an emulator, against the computer's address on the network.
- Anchors: `remote-android/src/main/AndroidManifest.xml`, `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt`

## What was done

Android offers the app for `magnet:` links, for files of the type `application/x-bittorrent`, and for any whose address ends in `.torrent`.
What is opened is put into [the page of adding](../screens/screen-add-torrent.md), over whatever was shown, and is judged at once: a link that
came whole is not being typed.

**Decided on the way:**

- A file whose address has no name in it and whose type is `application/octet-stream` is not offered: the app would be offered for every
  file that nobody knows.
- From the list of recent apps Android hands over the last link once more. It is not taken: it was added, or left.

**Mutants:** 4, all killed.

**The live run**, on an emulator with Android 16 against `kachok serve --remote`:

- Two links and a broken one, tapped in Android's own viewer of HTML pages, came to the page, each in the place of the one before, with one
  activity all along. The broken one said what is wrong with it.
- A `.torrent` tapped in Files, with the app closed, was on the page; so was one of seven mebibytes, "The file is too large." One the app
  was given no right to read: "The file cannot be read."
- With the pairing deleted, a link led to the pairing, and was on the page after it.
- Android says of an address with a name that ends in `.torrent` and the type `application/octet-stream` that it is this app's, and of `x.iso` that it is
  not.
- Not tried: Chrome, whose first start asks to accept its terms, a real phone, and an Android before 12, where names are matched by
  patterns.
