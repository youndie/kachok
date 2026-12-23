---
id: B-217
title: "`serve --remote` is the machine's one client, and remembers"
status: open
priority: P2
size: M
stage: remote-1-door
epic: feature-remote-pairing
blocked_by: [B-200, B-215]
found_by: research
---

# B-217 — `serve --remote` is the machine's one client, and remembers

`serve` builds an engine without asking whether one is running, opens no list and reads no limits. For a
page opened beside it that was enough. With a phone on it, three things break: a restart keeps the phone
and loses its torrents; a limit set from the phone is gone; and a window started on the same machine is a
second client over the same directory of devices and the same port.

- **With `--remote`, what `kachok mcp` does since [B-136](B-136-one-engine-that-remembers.md)**: take the single-instance lock, open the list
  with `reopenStored`, keep the changes through the keeper of [B-215](B-215-what-the-socket-changes-is-kept.md), read and write the limits, and give
  way when a window starts.
- **Without `--remote` nothing changes.** Somebody may run `serve` beside a window today, and this is no
  reason to stop them. A default; the owner was not asked.
- When a window takes the engine the phone's connection ends. The devices, the instance id and the port
  are the machine's, so with the window's switch on the phone comes back by itself; with it off it sees
  what off looks like. The flag does not turn the window's switch on.

- AC: a torrent added and a limit set over the socket are there after `serve --remote` was restarted.
- AC: refused: started beside a running client it ends with exit code 1 and a sentence that says where
  the switch is, and disturbs nothing.
- AC: a window started over it has the same list, and a client that speaks `hello` is let in by the
  window with the token `serve` gave it, when the switch is on.
- AC: `serve` without `--remote`, beside a window, does what it did.
- AC: `docs/services/cli.md` and `docs/services/control.md` say who opens the list now.
- AC, for the study: `b-217.json` is in the ledger before this merges, with every field of the frozen table; the mutants' fields are filled.
- Anchors: `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/Serve.kt`, `cli/src/main/kotlin/io/github/youndie/kachok/cli/mcp/Mcp.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/SingleInstance.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/store/Reopen.kt`
