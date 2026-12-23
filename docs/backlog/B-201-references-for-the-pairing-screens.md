---
id: B-201
title: "References for `RemoteSettings_*` and `Pairing_*`"
status: question
priority: P1
size: S
stage: remote-1-door
epic: feature-remote-pairing
---

# B-201 — References for `RemoteSettings_*` and `Pairing_*`

Two screens are to be held to a design that does not exist. Their states and sample data are in
`screen-remote-settings` and `screen-pairing`.

- **One picture per state, at the size the screen document gives**: five of the window's section at
  744×912, five of the phone at 390×844. The window's are drawn in the Material kit's own seed; the
  other kit is held by goldens and not by a reference.
- **The analysis added sentences to seven of the ten**, and no state: they are listed under the states in
  the two documents, and they are part of the picture.
- The page that stands in for the list after pairing has no picture, on purpose: it is gone a stage
  later.

- AC: ten PNGs, named after their states, at those sizes, where the parity check reads them, and a
  `design:` block in both documents that names them.
- AC: every sentence the two documents list for a state is in its picture, and the QR code in the picture
  can be read.
- AC: the fonts are the window's three families.
- Anchors: `docs/design/design-tokens.md`,
  `ui/src/desktopTest/kotlin/io/github/youndie/kachok/ui/settings/SettingsSheet.kt`

## What was done — 2026-12-23

The canvas "kachok: pairing a phone" is in [docs/design/kachok-pairing](../design/kachok-pairing/canvas.json): ten artboards and
the notes beside them. The ten pictures are in `ui/src/desktopTest/snapshots/design/` (five `RemoteSettings_*`, 744×912) and
`remote/src/desktopTest/snapshots/design/` (five `Pairing_*`, 390×844), rendered from it by the `canvas-references.mjs` of
kotlin-fullstack 0.11.3 with no warning. Older versions of that script do not read this canvas's sizes.

- **The QR code in `RemoteSettings_Pairing` can be read**, by the system's reader at full size, a half and a third.
- **Families**: Archivo, JetBrains Mono and Source Serif 4, and no other.
- **The `design:` blocks are not written yet.** Both screen documents are drafts of an open branch, and `main` refuses a draft.
  Each block lands with its document, when what the document says is built: `screen-remote-settings` in
  [B-202](B-202-the-window-s-section-remote-control.md), `screen-pairing` in [B-204](B-204-the-phone-is-paired.md). `references` is the
  directory above, and a state's stem is its picture's name.

## Question for the owner

The second criterion asks for every sentence the two documents list for a state in that state's picture. Three are in none:

1. `RemoteSettings_Pairing`: on no network, a sentence in place of the code and the QR code.
2. `Pairing_Unreachable`: when the phone itself may not use the local network, a sentence about that and a way to the system's
   settings, in place of the three rows.
3. `Pairing_Refused`: a refusal for a version, which says which of the two has to be updated.

The canvas describes all three in its notes and leaves them undrawn. Either that is enough and this item is done, or each gets a
picture and with it a state the documents do not have. The first two change what is drawn; the third is another sentence in the
same frame.
