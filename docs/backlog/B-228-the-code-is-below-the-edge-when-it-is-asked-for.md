---
id: B-228
title: "The switch is turned on and the code is below the edge of the window"
status: done
priority: P2
size: S
stage: remote-1-door
epic: feature-remote-pairing
found_by: walk
---

# B-228 — The switch is turned on and the code is below the edge of the window

Found on 2026-12-23 in [the walk](B-205-the-walk-through-pairing.md), in a window of 1200 × 860. The section is near the
end of the settings, so somebody who has scrolled to its switch has it near the bottom. What turning it on adds is
below it:

- **With no phone paired,** the row of the code is there with its upper quarter in sight, a blank white square in it and
  no code. The code is made when half of the row can be seen, which is right, but nothing says that there is more below,
  and the square looks like a picture that failed.
- **With phones paired,** the first of them is at the edge and the rest are under it.
- **Turning it off** takes the rows away, everything moves down by their height, and the switch is not under the pointer
  any more. "Turn the switch off and on" is what this section itself advises for a taken port.

- Done looks like: after the switch is turned on, what it brought is in sight without scrolling, and off and on again is
  two presses at one place.
- AC: a test with the section at the end of a window of 1200 × 860 turns the switch on and finds a code without
  scrolling, and the switch where it was.
- Anchors: `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/RemoteControlSection.kt`,
  `ui/src/commonMain/kotlin/io/github/youndie/kachok/ui/settings/Settings.kt`

## What was done

`PlaceOfTheSwitch`, beside the scrolling settings. **On:** when what the switch brings has arrived, the section is
scrolled into sight from its switch down, once. **Off:** the settings do not get shorter until somebody scrolls up; the
empty room under the last row is given back as they do.

**The first press does move the switch, when it was at the edge.** What it brings is 325 dp high and there is no room for
it under a switch at the edge, so "the switch where it was" holds for the presses after it: off, and on again.

The test is the whole window at 1200 × 860, `RemoteSectionTest.whatTheSwitchBringsIsInSightAndTheSwitchStaysUnderThePointer`,
with the code and with two phones. It was seen failing without the scrolling, on the code, and without the kept room, on
the switch 152 dp lower. `:ui` has no mutation testing.
