---
id: B-216
title: "The backend fetches a magnet, and a snapshot shows it being fetched"
status: open
priority: P1
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-205, B-215]
found_by: research
---

# B-216 — The backend fetches a magnet, and a snapshot shows it being fetched

**Provisional.** The analysis of `feature-remote-control` has not been done. It is done just before this
stage starts, after [B-205](B-205-the-walk-through-pairing.md), and it may change, split or drop this item; the acceptance below is the brief's.


`addMagnet` is in the contract and `Backend` answers it with "this backend does not do that yet",
whatever the link. The MCP server fetches one with the engine's `fetchMetainfo`; the window does too, and
keeps the row it shows meanwhile outside the `TorrentSet`, so that a snapshot has no trace of it. A phone
would see nothing for minutes and then a torrent, or nothing and then nothing.

- What such a row looks like on the wire is this item's to decide (research, Open question 9).

- AC: a magnet sent over the socket becomes a torrent in the default directory, and is kept.
- AC: while it is being fetched every client sees it, the ones the window started included.
- AC: refused: a link that is not a magnet, a duplicate, and a swarm that did not answer are each a
  sentence, the last when it happens and not when the link was sent.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`, `control/src/main/kotlin/io/github/youndie/kachok/control/mcp/McpServer.kt`,
  `ui/src/desktopMain/kotlin/io/github/youndie/kachok/ui/session/ClientModel.kt`
