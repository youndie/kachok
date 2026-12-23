---
id: B-227
title: "A phone cannot be thrown out while the switch is off"
status: done
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: walk
---

# B-227 — A phone cannot be thrown out while the switch is off

Found on 2026-12-23 in [the walk](B-205-the-walk-through-pairing.md). With the switch off the window shows no phones,
and `kachok remote revoke <id>` answers:

> kachok: the kachok that is running lets no remotes in: turn on Remote control in its window, or stop it and start
> kachok serve --remote

`kachok remote` lists the phones at that moment. With no kachok running at all it is the same.

Whoever lost a phone turns the switch off first, which is right: nobody gets in. To throw the phone out they have to
turn it on again, and a phone that is in somebody's hand and tries every few seconds may be in before the press on
*Revoke*. Nothing of a revocation needs the port: it deletes a record.

- Done looks like: *Revoke* works with the switch off, in the window and from the command.
- AC: a phone revoked while the switch is off is told "this device is no longer paired" at its first attempt after the
  switch is on.
- The design has no artboard of *Off* with phones in it, so what that state shows is to be decided before it is built.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/remote/RemoteDesk.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/RemoteControl.kt`,
  `cli/src/main/kotlin/io/github/youndie/kachok/cli/Remote.kt`

## What was done

**What *Off* shows with phones in it is the owner's decision** (2026-12-23): the rows of *Devices* with *Revoke*, under
"They cannot connect while this is off.", and none of the rest. With nobody paired it is as the design has it.

**The window keeps the devices whether or not it listens**, so what is thrown out while the switch is off is unknown to the
port that opens later. `RemoteDesk` answers for them without a listener: it revokes, and says where the switch is to
everything else.

**With no kachok running `kachok remote revoke` deletes the record itself.** Then it asks once more whether a client runs:
one that started meanwhile may have read the record already, and is told to revoke it too.

**A record that cannot be deleted is not reported as revoked by the command any more.** It said so before with the client
running as well, and only the window's row told the truth.

Not done: while the port cannot be opened (*BindFailed*) the window still shows no phones. The switch turned off shows
them, and the command works.
