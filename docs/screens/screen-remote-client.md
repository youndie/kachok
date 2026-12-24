---
id: screen-remote-client
title: "This client, on the phone"
type: client_screen
platform: [android]
status: active
entry:
  android: "the sliders in the header of screen-torrents"
parent_feature: feature-remote-control
calls_api: []
source: remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/client/ClientScreen.kt
design:
  canvas: "docs/design/kachok-remote-control/canvas.json, page RemoteClient"
  references: remote/src/desktopTest/snapshots/design
  states:
    content: RemoteClient_Content
    editing: RemoteClient_Editing
    forgetDialog: RemoteClient_ForgetDialog
---

# Screen: This client, on the phone

The computer this phone is paired with: its name, its address, its three limits, and forgetting it.

## 0a. Code anchors

| What | File |
|---|---|
| The page | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/client/ClientScreen.kt` |
| The sheet where a limit is typed | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/client/LimitSheet.kt` |
| How a limit is typed, read and asked for | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/client/Limit.kt` |
| When the sheet closes | `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt` |
| The states below as fixtures | `remote/src/desktopTest/kotlin/io/github/youndie/kachok/remote/ClientSheet.kt` |

## 0. Entry point and visibility

- **Entry point:** the sliders in the header of [screen-torrents](screen-torrents.md).

## 1. Screen states

A fixture and its golden are `RemoteClient_<State>`, 390×844.

- [x] **Content:** the name and the address; *Download limit*, *Upload limit*, *Active downloads*, each with its value or "No limit"; *Forget
  this client*
- [x] **Editing:** a sheet on the keyboard: a number, its unit, the same rate in the unit that suits it, *Set*, *No limit*
- [x] **ForgetDialog:** what forgetting does, and that the computer still lists the phone; *Forget*, *Keep it*

These have a golden and no artboard; the canvas only describes them: `EditingNone`, `EditingActive`, `Sending`, `Refused`, `Unanswered`,
`Stale`, `Lost`. It does not have `NotHeardYet`, a page opened before the first snapshot. The bands are those of
[screen-torrents](screen-torrents.md) §1.

## 2. API integration

`setLimits`, with the one limit that was changed. The values shown are the snapshot's. The messages are [control](../services/control.md) §2.

## 3. Interactions

- **A press on a limit** opens its sheet, with the value it has now. *No limit* begins with an empty field.
- ***Set***, or the keyboard's own button, sends it and reads "Sending" until a snapshot shows it. Then the sheet closes. *No limit* sends zero.
- **A refusal, and no answer in five seconds,** are said in the sheet, with the number still in the field.
- **With the connection gone** the limits are dimmed and cannot be pressed. An open sheet stays, and nothing in it sends.
- ***Forget this client*** works without the computer too. It deletes the pairing on this phone and leads to
  [screen-pairing](screen-pairing.md).
- **The arrow, and the system's back,** lead to the list, and close what stands over the page first.

## 4. Quirks

- **The field takes nine digits and nothing else**: what is more would not go into the `Int` that the number of downloads is.
- **A rate that is no whole number of kibibytes**, which only an agent can set, begins in the field rounded down, as in the window.
- **Under 1024 the line below the field is empty**, and has its place: the rate would be the same words again.
- **A limit that was refused or came to nothing** is said over the page if its sheet was closed before that.

## 5. Sample data

What the artboards and the fixtures show, so that the two can be compared.

| Thing | Value |
|---|---|
| Computer | `study-pc`, `192.168.0.20:6890` |
| Limits | download 5 MiB/s, upload no limit, active downloads 3 |
