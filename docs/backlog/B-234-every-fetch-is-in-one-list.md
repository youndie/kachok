---
id: B-234
title: "A magnet the window or an agent fetches is seen by every client"
status: open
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
