---
id: B-238
title: "A magnet link or a `.torrent` opened on the phone leads to the add page"
status: open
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
