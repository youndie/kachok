---
id: B-201
title: "References for `RemoteSettings_*` and `Pairing_*`"
status: open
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
