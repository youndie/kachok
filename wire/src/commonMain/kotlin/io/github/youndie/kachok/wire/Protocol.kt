package io.github.youndie.kachok.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What a client and the engine say to each other, as plain data.
 *
 * The browser cannot run the engine — it has no TCP or UDP sockets, which is research Risk 4 — so
 * the headless client is the backend and the browser build of the UI is its client
 * ([B-40](../../../../../../../../docs/backlog/B-40-wasmjs-ui-is-a-client-of-the-headless-engine.md)).
 * The desktop build runs the engine in-process and never uses any of this; what makes that possible
 * is that the engine's own API was always a `StateFlow` of plain state plus a channel of commands,
 * so putting it behind a socket is serialisation rather than redesign.
 *
 * **Its own module, and not part of `:engine`.** The engine's classes reach for sockets, files and
 * `MessageDigest`; a browser target that depended on it would be a target with nothing behind it.
 * This module has one dependency, and it is the serialisation format.
 *
 * **Not a copy of `SessionState`.** Two of that class's fields cannot cross a wire at all —
 * `Command.AcceptPeer` carries a live connection — and several of the rest are of no use to a
 * surface. What travels is what a client draws and what a person can ask for.
 */
@Serializable
public class Snapshot(
    /** Every torrent the backend holds, in no particular order; the client sorts. */
    public val torrents: List<TorrentState> = emptyList(),
    /** The port the peer listener actually bound, which is not always the one that was asked for. */
    public val listenPort: Int = 0,
    /** Nodes in the routing table, or null when the DHT was never asked for — a different fact. */
    public val dhtNodes: Int? = null,
    /** The external port the router forwards to [listenPort], or null when it forwards nothing. */
    public val mappedPort: Int? = null,
    /**
     * What came of asking the router to forward [listenPort], in words: "mapped to 6881", or
     * "not mapped: …" with the reason ([B-140](../../../../../../../../docs/backlog/B-140-the-snapshot-reports-the-network.md)).
     */
    public val portMapping: String? = null,
    /**
     * The client's own limits, across every torrent
     * ([B-151](../../../../../../../../docs/backlog/B-151-one-limit-for-the-whole-client.md)): bytes a
     * second asked for and served, and how many downloads run at once. Zero is no limit, in each.
     */
    public val downloadLimitBytesPerSecond: Long = 0,
    public val uploadLimitBytesPerSecond: Long = 0,
    public val maxActiveDownloads: Int = 0,
    /**
     * The caps on connections and on dials in flight across every torrent, and what is held now
     * ([B-152](../../../../../../../../docs/backlog/B-152-one-cap-on-connections-for-the-whole-client.md)).
     * Zero is no cap.
     */
    public val maxConnections: Int = 0,
    public val maxDialsInFlight: Int = 0,
    public val connections: Int = 0,
    public val dialling: Int = 0,
    /**
     * Which snapshot this is, counting from one. Not a timestamp.
     *
     * A client wants to know whether what it is holding is older than what just arrived, and a wall
     * clock answers that only when both ends share one — which a protocol whose whole point is that
     * the client may be somewhere else cannot assume. A counter needs no clock, no timezone and no
     * agreement, and it is monotonic by construction.
     */
    public val sequence: Long = 0,
    /**
     * The magnets whose torrents are not here yet, in the order they were asked for, and the ones that never
     * came ([B-216](../../../../../../../../docs/backlog/B-216-the-backend-fetches-a-magnet.md)). Not among
     * [torrents]: there is no size and no session to say anything of. After them the torrents of the list that
     * cannot be opened, which have no session either: [FetchState.isRemembered].
     */
    public val fetching: List<FetchState> = emptyList(),
)

/**
 * A magnet that is being fetched, or that was given up, or a torrent that is not open. [Request.Remove] takes each of
 * them off the list.
 */
@Serializable
public class FetchState(
    /** As [TorrentState.infoHash], and the torrent will have the same. */
    public val infoHash: String,
    /** What the link calls it, which need not be what the torrent is called. */
    public val name: String? = null,
    /** Why it was given up, or is not open. Null while it is being fetched. */
    public val failure: String? = null,
    /**
     * No magnet but a torrent of the list that cannot be opened, say because its disk is not there
     * ([B-242](../../../../../../../../docs/backlog/B-242-a-torrent-that-waits-for-its-disk-is-in-no-list.md)). It
     * leaves files behind when it is removed. A client that does not know this field shows a failure and its reason.
     */
    public val isRemembered: Boolean = false,
)

/**
 * One torrent, as much of it as a surface draws.
 *
 * Every figure a row or a details panel needs, and nothing else: this is the payload that goes over
 * the socket once a second per torrent, and a field nobody reads is bytes on the wire for ever.
 */
@Serializable
public class TorrentState(
    /** Forty lowercase hex characters. The identity everywhere: rows, commands, resume records. */
    public val infoHash: String,
    public val name: String,
    public val totalLength: Long,
    public val pieceCount: Int,
    public val completedPieces: Int = 0,
    public val downloaded: Long = 0,
    public val uploaded: Long = 0,
    public val left: Long = 0,
    public val connectedPeers: Int = 0,
    public val unchokedPeers: Int = 0,
    public val outstandingRequests: Int = 0,
    public val knownPeers: Int = 0,
    public val hashFailures: Int = 0,
    public val verifiedPieces: Int = 0,
    public val verifyingOf: Int = 0,
    public val downBytesPerSecond: Long = 0,
    public val upBytesPerSecond: Long = 0,
    public val paused: Boolean = false,
    /** Waiting for a turn under [Snapshot.maxActiveDownloads]; never together with [paused] (B-151). */
    public val queued: Boolean = false,
    public val isComplete: Boolean = false,
    /** Pieces are asked for in order, both ends of each file first, rather than rarest first (B-89, B-121). */
    public val sequential: Boolean = false,
    /** The tracker's own words, not this client's summary of them. */
    public val trackerError: String? = null,
    public val lastPeerError: String? = null,
    /** Non-null means a loop of the session failed and somebody has to look. */
    public val sessionError: String? = null,
    public val files: List<FileState> = emptyList(),
    public val peers: List<PeerState> = emptyList(),
    public val trackers: List<TrackerState> = emptyList(),
)

@Serializable
public class FileState(
    public val path: String,
    public val length: Long,
    /** Verified bytes of *this file*, which is not the pieces that touch it. */
    public val verifiedBytes: Long = 0,
    public val wanted: Boolean = true,
    /** `skip`, `normal` or `high` — the engine's own words, lower-cased, so a page can show them without a table. */
    public val priority: String = "normal",
)

@Serializable
public class PeerState(
    public val address: String,
    public val client: String = "",
    public val choking: Boolean = true,
    public val interested: Boolean = false,
    public val downBytesPerSecond: Long = 0,
)

@Serializable
public class TrackerState(
    public val url: String,
    public val status: String,
    public val message: String? = null,
)

/**
 * What a surface can ask of the backend.
 *
 * Deliberately *not* the engine's `Command`: that one carries a live `PeerConnection` in
 * `AcceptPeer`, which is a thing no wire can hold, and it is per session rather than per client.
 * This is the set the desktop toolbar already sends, which is the honest measure of what a surface
 * needs — a second client asking for more than the first one does would be a client that is not
 * this application.
 *
 * `Remove` and `RemoveWithData` are two commands and not one with a flag, because the flag is the
 * difference between "take it off the list" and "delete the files", and a default is how that goes
 * wrong.
 */
@Serializable
public sealed interface Request {
    @Serializable
    @SerialName("pause")
    public class Pause(
        public val infoHash: String,
    ) : Request

    @Serializable
    @SerialName("resume")
    public class Resume(
        public val infoHash: String,
    ) : Request

    @Serializable
    @SerialName("recheck")
    public class Recheck(
        public val infoHash: String,
    ) : Request

    @Serializable
    @SerialName("announce")
    public class Announce(
        public val infoHash: String,
    ) : Request

    /**
     * The order pieces are asked for: `on` is in order with both ends of each file first, off is
     * rarest first ([B-133](../../../../../../../../docs/backlog/B-133-sequential-over-mcp-and-the-wire.md)).
     */
    @Serializable
    @SerialName("sequential")
    public class Sequential(
        public val infoHash: String,
        public val on: Boolean,
    ) : Request

    /**
     * The torrent's files and its resume record to another directory, keeping its progress
     * ([B-134](../../../../../../../../docs/backlog/B-134-move-a-torrent-s-data.md)). A directory in the
     * backend's own filesystem, like [AddTorrent]'s.
     */
    @Serializable
    @SerialName("move")
    public class Move(
        public val infoHash: String,
        public val directory: String,
    ) : Request

    /**
     * The client's own limits (B-151). A null field is left as it is; zero is no limit.
     *
     * Not per torrent: one budget for the whole client is what a link that is shared needs, and a
     * per-torrent limit times the torrents running is not a limit.
     */
    @Serializable
    @SerialName("setLimits")
    public class SetLimits(
        public val downloadBytesPerSecond: Long? = null,
        public val uploadBytesPerSecond: Long? = null,
        public val maxActiveDownloads: Int? = null,
        public val maxConnections: Int? = null,
        public val maxDialsInFlight: Int? = null,
    ) : Request

    @Serializable
    @SerialName("remove")
    public class Remove(
        public val infoHash: String,
    ) : Request

    @Serializable
    @SerialName("removeWithData")
    public class RemoveWithData(
        public val infoHash: String,
    ) : Request

    /**
     * A `.torrent`, as its own bytes.
     *
     * Base64 rather than a path: the client may not be on the machine the backend runs on — that
     * is the whole point of there being a wire — and a path it can see means nothing there.
     */
    @Serializable
    @SerialName("addTorrent")
    public class AddTorrent(
        public val base64: String,
        /** Where to save it, in the backend's own filesystem, or null for its default. */
        public val directory: String? = null,
    ) : Request {
        public companion object {
            /**
             * The largest a remote may send, before it is base64: about a hundred and fifty thousand pieces. A
             * client says so to the person; the backend hangs up on a longer message without reading it.
             */
            public const val MAX_BYTES: Int = 3 * 1024 * 1024
        }
    }

    @Serializable
    @SerialName("addMagnet")
    public class AddMagnet(
        public val link: String,
        public val directory: String? = null,
    ) : Request

    /**
     * A remote that has no token asks for one, with the code the person reads off the computer
     * ([B-197](../../../../../../../../../docs/backlog/B-197-wire-pair-hello-and-why-a-refusal.md)).
     *
     * It carries [version] as [Hello] does: without it a remote spends the code, is listed, and is
     * refused straight after.
     */
    @Serializable
    @SerialName("pair")
    public class Pair(
        public val code: String,
        /** What the person will see in the list of devices. */
        public val name: String,
        public val version: Int,
        /** The device it was, when this backend had paired it before: that record is replaced. */
        public val deviceId: String? = null,
    ) : Request

    /** A remote that has a token says who it is; nothing else is carried out before this. */
    @Serializable
    @SerialName("hello")
    public class Hello(
        public val deviceId: String,
        public val token: String,
        public val version: Int,
    ) : Request
}

/**
 * What the backend says back.
 *
 * A snapshot is the normal traffic; a `Refused` is the answer to a request the backend would not
 * carry out, and it exists because a client that is told nothing draws a button that did nothing.
 */
@Serializable
public sealed interface Reply {
    @Serializable
    @SerialName("snapshot")
    public class State(
        public val snapshot: Snapshot,
    ) : Reply

    /**
     * A `.torrent` is in the list, or a magnet is being fetched: to the client that asked, and to no other
     * ([B-216](../../../../../../../../docs/backlog/B-216-the-backend-fetches-a-magnet.md)). The magnet's
     * own end is in [Snapshot.fetching], since whoever asked may be gone by then.
     */
    @Serializable
    @SerialName("added")
    public class Added(
        public val infoHash: String,
    ) : Reply

    @Serializable
    @SerialName("refused")
    public class Refused(
        public val request: String,
        /** The sentence for the person, and the only part of this that is ever shown. */
        public val why: String,
        /** What a program does about it. A backend older than this field sends none. */
        public val reason: Refusal = Refusal.OTHER,
    ) : Reply

    /** The answer to [Request.Pair]. The token is said once: the backend keeps only its hash. */
    @Serializable
    @SerialName("paired")
    public class Paired(
        public val deviceId: String,
        public val token: String,
        /** What to call this backend on the remote's screen. */
        public val name: String,
        /** The same for as long as this backend's configuration lives, whatever its address does. */
        public val instanceId: String,
    ) : Reply

    /** The answer to [Request.Hello]; snapshots follow. */
    @Serializable
    @SerialName("welcome")
    public class Welcome(
        public val name: String,
        public val version: Int,
    ) : Reply
}
