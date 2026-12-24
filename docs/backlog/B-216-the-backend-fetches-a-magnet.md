---
id: B-216
title: "The backend fetches a magnet, and a snapshot shows it being fetched"
status: done
priority: P1
size: M
stage: remote-2-control
epic: feature-remote-control
blocked_by: [B-215]
found_by: research
---

# B-216 — The backend fetches a magnet, and a snapshot shows it being fetched

`addMagnet` is in the contract and `Backend` answers it with "this backend does not do that yet",
whatever the link. The MCP server fetches one with the engine's `fetchMetainfo`; the window does too, and
keeps the row it shows meanwhile outside the `TorrentSet`, so that a snapshot has no trace of it. A phone
would see nothing for minutes and then a torrent, or nothing and then nothing.

**What it looks like was decided by the feature's analysis** ([research D21](../research/research-architecture.md)): the snapshot has a second list, `fetching`, with
a hash, a name when the link has one, and the sentence when it failed. It is not a torrent with its fields blank.

**A failure stays.** A fetch takes minutes and a phone is connected only while somebody looks at it, so a sentence sent to
whoever asked goes to a connection that has ended.

- AC: a magnet sent over the socket becomes a torrent in the default directory, and is kept.
- AC: while it is being fetched every client of the socket has it in `fetching`.
- AC: a swarm that did not answer leaves it there with the sentence. Sending the link again tries again.
- AC: `remove` with its hash takes it off, and stops a fetch that is still going. It is not kept over a restart.
- AC: refused at once: a link that is not a magnet, a torrent the set has, a magnet that is being fetched.
- AC: a new reply, `added`, with the hash, to the client that asked: for a file when it is in the set, for a magnet when
  its fetch has begun.
- AC: a removal with data that could not delete files says it once, with the first of them and how many more.
- Not this item: the window's own fetches and an agent's, which are [B-234](B-234-every-fetch-is-in-one-list.md)'s.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/socket/Backend.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/Snapshot.kt`,
  `wire/src/commonMain/kotlin/io/github/youndie/kachok/wire/Protocol.kt`,
  `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/runtime/MagnetFetch.kt`

## What was done

`Fetches` in `:control` is the list; `Backend` puts it into every snapshot, and `Fetches.of` asks the swarm as the window does,
the DHT included. `serve` and the window each make one for their backend.

**A torrent that cannot be opened is a failed magnet.** The set refuses one whose files another torrent owns, and by the time
the metadata is here only the magnet's row can say so.

**A torrent is started after it has left the list.** Its files are looked at first, which can take minutes, and it is in the
snapshot's torrents all that time. One that is removed meanwhile has its files closed under whoever reads them; that ended in a
stack trace on stderr, for a torrent from a file too, and is nothing now.

No version is raised: an older client does not know `fetching` and reads past it, and gets `added` only for what it asked.
