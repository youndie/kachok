---
id: B-211
title: "The walk through the list, on the window and a phone"
status: done
priority: P1
size: S
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-208, B-209, B-210, B-238]
---

# B-211 — The walk through the list, on the window and a phone

- AC: as [B-205](B-205-the-walk-through-pairing.md), for this feature: every control pressed and every one of its twenty-two states reached, as
  the person at the computer and as the person with the phone, one command refused and one made with the
  backend down.
- AC: its record is in the ledger, and what it found is filed with `found_by: walk`.

## The walk of 2026-12-24

From 10:08 to 10:47, by one agent. The last ten minutes went into repeating what had been found, until it was known what does it.

**The stand.** The window of [B-210](B-210-this-client-its-limits-and-forgetting-it.md)'s branch on macOS, whose code is `main`'s at `e49d8cc`, with a
home directory of its own, and a swarm of one seed with a torrent of 160 MiB. The phone was an emulator with Android 16 on a second Mac. It was
given the computer's address in the home network and carried there as in [B-205](B-205-the-walk-through-pairing.md), by a redirect
inside the emulator and an ssh tunnel. The window's clicks went into its own process.

| Asked | As the person with the phone | As the person at the computer |
|---|---|---|
| the three limits | set, changed, set to none; the field takes a number, *No limit* clears it | the settings show each at once, and so does the status bar |
| a `.torrent` | chosen, taken back, chosen again, added; it downloads | the row is there, selected |
| the same one again | refused in the computer's words, the file is still chosen | nothing |
| a link | not a magnet: said under the field, *Add* does nothing; one without a tracker and with the DHT off: *Error* and why; one with a tracker: *Getting the metadata*, and after a minute why there is none | the same rows |
| pause and resume | from the page and from the sheet; "Pause sent", then the state | pressed in the window, and the phone's page follows |
| one download at a time | the second one is "Waiting for its turn", and is again after a restart | *Queued* |
| *Remove* | asks, *Cancel* keeps; the files stay | the row goes |
| *Remove with data* | asks, the files are gone; one that may not be deleted: **the command that was refused**, said above the list until dismissed | the row goes |
| removed in the window under the phone's open page | "This torrent was removed", and back to the list | *Remove torrent* |
| the window closed | the last list, "Not connected — trying again", nothing can be pressed but closing; after half a minute *Pair again*, which can be left | |
| the window opened again | connected without a press, within ten seconds | |
| the app started with nobody there | *Connecting*, then *Lost* | |
| the window stopped by `SIGSTOP`, then *Pause* | **the command with the backend down**: "Pause sent", then "The computer did not answer." When the window went on, it had the pause after all, and the row said so | |
| the download disk pulled out | *Error* on the row and on the page, with the engine's sentence | the banner, and the same rows |
| revoked in the window | from an open page to *Welcome*, "this device is no longer paired" | asks first |
| *Forget this client* | *Keep it* keeps; *Forget* leads to *Welcome* | the phone is still listed, "last connected" |

**States:** 21 of 22. `Torrents_NotPermitted` was not reached: Android 16 does not ask about the local network, and the only Android 17
at hand is the owner's phone. **Controls:** 39 are drawn, 37 were pressed: not *Open settings*, which is on that state, and not *Pair again* on the
page of the computer, which is the one of the list.

**Not walked:** a real phone; Windows and Linux at the computer's end; a link opened from a browser and the turning of the phone, which
[B-238](B-238-a-link-or-a-file-opened-on-the-phone.md) and B-210 had done by hand the same day.

### What it found

| Item | |
|---|---|
| [B-240](B-240-a-file-that-is-gone-is-seeded-as-zeros.md) | a torrent whose file was deleted is complete, and seeds zeros |
| [B-241](B-241-an-add-that-the-disk-refuses-is-not-answered.md) | no space on the disk is "The computer did not answer." |
| [B-242](B-242-a-torrent-that-waits-for-its-disk-is-in-no-list.md) | a torrent that waits for its disk is in no list |
| [B-243](B-243-a-torrent-removed-without-its-disk-comes-back.md) | a torrent paused and removed without its disk comes back |
| [B-244](B-244-a-plus-in-a-magnet-s-name-is-a-plus.md) | "From+a+link" |
| [B-245](B-245-three-sentences-say-one-thing-twice.md) | three sentences say one thing twice |

The full disk of B-241 was one of a window run from the sources. In a released package it shows later, as the torrent's *Error*
([B-246](B-246-a-jetbrains-runtime-writes-a-new-file-in-full.md)).

Four of the six are about the computer's disk, and five are older than the phone. The phone's feature had never been asked what a disk
does, and its tests have a disk that always works.
