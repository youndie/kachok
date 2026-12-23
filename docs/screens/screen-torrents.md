---
id: screen-torrents
title: "Torrents"
type: client_screen
platform: [android, ios]
status: draft
entry:
  android: "the start destination when there is a pairing"
  ios: "the same, at its stage"
parent_feature: feature-remote-control
calls_api: []
---

# Screen: Torrents

> **Target.** Nothing here is built. Its feature has not been analysed yet, so the elements
> below may change; the states are the brief's.

## 0. Code anchors

What exists and this starts from.

| What | File |
|---|---|
| The contract | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` |

## 1. Screen states

The artboard, the reference picture and the viddik fixture of a state are all
`Torrents_<State>`. Size: 390×844, a phone in portrait. No light variant is drawn.

- [ ] **Connecting:** the backend's name, a progress indicator, no rows
- [ ] **Empty:** the backend's name, "Nothing here yet", the add action
- [ ] **Content:** the backend's name and the two total rates; one row per torrent of the sample data with name, state glyph, progress, rates; the add action
- [ ] **Stale:** the same rows dimmed, a docked banner "Not connected — trying again", commands disabled
- [ ] **RowActions:** a sheet over the list for one row: Pause or Resume, Remove, Remove with data
- [ ] **RemoveDialog:** the confirmation for remove with data, naming the torrent and saying the files are deleted
- [ ] **Refused:** the list with the backend's sentence docked above it until dismissed

## 2. What it says to the backend

`hello`, then snapshots; `pause`, `resume`, `remove`, `removeWithData`. The messages are
[control](../services/control.md) §2.

## 3. Navigation

- a row ──▶ screen-torrent-details
- long press, or the row's menu ──▶ `RowActions`
- add ──▶ screen-add-torrent
- the header's menu ──▶ screen-remote-client
- a revoked token ──▶ screen-pairing in `Refused`

## 4. Sample data

What the artboards and the fixtures show, so that the two can be compared. "Today" is 2026-12-23.

| Thing | Value |
|---|---|
| Backend | `study-pc`; totals 4.3 MiB/s down, 1.9 MiB/s up |
| Downloading | `debian-13.1.0-amd64-DVD-1.iso`, 3.9 GiB, 42 %, 4.3 MiB/s down, 812 KiB/s up, 31 peers |
| Seeding, and the subject of `RowActions` and `RemoveDialog` | `Sintel-2010-1080p-DCP.tar`, 12.4 GiB, 100 %, 0 down, 1.1 MiB/s up, 7 peers |
| Paused | `Лекции по алгоритмам 2024`, 2.1 GiB, 68 %, no rates |
| Checking | `fedora-workstation-45-x86_64.iso`, 2.4 GiB, verified 310 of 1 150 pieces |
| Metadata | info hash `e4f2c1a9d3b7…6f08`, no name, no size |
| Error | `archlinux-2026.09.01-x86_64.iso`, 1.3 GiB, 17 %, `sessionError` "No space left on device" |
| Refusal | the set's own sentence for a duplicate. The brief's sample, "this torrent is already in the list", is not one the backend says (research §1.7) |
