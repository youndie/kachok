---
id: B-198
title: "The devices: codes, tokens and revoking, kept on the disk"
status: done
priority: P1
size: M
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-197]
---

# B-198 — The devices: codes, tokens and revoking, kept on the disk

Somebody has to know which phones were let in. Nothing in `:control` does: the only secret it keeps is
the single-instance lock's, one for everybody and new at every start.

A code:
- eight characters of an alphabet without look-alikes; case, spaces and the dash are ignored;
- one at a time, two minutes by the monotonic clock, used once; checking and using it is one step, so
  that of two phones at once one wins;
- five wrong ones cancel it. Anybody on the network can therefore cancel a code; that is the cheaper of
  the two, since the person sees a new one appear.

A device:
- a token of 256 bits from `SecureRandom`. **The disk has its SHA-256**: the configuration directory is
  in people's backups. Compared in constant time;
- one file per device, written the way everything in that directory is, to a neighbour and moved. An
  unreadable one costs that device its pairing ([B-138](B-138-one-missing-drive-does-not-cost-the-list.md) is the precedent);
- listed at its first `hello` and not when the answer to `pair` is written: that answer can be lost, and
  then there would be a row no phone knows;
- replaced when a phone that has a pairing pairs again and says which it was;
- its name is a stranger's text: cut to 64 characters, control characters dropped;
- its last connection is the last `hello` that was accepted, written on connect and on close;
- revoking deletes the record. A revoked device and one that never was are told the same.

Beside them the instance id and the port, made once.

- AC: a code works once; the second use, one after two minutes, one never shown and the sixth after five
  wrong ones are each refused, with the sentence and the reason of its own.
- AC: two threads that present the same code at once: one is let in.
- AC: a token works after the registry is opened again from the disk; a revoked one does not, before
  and after; a pairing never followed by a `hello` leaves no device.
- AC: no file contains a token, and on a system with POSIX permissions no file is readable by another
  user. On Windows the item says what was checked instead.
- AC: with one record truncated the others load, and the broken one is reported once.
- AC: setting the system clock back does not lengthen a code's life.
- AC: a name of ten thousand characters with line breaks in it is stored as 64 without them; a phone that
  pairs again and says which device it was leaves one record, and its old token is refused.
- AC: the last connection is the time of the last accepted `hello`, also after a restart.
- AC: `:control:mutationTest` leaves no survivor in the registry, or the pull request says why that one
  cannot change the behaviour.
- AC, for the study: `b-198.json` is in the ledger before this merges, with every field of the frozen table; the mutants' fields are filled.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/ConfigDirectory.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/SingleInstance.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredTorrents.kt`

## What was built — 2026-12-23

`control/remote/`: `PairingCodes`, `RemoteDevices`, `RemoteIdentity`, and the private files they share. Nothing listens yet.

- **Seven things had no answer in a document** and have one now in [control](../services/control.md) §2: what the right code
  is told after five wrong ones, that a code shown a moment ago is not a guess, that a replaced device goes at the new
  one's first `hello` and not at `pair`, that the id it names is not proved, a name with nothing left in it, what is
  written when a connection ends, and a revoked device whose file cannot be deleted.
- **On Windows** there are no POSIX permissions to read. The test reads the file's access list instead and fails when
  `Everyone` or `Users` is in it; the `windows` job runs it against the runner's own temporary directory, which is under the
  user's profile as `%APPDATA%` is.
- **The mutants of the first run**: 216, 26 survivors. Six could not change anything, in code that is gone now. One stood for
  a real hole in the tests: a record without one of its lines, which nothing had tried. After five more tests: 184 and none.
- The study's fifth prediction, that the survivors sit on the edges of the two time limits, holds for five of the 26. Most
  were sentences nobody asserted and defaults no test used.
- The port is `RemoteIdentity.DEFAULT_PORT`, 6890, with the owner's question beside it (research, Open question 7). It is
  kept with the id, so a later default moves nobody's phone.
