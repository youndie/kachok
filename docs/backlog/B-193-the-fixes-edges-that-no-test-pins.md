---
id: B-193
title: "The edges of four recent fixes that no test pins down"
status: open
priority: P3
size: M
stage: m7-measure
---

# B-193 — The edges of four recent fixes that no test pins down

Mutation testing came to kachok through sborka's `sborka.mutation` convention (kaputt, youndie/kaputt#5).
Its first run replayed four fixes: #127 `0644df1`, #128 `804af78`, #159 `79428a4` and #160 `d5f61d3`.

```bash
LOCAL=1 ./gradlew --no-configuration-cache :control:mutationTest :engine:mutationTest \
  -Pmutation.since=0644df1~1 -Pmutation.tests=<every engine test class except FileSetTest>
```

`FileSetTest.aFreshFileIsSparseRatherThanPreallocated` fails on macOS with or without kaputt: APFS
reports the fresh file as allocated. The run on the Mac left that class out.

Counted only on the lines the four fixes wrote, by `git blame`:

| fix | module | mutants | killed | timed out | survived |
|---|---|---|---|---|---|
| #127 `0644df1` | engine | 199 | 121 | 5 | 73 |
| #127 `0644df1` | control | 16 | 7 | 0 | 9 |
| #128 `804af78` | engine | 65 | 52 | 0 | 13 |
| #159 `79428a4` | engine | 10 | 9 | 0 | 1 |
| #159 `79428a4` | control | 3 | 0 | 0 | 3 |
| #160 `d5f61d3` | control | 12 | 2 | 0 | 10 |

The whole run, including lines changed by other commits since `0644df1~1`:
- `:engine`: 291 mutants, 190 killed, 5 timed out, 96 survived, 875 s on the Mac;
- `:control`: 31 mutants, 9 killed, 22 survived.

## The holes

- **`SharedBlockBudget.bytesOf`** (#127): parsing `-XX:MaxDirectMemorySize` with a `k`, `m`, `g`
  or `t` suffix. No test passes a suffix, and every mutant of its lines survived. A wrong unit
  would size the block budget a thousand times off.
- **An asker that stops asking** (#127): `SharedBlockBudget.tryReserve` drops askers older than
  `ASKING` and counts the ones still sharing. Nothing tests the fair share once an asker has expired.
- **`Holder.blocks`** (#127): the getter can return 0 and nothing notices.
- **`TorrentSet` with no connection limit** (#127): `maxConnections` of 0 falls back to
  `RECOMMENDED_MAX_CONNECTIONS`, and nothing tests that.
- **`McpServer.mib`** (#127): the budget written in MiB. Its arithmetic can be changed freely.
- **Which block a slow peer gives up** (#128, `PiecePicker` takeover): returning block 0 instead of
  the free one survives.
- **A reject after a cancel** (#128, `Session`): the guard `link.outstanding > 0` can be inverted,
  and so can the `coerceAtLeast(0)` on a cancelled request.
- **The request key's mask** (#128, `Session.requestKey`): `0xFFFF_FFFF` + 1 makes every block of a
  piece share one key, and no test sends two blocks of one piece through a cancel.
- **The loser of a duplicate block that is already gone** (#128): `connected[other]?.let` can
  become `!!`.
- **Folders from two files** (#159, `DownloadedFiles.delete`): the deepest-first sort can be removed.
  For one file the parents already come deepest first. With two files in sibling folders, the
  common parent can come before a deeper folder and be left behind.
- **The message about files that were kept** (#159, `McpServer` removal): the text of each kept
  path can be emptied.

## Not holes

- **The retry of the rename over the lock file** (#160), held since by `ReplaceTest` ([B-237](B-237-what-a-client-changed-is-lost.md)): it only runs on Windows, where a reader holds the
  lock file open. The Windows CI job runs `SingleInstanceTest` against it, but mutation testing
  runs on macOS and Linux.
- **Messages of `require` and `check`** in `BufferPool` and `SharedBlockBudget`: their text and
  the `?.` inside them run only when the check fails.
- **The request key's shift `32` → `31` or `33`, and the mask's `- 1`**: equivalent, because a
  block's `begin` is a non-negative multiple of 16 KiB.
- **`return emptyList()` in `PiecePicker`**: kaputt replaced it with itself. Fixed in kaputt
  `0.1.0.12` (youndie/kaputt#10).
