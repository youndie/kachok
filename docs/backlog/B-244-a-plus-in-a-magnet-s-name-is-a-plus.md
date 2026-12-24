---
id: B-244
title: "The name in a link is \"From+a+link\""
status: done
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

## What was done

In `dn` a `+` is read as a space before the percent signs are, so `%2B` stays a plus. `tr` and `xt` are read as they were. The one who writes a plus into a
name without encoding it now gets a space: `C++` in such a link is "C  ". Links with a space written as `+` are the common ones, and the
name is shown only until the metadata is there.

The name of what is saved does not come from it: `MetadataAssembly.finish` builds the torrent from the metadata's own `info`.

`MagnetParserTest#aPlusInTheNameIsASpaceAndInATrackerAPlus`. Broken by hand three ways, all caught: the plus of a
tracker read as a space, every plus read so, and `%2B` turned into a space with the rest.
