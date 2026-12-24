---
id: B-207
title: "The list on the phone: rows, totals, the stale state, row actions"
status: done
priority: P1
size: L
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-206, B-232]
---

# B-207 — The list on the phone: rows, totals, the stale state, row actions

The states and the rules are [B-232](B-232-what-the-phone-knows-and-says.md)'s; this item draws them.

- AC: the list follows a real download from `:swarm`, within two seconds of the window's.
- AC: pause, resume, remove and remove with data reach the window; remove with data leaves no empty folder.
- AC: both removals ask first, in one dialog: with data "its files are deleted", without "its files stay on the computer".
- AC: the sheet and the dialog close when their torrent leaves the list. With the connection gone they stay and cannot be confirmed.
- AC: the backend stopped, the list is marked as not current within five seconds, its rates are gone, commands are disabled,
  and it recovers by itself. The permission and "lost, pair again" are pages of their own, over a list and over none.
- AC: a refused command shows the backend's sentence until it is dismissed; a newer one takes its place.
- AC: a magnet's row has one action, Remove, and no page. A tap opens its sheet, as a long press does, with its hash and the whole sentence
  of a fetch that failed.
- AC: a request on its way changes the row's state in words and nothing else in it.
- AC: the phone's JetBrains Mono has no contextual alternates, as the canvas has: they redraw `://`, `::` and `:?`. The pairing pictures were
  drawn with them, so their parity is measured again. Cyrillic is in Onest.
- AC: parity for every `Torrents_*`, and goldens for what the canvas only describes ([B-206](B-206-references-for-the-list-and-what-hangs-off-it.md)); the page that stood in for the list is gone, its fixtures too.
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/ListScreen.kt`,
  `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/list/OverTheList.kt`,
  `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`

## What was done

The page is [screen-torrents](../screens/screen-torrents.md), its feature
[feature-remote-control](../features/feature-remote-control.md). `ClientScreen.kt`, which stood in for it, is gone.

**Decided while drawing it**, because neither the canvas nor D21 says it:

- Until their pages exist: a tap on a torrent opens the same sheet as a long press ([B-208](B-208-one-torrent-on-the-phone.md)), *Add a
  torrent* does nothing ([B-209](B-209-adding-from-the-phone.md)), and the sliders ask whether to forget the computer
  ([B-210](B-210-this-client-its-limits-and-forgetting-it.md)).
- Removing a magnet asks too, and says "Nothing of it has been downloaded yet." instead of where its files are.
- What the computer says when it refuses a connection, "not ready" for one, stands under "Not connected — trying again".
- While no list has come the bar says that the phone is trying, and there is no banner.
- A disabled button on a dialog has the colour of a card: its usual one is the dialog's own.
- The sheet and the dialogs are drawn in the page, not in windows of their own, so a scrim is a button beside them and not
  around them: a button is read out as one thing, with everything that is in it.

**Parity.** Three of the nine are inside viddik's 5 %: `Connecting` 0.44, `Empty` 1.69, `RemoveDialog` 4.78. Six are not: `Content` 6.17,
`Stale` 5.52, `NotPermitted` 6.14, `Lost` 5.52, `RowActions` 5.06, `Refused` 6.31. The tolerance is as it was. What differs is
the edges of letters and a pixel of some baselines, and these six have the most text: of the pixels that differ, those not beside a
letter's edge are between 0.00 and 0.11 % of the picture. The pairing pictures, measured again without the alternates: `Welcome` 4.94,
`Manual` 2.80, `Connecting` 1.61, `Refused` 1.75, `Unreachable` 3.55.

**The live run**, on an emulator with Android 16 against `kachok serve --remote` and a swarm of one seed:

- The phone had each of forty snapshots within half a second of a client on the computer; the two clocks were compared to 0.2 s.
- *Pause* showed as paused at the computer within two seconds, *Resume* and both removals too. *Remove* left the files. *Remove with
  data* of a torrent of two files in two folders left the download directory empty.
- With `serve` stopped the page said so at the first look, three seconds later, and was back at the first look after it went on.
- A question that was open when the connection went stayed, could not be confirmed, and could be once it was back.
- Not tried: the owner's phone, and a refusal, which the page cannot provoke by itself. Tests hold the second.

**Seen and left:** 9.995 MiB is written "10.00 MiB", with a fourth figure, here as in the window: the decimals are chosen before the
rounding. On 360 dp the words of a state are cut when two rates stand beside them.
