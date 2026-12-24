---
id: B-233
title: "A snapshot carries every file of every torrent, every second, to a phone"
status: done
priority: P3
size: S
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-207]
found_by: analysis
---

# B-233 — A snapshot carries every file of every torrent, every second, to a phone

The snapshot is the whole state, which was decided for loopback: "a few kilobytes of JSON once a second". It has a line for
each file, of about a hundred bytes, so a torrent of ten thousand files would be about a megabyte a second over Wi-Fi, parsed by
the phone each time. That is arithmetic and was not measured.

- AC: measured with one torrent of ten thousand files and with two hundred of fifty: bytes a second, the phone's time to parse
  one, and whether the list still scrolls.
- AC: then a decision: leave it, or send a remote the files, peers and trackers only of the torrent it has open.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`

## What was measured, 2026-12-24

`kachok serve --remote` on a Mac, the app in an emulator with Android 16 on an M4, built without the debugger's switch. The torrents have no seeds, so
nothing but the snapshots moves. Twenty seconds still, then twelve swipes over the list.

| The computer has | A snapshot | A second, over the network | Parsing one, median | The app's processor |
|---|---|---|---|---|
| 200 torrents of one file | 162 KB | 163 KiB | 1.5 to 3.6 ms | 1 to 3 % of a core |
| 200 torrents of fifty files | 1407 KB | 1360 to 1420 KiB | 5.1 to 6.0 ms | 3 to 7 % |
| one torrent of ten thousand files | 1271 KB | 1180 to 1320 KiB | 4.5 to 5.8 ms | 3 to 6 % |

So the arithmetic was right about the bytes: about 11 Mbit/s of Wi-Fi for as long as the app is open.

**The list scrolls while there is processor to spare.** With 1407 KB 0.7 to 1.4 % of the frames were late, in fourteen runs; with 162 KB 0.7 to 1.5 %, in four.
The files of the torrent of ten thousand: 2.6 to 3.7 %, in three.

**When there is none, the long snapshot costs.** Other programs of that machine took three to four of its cores for a part of the time, which nobody had
planned and which is the nearest thing here to a slow phone:

| Late frames, median | 162 KB | 1407 KB | the page of ten thousand files |
|---|---|---|---|
| three pairs in turn | 14 % | 23 % | |
| 7 or 8 runs of each, busy to the same degree | 16 % | 33 % | 35 % |

**It is not the parsing.** That is in the main thread, about 10 ms with the reading of the frame, and a build that did both elsewhere was run in turn with this
one: 1.1 against 1.0 % with processor to spare, in six pairs, and 33 against 34 % without, in fifteen runs of each. What it is was not looked for.

**Not measured:** a real phone. In the first runs the load of the machine was not written down beside them; the late frames of some, up to
95 %, are in [the raw file](../research/study-remote-pipeline/raw/b-233/runs.txt) and in no figure above.

## Decision

The snapshot stays whole. A remote that is sent the files only of the torrent it has open needs a request that says which one, a state of each
connection in `Backend`, and a new protocol version. Two hundred torrents of one file are a ninth of these bytes, and a list with ten thousand
files in it is a rare one.

It is the change to make when somebody with such a list says that the phone stutters or that it eats the Wi-Fi. Parsing outside the main thread
would not help, and is not to be tried first.
