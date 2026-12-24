---
id: B-210
title: "This client, on the phone: its limits, and forgetting it"
status: done
priority: P2
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-207]
---

# B-210 — This client, on the phone: its limits, and forgetting it

Forgetting is built in [B-204](B-204-the-phone-is-paired.md), on the page that stands in for the list. It moves here.

- AC: a limit set on the phone is in the window's settings, and is still there after a restart.
- AC: zero is no limit, and is shown in words. A limit is typed in KiB/s, as in the window, so that every value the window
  can set can be shown; it is read in the unit that suits it.
- AC: a value the backend refuses shows its sentence and keeps what was typed; with the backend down
  nothing can be set and the page says why.
- AC: forgetting returns to pairing and deletes the token.
- AC: parity for every `RemoteClient_*`, and goldens for what the canvas only describes ([B-206](B-206-references-for-the-list-and-what-hangs-off-it.md)).
- Anchors: `remote/src/commonMain/kotlin/io/github/youndie/kachok/remote/client/ClientScreen.kt`,
  `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/store/StoredLimits.kt`

## What was done

The page is [screen-remote-client](../screens/screen-remote-client.md). The sliders in the list's header open it, and forgetting is there and nowhere
else.

**Decided while drawing it**, because the canvas does not say it:

- A limit is sent alone, so that one set in the window a second before is not put back by the phone.
- The sheet begins with the value the limit has, and with an empty field where there is none.
- While one limit waits, another cannot be set.
- Before the first snapshot the page has no limits to show: it has the name, the address, the bar of the list, and *Forget this client*.

**Not as drawn:** the third row is a pixel higher than its artboard's, whose lower rule is inside the 56, so the sentence under it stands a
pixel lower.

**Parity:** `Content` 2.95, `Editing` 3.24, `ForgetDialog` 2.96 %.

**Mutants:** 104 on the first run, 96 killed. Seven of the other eight were holes in the tests. On the last run 102 of 104. One of the two is a press on a sheet when the page is another one, which cannot be; the other, a nine that is not a digit, has a test since.

**The live run**, on an emulator with Android 16 against `kachok serve --remote`:

- 5120 KiB/s down, zero up with the keyboard's own button, and three downloads: each was on the page as "5.00 MiB/s", "No limit" and "3", and in the
  computer's `limits.properties` in bytes. The caps on connections there were left as they are. After `serve` was started again all three were
  still there.
- With `serve` stopped under an open sheet, the page said that the computer did not answer, kept the number, and neither button could be
  pressed. The rows were dimmed and did not open. When `serve` went on, it did what it had been asked.
- A number survived the phone being turned.
- *Forget* with the computer stopped led to the pairing's first page, and the file with the pairing was gone.
- Not seen: a refusal of a limit, which this phone gives the computer no reason for; a test has it. The window itself is
  [B-211](B-211-the-walk-through-control.md)'s: a test has what its settings show of a limit set elsewhere.
