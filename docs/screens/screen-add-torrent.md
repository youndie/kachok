---
id: screen-add-torrent
title: "Add a torrent"
type: client_screen
platform: [android, ios]
status: draft
entry:
  android: "the add action of screen-torrents"
  ios: "the same, at its stage"
parent_feature: feature-remote-control
calls_api: []
---

# Screen: Add a torrent

> **Target.** Nothing here is built. Its feature has not been analysed yet, so the elements
> below may change; the states are the brief's.

Whether a `magnet:` link or a `.torrent` opened on the phone also leads here is the owner's open question
(research, Open question 8).

## 0. Code anchors

What exists and this starts from.

| What | File |
|---|---|
| The contract | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` |
| How the client reads a magnet | `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/metainfo/` |

## 1. Screen states

The artboard, the reference picture and the viddik fixture of a state are all
`AddTorrent_<State>`. Size: 390×844, a phone in portrait. No light variant is drawn.

- [ ] **Empty:** a field for a magnet link, "Choose a .torrent file", Add disabled
- [ ] **Magnet:** a valid link in the field, its info hash below it, Add enabled
- [ ] **File:** the chosen file's name and size, Add enabled
- [ ] **Invalid:** the text that is not a magnet link, what is wrong with it, Add disabled
- [ ] **Refused:** the backend's sentence verbatim, the input kept

## 2. What it says to the backend

`addMagnet`, which the backend refuses today whatever it is given (research §1.7), and `addTorrent`. The messages are
[control](../services/control.md) §2.

## 3. Navigation

- "Choose a .torrent file" ──▶ the system's file picker, not an artboard
- Add ──▶ screen-torrents, or `Refused`

## 4. Sample data

What the artboards and the fixtures show, so that the two can be compared. "Today" is 2026-12-23.

| Thing | Value |
|---|---|
| Magnet | magnet:?xt=urn:btih:e4f2c1a9d3b7a05c8812f4e6b09d17c3a5e26f08&dn=example |
| File | `debian-13.1.0-amd64-DVD-1.iso.torrent`, 148 KiB |
| Invalid | https://example.org/file.iso — "this is a web address, not a magnet link" |
| Refusal | as on screen-torrents |
