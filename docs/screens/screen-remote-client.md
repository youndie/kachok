---
id: screen-remote-client
title: "This client"
type: client_screen
platform: [android, ios]
status: draft
entry:
  android: "the header's menu of screen-torrents"
  ios: "the same, at its stage"
parent_feature: feature-remote-control
calls_api: []
---

# Screen: This client

> **Target.** Nothing here is built. Its feature has not been analysed yet, so the elements
> below may change; the states are the brief's.

## 0. Code anchors

What exists and this starts from.

| What | File |
|---|---|
| The contract | `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt` |

## 1. Screen states

The artboard, the reference picture and the viddik fixture of a state are all
`RemoteClient_<State>`. Size: 390×844, a phone in portrait. No light variant is drawn.

- [ ] **Content:** the backend's name and address; download limit, upload limit, active downloads, each with its value or "No limit"; "Forget this client"
- [ ] **Editing:** one limit being edited: a number field with its unit, Set, "No limit"
- [ ] **ForgetDialog:** what forgetting does and that the computer still lists the phone until it is revoked there; Forget and Cancel

## 2. What it says to the backend

`setLimits`; the values shown are the snapshot's. The messages are
[control](../services/control.md) §2.

## 3. Navigation

- a limit ──▶ `Editing` ──▶ `Content`
- "Forget this client" ──▶ `ForgetDialog` ──▶ screen-pairing in `Welcome`

## 4. Sample data

What the artboards and the fixtures show, so that the two can be compared. "Today" is 2026-12-23.

| Thing | Value |
|---|---|
| Backend | `study-pc`, `192.168.0.20`, port `6890` |
| Limits | download 5 MiB/s, upload no limit, active downloads 3 |
| Subject of `Editing` | the download limit |
