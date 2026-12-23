---
id: B-227
title: "A phone cannot be thrown out while the switch is off"
status: open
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
