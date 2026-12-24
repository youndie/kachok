---
id: B-241
title: "A torrent that the disk refuses is not answered"
status: done
priority: P1
size: S
stage: remote-2-control
epic: feature-remote-control
found_by: walk
---

# B-241 — A torrent that the disk refuses is not answered

Found on 2026-12-24 in [the walk](B-211-the-walk-through-control.md). A torrent of 160 MiB was sent from the phone to a computer whose disk had 58 MiB left. After ten seconds the
phone said:

> The computer did not answer.

It did not, though it was there: `Backend.open` threw `IOException: No space left on device`, `add` catches only
`IllegalArgumentException`, and the exception ended in the client's standard error. The same with a file that may not be
written. A person with this sentence looks at the Wi-Fi.

What had been created stays: a file of 57 MiB of a torrent that is in no list, on a disk that is now full.

- AC: an addition that the disk refuses is refused, with the system's reason and the folder, over the socket and to an agent.
- AC: no other request can end without an answer because of an exception of the disk. The list of requests is gone through, and what each
  does is written here.
- AC: files that the refused addition created are deleted. One that was there before is not touched.
- The window's own *Add* goes the same way through `open` and catches nothing either: [B-247](B-247-an-add-the-disk-refuses-closes-the-window.md).
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/storage/FileSet.kt`

## What was done

**The answer.** `TorrentSet.addOrSayWhy` turns what the disk said into a sentence: which torrent, which folder and why. The socket and
the agents' `add_torrent` both add through it. A magnet has it in its row, since nobody waits for an answer by then. Nothing is
remembered of a torrent that was refused, and the same one can be added again once the cause is gone.

A `FileSystemException` has the path as its message and often nothing else, so the reason is taken from the class where the system
gave none: "access denied", "is in the way", "is not there".

**The files.** `FileSet.open` deletes the files and the folders it made when it cannot open them all, and sets a file it lengthened back
to the length it had. The folder the torrent was to be saved in stays, if it is a new one.

**The other requests.** Each was read for what it does on the disk:

| Request | On the disk | When the disk refuses |
|---|---|---|
| `addTorrent` | the folders and files, then the list of torrents | was not answered; is refused |
| `addMagnet` | nothing until the metadata is there | its row says why; it did before, without the folder |
| `pause`, `resume`, `sequential` | one flag in the torrent's record | the flag is lost, which goes to standard error |
| `recheck`, `announce` | nothing here: they are commands to the session | the session's own *Error* |
| `move` | copies, then deletes | was answered already, by `move` itself |
| `setLimits` | `limits.properties` | written by whoever follows the limits, not by the request |
| `remove` | the record and the resume record | the record stays, which goes to standard error ([B-243](B-243-a-torrent-removed-without-its-disk-comes-back.md)) |
| `removeWithData` | the same, and the files | was answered already: the first file, and how many more |
| `pair`, `hello` | nothing: on this side they are only refused | |

So one of them could go unanswered. For the next one that can, `Backend` answers any `IOException` of any request, and the agents'
`tools/call` any of a tool.

**When a disk is full.** The walk's example was found with a build that runs on JetBrains Runtime 25, which writes a new file out in full
([B-246](B-246-a-jetbrains-runtime-writes-a-new-file-in-full.md)). On the runtime of the released packages a new file takes no space, so an addition to a full disk is
accepted there, and the torrent is in *Error* when the first block does not fit. A folder that may not be written is refused at once on
both.

**Seen live**, on an emulator with Android 16 against the window with its downloads on a volume of 60 MiB: the same torrent of 160 MiB, and
the phone said "payload.bin cannot be saved in …/Downloads: No space left on device". The volume was empty afterwards.

**Mutants:** 31 on the item's lines, 23 killed on the first run. Reading the other eight found two things: a condition that nothing needed, and folders left behind
when the making of them fails half way, which has a test since. On the last run 23 of 28. Two of the five are words for standard error. One changes nothing. One is a
file that appears between the look and the making of it, and one is the closing of channels when a later one cannot be opened, though every
file could be sized; no test makes either happen.

The first runs did not begin: the mutation plugin gave `Crypto.kt` and `Crypto.jvm.kt` one table, so the class did not load. That is fixed in its next
version (youndie/kaputt#35). Until this repository has it, `:engine` and what is tested through it are mutated in a copy with one of the two
renamed, and so the raw files name `CryptoJvm.kt`. One of its mutants survived and is older than this item:
[B-248](B-248-a-short-key-of-the-handshake-is-not-tested.md).
