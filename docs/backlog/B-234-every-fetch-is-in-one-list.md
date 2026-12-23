---
id: B-234
title: "A magnet the window or an agent fetches is seen by every client"
status: done
priority: P2
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-216]
found_by: analysis
---

# B-234 — A magnet the window or an agent fetches is seen by every client

The window keeps the magnets it is fetching in a list of its own, and an agent's `add_torrent` fetches inside its own call. A phone
sees neither. [B-216](B-216-the-backend-fetches-a-magnet.md) makes the list; this item sends the other two through it.

A failed fetch of the window's is a line on stderr today, and its row goes. With one list it stays with its sentence.

- AC: a magnet accepted in the window is in a snapshot while it is fetched, and one sent by a phone is a row in the window.
- AC: so is an agent's. Its call still answers when the torrent is there, or with the sentence.
- AC: a fetch that failed is a row in the error state with the sentence, until it is removed; Remove works on it and on one
  that is still going.
- AC: the same magnet twice is one fetch, wherever the two came from.
- Anchors: `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/ClientModel.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/App.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpServer.kt`

## What was done

There is one `Fetches` for an engine, and whoever makes the engine makes it: the window, `kachok serve` and `kachok mcp`. Phones and
agents get the same one.

**The dialog of a magnet asked where to save it and was not listened to.** Its torrent went to the folder of the settings, in the
settings' order, whatever was chosen. It goes where the dialog said now.

**A torrent is in the list before its files are looked at**, an agent's and a magnet's of the window too, as
[B-216](B-216-the-backend-fetches-a-magnet.md) made it for the socket. One that was being looked at could not be taken off.

**The same magnet in the window again** starts nothing and selects its row. An agent and a phone get a sentence.

**Pause was offered for a row without a torrent**, and did nothing. It says why it cannot.

Nothing new is drawn: the *Error* row and the banner are the ones a torrent that cannot be opened has. Its own *Remove…* does
nothing, as before: [B-235](B-235-a-torrent-that-cannot-be-opened-cannot-be-removed.md).
