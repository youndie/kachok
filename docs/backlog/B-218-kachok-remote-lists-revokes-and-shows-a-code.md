---
id: B-218
title: "`kachok remote` lists the devices, revokes one and shows a new code"
status: done
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-217]
found_by: analysis
---

# B-218 — `kachok remote` lists the devices, revokes one and shows a new code

`serve --remote` prints one code when it starts, and it lives for two minutes. After that nobody can pair
a second phone without a restart, and nobody can shut out a lost one at all: the window has a section for
that and `serve` has a terminal it does not read.

- **A second command, through the lock.** `SingleInstance` already lets one process ask another for
  something, with a secret only this user can read; it gains a word. Rejected: reading keys in `serve`'s
  own terminal, which is not there when it runs as a service; and deleting the record by hand, which
  leaves the phone connected.
- It works the same when the running client is a window.
- The name and the form of the command are a default; the owner was not asked.

- AC: it lists the devices with the dates the window shows, revokes one by what the list prints, and
  prints a new code with its QR code; the connected phone is closed when it is revoked.
- AC: refused: a device that is not in the list, a client whose listener is off, and an older client that
  does not know the word are each a sentence and exit code 1.
- AC: no client is running: it says so, exit code 1, and the devices it can read from the disk are listed
  but none is changed.
- AC: `docs/services/cli.md` §2 and `docs/services/control.md` §2 describe it.
- AC, for the study: `b-218.json` is in the ledger before this merges, with every field of the frozen table; the mutants' fields are filled.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/SingleInstance.kt`, `cli/src/main/kotlin/io/github/youndie/kachok/cli/Arguments.kt`,
  `cli/src/main/kotlin/io/github/youndie/kachok/cli/Main.kt`

## What was built — 2026-12-23

`kachok remote`, `kachok remote code` and `kachok remote revoke <id>`. `SingleInstance` knows the word `remote`; behind it
`RemoteDesk` answers for whoever holds the lock. `serve --remote` is the one that does today. A window has no listener before
[B-202](B-202-the-window-s-section-remote-control.md), which gives its `SingleInstance` a `RemoteDesk` and gets this command with it.

- **The form of the command is a default**, as the item says. The owner has not been asked.
- **A device is named by the beginning of its id**, eight characters or as many as tell them apart. Names are not unique:
  two phones of one model are called the same.
- **An older client greets and hangs up**, because it does not know the word. The command tells that apart from a client that
  answers and lets nobody in, and from none.
- **The mutants of the first run**: 77 in `:cli`, 8 survivors; 57 in `:control`, 36, because only `:cli`'s tests had reached the
  desk. It has tests of its own now. After them 5 of 77 and 12 of 57.
