---
id: B-244
title: "The name in a link is \"From+a+link\""
status: open
priority: P3
size: S
stage: m9-swarm
epic: feature-metainfo
found_by: walk
---

# B-244 — The name in a link is "From+a+link"

Found on 2026-12-24 in [the walk](B-211-the-walk-through-control.md). A magnet link with `dn=From+a+link` is a row called "From+a+link", in the window and on the phone, until its
metadata is there. Sites that make their links with a form encoder write spaces so.

[B-05](B-05-magnet-link-parsing.md) left `+` alone on purpose, because in a tracker's URL it is a plus more often than a space. That holds for
`tr` and says nothing of `dn`.

- AC: in `dn` a `+` is a space and `%2B` is a plus. In `tr` nothing changes.
- AC: a file name is never made of it: the name of what is saved comes from the metadata.
- Anchors: `engine/src/commonMain/kotlin/io/github/youndie/kachok/engine/metainfo/MagnetLink.kt`
