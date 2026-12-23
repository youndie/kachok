---
id: B-225
title: "A scanner that does not arrive is \"still being fetched\" at every press"
status: open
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
seconds. "In a minute" sends
the person back to the same sentence, as often as they believe it.

- Done looks like: after a press that found no scanner a second time, the sentence promises no time and typing is what
  is offered. Whether Play services can be asked for the state of the download, and not only for the module, is to be
  looked up in its documentation first.
- AC: a test over a scanner that is being fetched twice in a row sees two different sentences.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/RemoteModel.kt`,
  `remote/src/androidMain/kotlin/io/github/youndie/kachok/remote/pairing/SystemScanner.kt`
