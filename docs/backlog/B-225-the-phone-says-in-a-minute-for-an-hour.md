---
id: B-225
title: "A scanner that does not arrive is \"still being fetched\" at every press"
status: done
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: walk
---

# B-225 — A scanner that does not arrive is "still being fetched" at every press

Found on 2026-12-23 in [the walk](B-205-the-walk-through-pairing.md). *Scan the code* on a phone whose Google Play
services have not got the scanner yet says:

> The phone is still fetching its scanner. Type in what the computer shows. Or go back and scan in a minute.

On an emulator it said that 49 minutes after the app was installed, and at every press before. The phone was on the
internet; Play services had failed to fetch the module and put the next attempt off, on the other emulator by 5 120
seconds. "In a minute" sends the person back to the same sentence, as often as they believe it.

- Done looks like: after a press that found no scanner a second time, the sentence promises no time and typing is what
  is offered. Whether Play services can be asked for the state of the download, and not only for the module, is to be
  looked up in its documentation first.
- AC: a test over a scanner that is being fetched twice in a row sees two different sentences.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt`,
  `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/pairing/SystemScanner.kt`

## What was done

**The state can be asked for, and it is no answer.** Google's guide, *Manage availability for on-demand Google Play services
modules* (read 2026-12-23), has `areModulesAvailable`, which says yes or no, and an `InstallStatusListener`, which is told that a
download runs, was completed, was cancelled or failed, and how many bytes have come. Neither says when the next attempt is,
and that was what the sentence promised. So nothing more is asked of Play services.

The app remembers instead that it has said "in a minute". Every later press that finds no scanner says "The scanner has still
not arrived. Type in what the computer shows." An app that was started again says "in a minute" once more: it asks for the
scanner again when it starts, so that is a new attempt.

Not seen on a phone: the two sentences are held by a test, and nothing else about the page changed.
