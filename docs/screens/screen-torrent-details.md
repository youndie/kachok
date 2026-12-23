---
id: screen-torrent-details
title: "One torrent"
type: client_screen
platform: [android, ios]
status: draft
entry:
  android: "a row of screen-torrents"
  ios: "the same, at its stage"
parent_feature: feature-remote-control
calls_api: []
---

# Screen: One torrent

> **Target.** Nothing here is built. Its feature has not been analysed yet, so the elements
> below may change; the states are the brief's.

## 0. Code anchors

What exists and this starts from.

| What | File |
|---|---|
| The contract | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` |

## 1. Screen states

The artboard, the reference picture and the viddik fixture of a state are all
`TorrentDetails_<State>`. Size: 390×844, a phone in portrait. No light variant is drawn.

- [ ] **Files:** name, state, progress, sizes and rates; the Files tab: each file's path, length and verified share
- [ ] **Peers:** the same header; the Peers tab: address, client, rate
- [ ] **Trackers:** the same header; the Trackers tab: url, status, the tracker's own message
- [ ] **Error:** the header in the error role with `sessionError` verbatim
- [ ] **Gone:** "This torrent was removed", a way back to the list

## 2. What it says to the backend

Snapshots; `pause`, `resume`. The messages are
[control](../services/control.md) §2.

## 3. Navigation

- the tabs ──▶ `Files`, `Peers`, `Trackers`
- pause or resume, in the header
- back ──▶ screen-torrents

## 4. Sample data

What the artboards and the fixtures show, so that the two can be compared. "Today" is 2026-12-23.

| Thing | Value |
|---|---|
| Files of the downloading torrent | `debian-13.1.0-amd64-DVD-1.iso` 3.9 GiB, 42 % |
| Files of the seeding torrent | Sintel/reel_1.mxf 4.1 GiB, Sintel/reel_2.mxf 4.2 GiB, Sintel/audio.mxf 4.1 GiB, each 100 % |
| Peers | `203.0.113.17:51413` qBittorrent 5.1, 1.9 MiB/s; `198.51.100.4:6881` Transmission 4.1, 1.6 MiB/s; `192.0.2.200:40112` libtorrent 2.0, 0.8 MiB/s |
| Trackers | udp://tracker.example.org:6969, working, "31 peers"; http://tracker.example.net/announce, failed, "connection refused" |
