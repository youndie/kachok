---
id: B-217
title: "`serve --remote` is the machine's one client, and remembers"
status: done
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

## What was built — 2026-12-23

`Remembered` is what `kachok mcp` did, moved out of it, so that both commands open one list the same way. With `--remote`
the command claims the lock before it builds anything.

- **An agent attaches to it too.** `SingleInstance` offers what its holder answers, and a holder that answers no agent would
  leave `kachok mcp` with an engine-less client. Nobody had asked for it; leaving it out would have been a third kind of client.
- **A signal stops the torrents first.** `serve` had nothing to write down before, so its end was the process's. Now a
  restart that did not wait would check every file again.
- **The first run's limits.** `mcp` starts with them when nothing was kept, and `serve` started with none. With `--remote` it
  does what `mcp` does.
- **Where the switch is**: the sentence names *Remote control*, the section
  [B-202](B-202-the-window-s-section-remote-control.md) draws. Until then a window has no such switch, and the sentence says "or stop it
  first" as well.
- **A sentence that can be wrong.** `SingleInstance.claim` answers null for a running client and for a configuration directory
  nobody can write to, and the command says the first of both. `mcp` has had the same since B-136.
- **The mutants of the first run**: 71 in `:cli`, 17 survivors. Seven were one hole, that a torrent of the list which cannot
  be opened again is named; a test holds it now. The pull request says why each of the ten left may stay.
