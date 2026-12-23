---
id: B-226
title: "Which of two phones with one name is thrown out cannot be told"
status: done
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: walk
---

# B-226 — Which of two phones with one name is thrown out cannot be told

Found on 2026-12-23 in [the walk](B-205-the-walk-through-pairing.md). A phone's row is its model, the day it was paired
and when it last connected. Two phones of one model, paired on one day and both connected, are two rows with the same
words. The date was meant to tell them apart, and does from the second day on.
The question *Revoke* asks is the same twice as well: `sdk_gphone64_arm64, paired 2026-12-23, connected now`.

One phone makes several such rows by itself. *Forget this client* deletes the pairing from the phone and tells the
computer nothing, so a phone that forgets and pairs again is one more row each time: at one moment of the walk two
phones had five. `kachok remote` prints the beginning of an id and the time it was paired, which is enough there and is
nowhere in the window.

- Done looks like: two rows, and the two questions they lead to, always differ. The time of pairing beside the day is
  the least that does it.
- AC: a test with two phones of one name paired in one day, both connected, finds different words in the rows and in
  the dialogs.
- Not here: whether a phone that forgets should say so to the computer. The rule that the computer lists it until it is
  revoked there is the feature's own.
- Anchors: `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/RemoteControlSection.kt`,
  `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/remove/RevokeDevice.kt`

## What was done

**A row says the day, and more only where the day is not enough.** Among phones of one name, the first of these that no
other has: the day; the day and the minute; the minute and the first eight characters of the id, which is what `kachok remote`
prints. A list without namesakes looks as the design has it.

**The question was one line, and the longer words did not fit it.** It breaks into two now.

Each was taken out again to see its test fail: `RemoteControlTest.twoPhonesOfOneNameNeverHaveTheSameWords` without the
minute and without the id, `RemoteSectionTest.theQuestionShowsAllOfWhatTellsAPhoneApart` with the question on one line. `:ui`
has no mutation testing.

*Revoke* is still called by the phone's name alone to a screen reader, so two of a name have two buttons it reads alike; the
row before each of them tells them apart.
