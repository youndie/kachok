package io.github.youndie.kachok.engine.picker

import io.github.youndie.kachok.engine.PieceIndex
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.peer.PeerAddress
import io.github.youndie.kachok.engine.wire.PeerWire
import kotlin.random.Random

/** A request that was never answered, freed for somebody else. */
public class ExpiredRequest(
    public val peer: PeerAddress,
    public val piece: PieceIndex,
    public val block: Int,
)

/** One block to ask a peer for. */
public class BlockRequest(
    public val piece: PieceIndex,
    public val begin: Int,
    public val length: Int,
) {
    override fun toString(): String = "Request(${piece.value}, $begin, $length)"
}

/**
 * Which block to ask which peer for.
 *
 * Three rules, in this order, and each of them is doing a different job:
 *
 * 1. **Strict priority for started pieces.** A piece in flight holds `pieceLength / 16 KiB` pooled
 *    buffers, so finishing one frees memory as much as it makes progress. BEP 3 asks for this and
 *    the buffer pool insists on it.
 * 2. **Rarest first, and ties are drawn rather than resolved.** A piece only one peer has is the
 *    piece the swarm is about to lose. Among pieces of equal rarity the choice is random — and so
 *    is the very first piece of a torrent, for the reason that turned out to be the same one: every
 *    client that resolves a tie the same way asks for the same piece as every other.
 * 3. **Endgame.** When every block is either had or already asked for, ask several peers for the
 *    stragglers and cancel the losers. Without it a download ends at the speed of its slowest peer.
 *    A peer with nothing else to do may also take a block of a started piece that another peer has
 *    sat on for [STRAGGLER_MILLIS] (B-175): the client's budget keeps the pieces open few, and a
 *    few pieces each waiting on one slow peer are the whole download waiting on it. A peer that is
 *    known to be faster does not wait that long: it steals the block at once (B-268).
 *
 * The number of pieces started at once is bounded ([maxStartedPieces]) because that bound *is* the
 * memory the download uses.
 *
 * This class is pure: it decides, it does not send. The session sends, and tells it what happened.
 */
public class PiecePicker(
    private val metainfo: Metainfo,
    private val maxStartedPieces: Int = DEFAULT_MAX_STARTED,
    private val random: Random = Random.Default,
    /**
     * Ask for the lowest missing piece rather than the rarest one.
     *
     * **Strict order, bounded by [maxStartedPieces] and nothing else — except for the two ends of
     * every file, which come first.** An MP4's `moov` atom, an AVI's `idx1` and an MKV's `Cues`
     * live at the *end* of the file, and a player that cannot read the index will not start: strict
     * lowest-first reaches it last, so the tick that exists for watching delivered a file that
     * played only once it was whole ([B-118](../../../../../../../../docs/backlog/B-121-sequential-does-not-serve-a-player.md)).
     * The first and last piece of each wanted file are therefore offered before anything else, in
     * ascending order, and lowest-first decides the rest.
     *
     * It is still not a window: the usual compromise is rarest-first with a sequential window of N
     * pieces ahead of what has been played, and choosing an N with no player to measure it against
     * would be inventing a number. [boundaries] invents nothing — it is the file layout the torrent
     * already declares.
     *
     * Off by default: the picker's cost was measured rarest-first, and every number in the research
     * assumes it.
     *
     * **A `var`, because the moment somebody wants this is after the download has started.** They
     * turn it on because they have begun watching, and they begin watching once there is something
     * to watch — so a value fixed when the session was built is one that can only be set before the
     * only event that makes anybody want it
     * ([B-89](../../../../../../../../docs/backlog/B-89-sequential-on-a-running-torrent.md)).
     */
    public var sequential: Boolean = false,
    /**
     * The client's memory for started pieces, or null for none but [maxStartedPieces] (B-174).
     *
     * [maxStartedPieces] is this torrent's window, derived from its peers; it says nothing about
     * how many other torrents are holding pieces open in the same process. Every piece is asked of
     * this budget before it begins, so the pieces open across the client fit the direct memory
     * they live in.
     */
    private val budget: PieceBudget? = null,
) {
    private val have = Bitfield(metainfo.pieceCount)
    private val availability = IntArray(metainfo.pieceCount)
    private val peers = HashMap<PeerAddress, Bitfield>()
    private val started = LinkedHashMap<Int, PieceProgress>()

    /**
     * The same information as `started.keys`, as bits.
     *
     * Because `index in started` on a `Map<Int, _>` boxes the index, and the scan below asks it
     * once per piece per request. Boxing is what the profile of the Debian download found at the
     * top of the allocation samples (research §1.2c) — `java.lang.Integer`, from here and from the
     * candidate list this scan used to build.
     */
    private val isStarted = BooleanArray(metainfo.pieceCount)

    /**
     * The pieces holding a piece-length of bytes at each end of every non-empty file, ascending,
     * deduplicated.
     *
     * Computed once because the file layout cannot change, and held as an `IntArray` because it is
     * scanned before the main loop on every [sequential] decision. In a torrent of many small files
     * the ends of a file are the same pieces as its neighbour's, so this is far shorter than four
     * times the file count; in one of a few large files it is two to four pieces each, which is the
     * price of being able to play them.
     */
    private val boundaries: IntArray = boundaryPieces(metainfo)

    /** When the caller says it is. The picker has no clock of its own and wants none. */
    private var now: Long = 0L

    /** Pieces this client has verified. */
    public val completed: Bitfield get() = have

    /**
     * Every piece this client *wants* is verified.
     *
     * Counted rather than derived from [have]: after a restore, `have` can hold pieces belonging to
     * files nobody wants — they were already on the disk — and `cardinality + skipped >= size` then
     * says complete while wanted pieces are still missing.
     */
    public val isComplete: Boolean get() = wantedHave >= wantedPieces

    /**
     * Pieces this client will not ask for, or null while it wants all of them.
     *
     * A piece is skipped only when *every* byte of it belongs to an unwanted file. One that
     * straddles a wanted and an unwanted file is fetched: the swarm serves pieces, not files, and
     * there is no way to have the first half without the second.
     */
    private var unwanted: Bitfield? = null

    /**
     * Pieces to offer before every other, or null while no file is raised.
     *
     * **A pool and not an order.** Inside it the same rule decides — rarest first, or lowest first
     * under [sequential] — and only when it is exhausted for a peer does the picker look at the
     * rest. A piece here that is also in [unwanted] is unwanted; skip wins, because a file cannot
     * be both not fetched and fetched first ([B-106](../../../../../../../../docs/backlog/B-106-per-file-priority.md)).
     */
    private var high: Bitfield? = null

    private var wantedPieces: Int = metainfo.pieceCount

    private var wantedHave: Int = 0

    private var wantedMissing: Long = metainfo.totalLength

    /**
     * Bytes of the wanted pieces not yet verified: BEP 3's `left`.
     *
     * **Counted in pieces, because everything subtracted from it is a piece.** The first version
     * was the wanted *files'* length minus the verified *pieces'* length, and those are different
     * units: a piece on a file boundary also holds bytes of the neighbouring file, a skipped one
     * included, so each boundary piece took more off than the wanted file owed, and a torrent with
     * skipped files finished at a negative `left` ([B-132](../../../../../../../../docs/backlog/B-132-left-goes-negative-when-files-are-skipped.md)).
     * Here it is 0 exactly when [isComplete] is true and never below.
     */
    public val left: Long get() = wantedMissing

    /**
     * Ask for none of these.
     *
     * Only before anything has been asked for, like [restore]: a picker that has handed out blocks
     * of a piece it is now told to skip has requests outstanding for bytes nobody wants.
     */
    public fun skip(pieces: Bitfield) {
        require(pieces.size == metainfo.pieceCount) {
            "a bitfield for ${pieces.size} pieces cannot skip in a torrent of ${metainfo.pieceCount}"
        }
        check(started.isEmpty()) { "the picker is already in use" }
        unwanted = pieces
        wantedPieces = metainfo.pieceCount - pieces.cardinality
        wantedHave = (0 until metainfo.pieceCount).count { have[it] && !pieces[it] }
        wantedMissing = countWantedMissing()
    }

    /**
     * The whole priority picture at once — what to skip and what to take first — on a picker in any
     * state, including one with pieces in flight.
     *
     * The difference from [skip] is the missing `check`, and it is deliberate: this is the call a
     * running torrent gets when somebody changes their mind in the Files tab. **What is started is
     * left alone** — [fillFromStarted] does not consult either set, so a piece begun before it was
     * skipped still finishes, which is the only honest thing to do with blocks already on their way
     * — and the two sets decide only what begins *next*. The counts that say when the torrent is
     * complete are recomputed against the new skip set, so a file raised from skip makes a finished
     * torrent unfinished again, as it should.
     */
    public fun prioritise(
        skipped: Bitfield,
        raised: Bitfield,
    ) {
        require(skipped.size == metainfo.pieceCount && raised.size == metainfo.pieceCount) {
            "bitfields for ${skipped.size} and ${raised.size} pieces cannot prioritise a torrent of ${metainfo.pieceCount}"
        }
        unwanted = skipped.takeIf { it.cardinality > 0 }
        high = raised.takeIf { it.cardinality > 0 }
        wantedPieces = metainfo.pieceCount - skipped.cardinality
        wantedHave = (0 until metainfo.pieceCount).count { have[it] && !skipped[it] }
        wantedMissing = countWantedMissing()
    }

    /**
     * True when there is work outstanding and nothing left to ask for a first time; the picker
     * then allows the same block to be asked of several peers.
     *
     * **Availability is part of the condition**, and leaving it out was the first version's bug: a
     * piece no connected peer has can never be requested, so a swarm that holds two pieces out of
     * ten would never have reached endgame at all. What endgame waits for is the last *reachable*
     * blocks, not the last blocks.
     */
    public val isEndgame: Boolean
        get() =
            started.values.any { it.hasMissing() } &&
                (0 until metainfo.pieceCount).none { index ->
                    !have[index] && availability[index] > 0 && (started[index]?.hasUnrequested() ?: true)
                }

    public fun addPeer(peer: PeerAddress) {
        if (peer !in peers) peers[peer] = Bitfield(metainfo.pieceCount)
    }

    public fun removePeer(peer: PeerAddress) {
        val bitfield = peers.remove(peer) ?: return
        (0 until metainfo.pieceCount).forEach { if (bitfield[it]) availability[it]-- }
        started.values.forEach { it.forget(peer) }
        queues.remove(peer)
    }

    /** A `bitfield` message: the peer's whole set, replacing whatever was assumed before. */
    public fun setBitfield(
        peer: PeerAddress,
        bits: ByteArray,
    ) {
        val bitfield = Bitfield.fromBytes(bits, metainfo.pieceCount)
        removePeer(peer)
        peers[peer] = bitfield
        (0 until metainfo.pieceCount).forEach { if (bitfield[it]) availability[it]++ }
    }

    /** A `have` message. */
    public fun addHave(
        peer: PeerAddress,
        piece: PieceIndex,
    ) {
        val bitfield = peers.getOrPut(peer) { Bitfield(metainfo.pieceCount) }
        if (bitfield[piece.value]) return
        bitfield.set(piece.value)
        availability[piece.value]++
    }

    /** How many peers have this piece. Zero means nobody connected can serve it. */
    public fun availabilityOf(piece: PieceIndex): Int = availability[piece.value]

    /** Whether this peer claims the whole torrent — BEP 11's `added.f` seed flag. */
    public fun isSeed(peer: PeerAddress): Boolean = peers[peer]?.isComplete == true

    /** Would rotating this peer leave any missing piece without a source? */
    internal fun isSoleSource(peer: PeerAddress): Boolean {
        val bits = peers[peer] ?: return false
        return (0 until metainfo.pieceCount).any { availability[it] == 1 && bits[it] && !have[it] }
    }

    /** True if there is anything this peer could give us. Drives `interested`/`not interested`. */
    public fun isInteresting(peer: PeerAddress): Boolean {
        val bitfield = peers[peer] ?: return false
        return (0 until metainfo.pieceCount).any { bitfield[it] && !have[it] }
    }

    /**
     * Up to [count] blocks to ask [peer] for right now, marked as asked.
     *
     * Returns fewer — or none — when the peer has nothing wanted, when the started-piece bound is
     * reached and this peer can contribute to none of them, or when everything is already asked
     * for and the download is not yet in endgame.
     *
     * [bytesPerSecond] is what this peer has been giving lately. With the blocks it owes it says
     * when one asked of it now would arrive, which is what [stealFromSlower] compares. Zero is a
     * peer nobody has measured: it steals nothing.
     */
    public fun next(
        peer: PeerAddress,
        count: Int,
        nowMillis: Long = 0L,
        bytesPerSecond: Long = 0L,
    ): List<BlockRequest> {
        if (count <= 0) return emptyList()
        this.now = nowMillis
        val bitfield = peers[peer] ?: return emptyList()
        queueOf(peer).pace = bytesPerSecond
        val requests = ArrayList<BlockRequest>(count)

        fillFromStarted(peer, bitfield, requests, count)
        while (requests.size < count && started.size < maxStartedPieces) {
            val index = rarestUnstarted(bitfield) ?: break
            if (!reserve(index)) break
            begin(index)
            fillFrom(peer, index, requests, count)
        }
        if (requests.size < count) {
            if (isEndgame) {
                fillFromEndgame(peer, bitfield, requests, count)
            } else {
                stealFromSlower(peer, bitfield, requests, count)
                fillFromStragglers(peer, bitfield, requests, count)
            }
        }
        if (requests.size < count && started.isNotEmpty()) shortOfWork = true
        return requests
    }

    /**
     * Blocks of one named piece, whatever the ordering rules would have chosen.
     *
     * For BEP 6's `allowed fast`, which is the one case where *which* piece is not this class's
     * decision: the peer named it, and the alternative to asking for it is asking for nothing at
     * all, because the peer is choking us. Everything else — rarest first, strict priority,
     * endgame — is untouched and stays [next]'s business.
     */
    public fun nextFrom(
        peer: PeerAddress,
        piece: PieceIndex,
        count: Int,
        nowMillis: Long = 0L,
    ): List<BlockRequest> {
        if (count <= 0 || have[piece.value]) return emptyList()
        // A peer offering a fast piece of a file nobody wants is offering nothing.
        if (unwanted?.get(piece.value) == true) return emptyList()
        val bitfield = peers[peer] ?: return emptyList()
        if (!bitfield[piece.value]) return emptyList()
        this.now = nowMillis
        val requests = ArrayList<BlockRequest>(count)
        // A piece begun this way counts against the same bound as any other: the blocks it holds
        // are the same pooled buffers.
        if (piece.value !in started) {
            if (started.size >= maxStartedPieces) return emptyList()
            if (!reserve(piece.value)) return emptyList()
            begin(piece.value)
        }
        fillFrom(peer, piece.value, requests, count)
        return requests
    }

    /**
     * A block arrived. Returns the **other** peers it was asked of, so the session can cancel it
     * with them — the endgame's other half.
     */
    public fun blockReceived(
        from: PeerAddress,
        piece: PieceIndex,
        begin: Int,
    ): List<PeerAddress> {
        val progress = started[piece.value] ?: return emptyList()
        return progress.received(begin / PeerWire.BLOCK_SIZE, from)
    }

    /**
     * Whether this block has already come for a piece still open — a second copy, which endgame
     * asks for on purpose.
     *
     * Asked before [blockReceived], because the answer is what tells the session not to hand the
     * copy to the writer. [completed] cannot: it is set when the writer's verdict is read, and both
     * copies can be in hand before then (B-148).
     */
    public fun alreadyReceived(
        piece: PieceIndex,
        begin: Int,
    ): Boolean = started[piece.value]?.has(begin / PeerWire.BLOCK_SIZE) == true

    /**
     * Frees every block asked before [beforeMillis] and says whom it was asked of.
     *
     * **Without this a real download stops.** A peer that takes a request and answers nothing —
     * because it went away without closing, or is snubbing us — holds that block for ever, and
     * once every block of every started piece is held that way the picker has nothing to give
     * anyone and no new piece may begin. Measured against the Debian swarm in B-19: the download
     * stalled at 960 pieces of 3020 with twenty-five connections all waiting on requests nobody
     * was going to answer.
     */
    public fun expireRequests(beforeMillis: Long): List<ExpiredRequest> {
        val expired = mutableListOf<ExpiredRequest>()
        started.forEach { (index, progress) -> progress.expire(beforeMillis, index, expired) }
        return expired
    }

    /**
     * BEP 6: this peer said it will not answer one particular request, so the block is free now.
     *
     * The difference from [expireRequests] is thirty seconds. Without the fast extension the only
     * way to learn that a request died is to wait out the timeout, and a choke kills every
     * outstanding request at once; with it the picker is told, one block at a time, and can give
     * that block to somebody else on the next pass.
     */
    public fun requestRejected(
        peer: PeerAddress,
        piece: PieceIndex,
        begin: Int,
    ) {
        started[piece.value]?.forgetBlock(peer, begin / PeerWire.BLOCK_SIZE)
    }

    /** A peer choked us or went away: its outstanding requests are gone and may be asked again. */
    public fun requestsDropped(peer: PeerAddress) {
        started.values.forEach { it.forget(peer) }
    }

    /** How many pieces a peer has said it holds. Zero for one that has said nothing yet. */
    public fun piecesHeldBy(peer: PeerAddress): Int = peers[peer]?.cardinality ?: 0

    /**
     * Throw away every piece this picker thinks it has, and every piece it has begun.
     *
     * For a re-check, which then [restore]s the answer the disk gave. The peer table and the
     * availability counts are deliberately kept: which peers hold what has not changed because this
     * client checked its own files, and the caller is responsible for having closed the connections
     * first — a `forget` with requests still in flight would hand out blocks somebody is already
     * sending.
     */

    public fun forget() {
        started.keys.forEach { budget?.release(blockCount(it)) }
        started.clear()
        isStarted.fill(false)
        have.clear()
        wantedHave = 0
        wantedMissing = countWantedMissing()
    }

    /**
     * Seeds the picker with what a start-up check found on the disk.
     *
     * Only before anything else happens, or straight after a [forget]: a picker that has already
     * handed out requests would be told it has pieces those requests are for.
     */
    public fun restore(verified: Bitfield) {
        require(verified.size == metainfo.pieceCount) {
            "a bitfield for ${verified.size} pieces cannot restore a torrent of ${metainfo.pieceCount}"
        }
        check(started.isEmpty() && have.cardinality == 0) { "the picker is already in use" }
        (0 until metainfo.pieceCount).forEach { if (verified[it]) have.set(it) }
        wantedHave = (0 until metainfo.pieceCount).count { have[it] && unwanted?.get(it) != true }
        wantedMissing = countWantedMissing()
    }

    /** The writer verified a piece. */
    public fun pieceVerified(piece: PieceIndex) {
        finish(piece.value)
        if (!have[piece.value] && unwanted?.get(piece.value) != true) {
            wantedHave++
            wantedMissing -= metainfo.pieceLengthAt(piece)
        }
        have.set(piece.value)
    }

    private fun countWantedMissing(): Long {
        var missing = 0L
        for (index in 0 until metainfo.pieceCount) {
            if (!have[index] && unwanted?.get(index) != true) missing += metainfo.pieceLengthAt(PieceIndex(index))
        }
        return missing
    }

    /** The writer found a bad hash: every block of the piece has to come again. */
    public fun pieceFailed(piece: PieceIndex) {
        finish(piece.value)
    }

    /**
     * Pieces open right now, and how long the ones that closed stayed open.
     *
     * **The session's download window is these two multiplied together**, and until B-105 nothing
     * reported either. A piece holds its slot from its first requested block until the writer has
     * hashed it, so the whole client can have no more than `maxStartedPieces` pieces in flight
     * however many peers it is talking to — and when a piece's blocks are spread over more peers it
     * waits for the slowest of more, which makes the slot dearer exactly as the peer count grows.
     * A number nobody can see is a number nobody notices going wrong.
     */
    public val startedPieces: Int get() = started.size

    /** Pieces closed since the last read, and the milliseconds they spent open, summed. */
    public var finishedPieces: Int = 0
        private set

    public var finishedPieceMillis: Long = 0
        private set

    private val startedAt = HashMap<Int, Long>()

    /**
     * The two places a piece enters or leaves [started], and the only two.
     *
     * `isStarted` is a second copy of the map's key set and would be worth nothing if it could
     * drift from it; keeping both mutations behind one pair of calls is what stops that.
     */
    private fun begin(index: Int) {
        started[index] = PieceProgress(blockCount(index), ::queueOf)
        isStarted[index] = true
        startedAt[index] = now
    }

    private fun reserve(index: Int): Boolean {
        val granted = budget?.tryReserve(blockCount(index)) ?: true
        if (!granted) refusedByBudget = true
        return granted
    }

    private var refusedByBudget = false

    /**
     * Whether a piece was refused by the client's budget since the last call (B-174), and forgets
     * it. The session asks again on its clock when it was: the room comes from other torrents.
     */
    public fun takeRefusedByBudget(): Boolean = refusedByBudget.also { refusedByBudget = false }

    private var shortOfWork = false

    /**
     * Whether a peer was given less than it asked for while pieces were open, since the last call
     * (B-175), and forgets it. Their blocks become stragglers with time and nothing else, which is
     * no event either, so the session asks again on its clock.
     */
    public fun takeShortOfWork(): Boolean = shortOfWork.also { shortOfWork = false }

    private fun finish(index: Int) {
        // Only a piece that was begun holds blocks: a piece verified straight off the disk, or by a
        // second copy after it closed, gives back nothing it never took.
        started.remove(index)?.let { progress ->
            progress.abandon()
            budget?.release(blockCount(index))
        }
        isStarted[index] = false
        startedAt.remove(index)?.let { at ->
            // `now` is set by `next` and by `expire`, so it can lag a little behind the clock; the
            // guard is for the piece that closes before either has run since it opened.
            if (now >= at) {
                finishedPieces++
                finishedPieceMillis += now - at
            }
        }
    }

    private fun fillFromStarted(
        peer: PeerAddress,
        bitfield: Bitfield,
        into: MutableList<BlockRequest>,
        count: Int,
    ) {
        started.forEach { (index, progress) ->
            if (into.size >= count) return
            if (!bitfield[index] || have[index]) return@forEach
            fillFrom(peer, index, into, count)
            // Finishing an almost complete piece releases all its buffers. A fast peer can
            // help before it opens another piece, even if the whole window is not yet full.
            if (progress.nearlyDone && now > TAIL_MILLIS) {
                while (into.size < count) {
                    val block = progress.takeStraggler(peer, now - TAIL_MILLIS, now, oneBackup = true) ?: break
                    into += request(index, block)
                }
            }
        }
    }

    private fun fillFrom(
        peer: PeerAddress,
        index: Int,
        into: MutableList<BlockRequest>,
        count: Int,
    ) {
        val progress = started[index] ?: return
        while (into.size < count) {
            val block = progress.takeUnrequested(peer, now) ?: return
            into += request(index, block)
        }
    }

    private fun fillFromEndgame(
        peer: PeerAddress,
        bitfield: Bitfield,
        into: MutableList<BlockRequest>,
        count: Int,
    ) {
        started.forEach { (index, progress) ->
            if (into.size >= count) return
            if (!bitfield[index] || have[index]) return@forEach
            while (into.size < count) {
                val block = progress.takeForEndgame(peer, now) ?: break
                into += request(index, block)
            }
        }
    }

    /**
     * Blocks of started pieces that this peer would deliver well before the one that owes them:
     * work stealing, with the peers as the workers (B-268).
     *
     * **Why the straggler rule is not enough.** The pieces open at once are bounded by memory, so
     * enough slow peers between them hold every block of every open piece. A fast peer then drains
     * what is left in a moment and waits [STRAGGLER_MILLIS] for more: beside 180
     * simulated peers of 16 to 530 KiB/s, one good for 15.6 MiB/s gave 1.7.
     *
     * **Stolen by expected arrival, not by age.** How far off a block is comes from the queue it
     * stands in: the blocks ahead of it, at the rate their peer gives now. It is taken when that is
     * more than [STEAL_MARGIN_MILLIS] plus twice the wait here, so what is about to arrive is left
     * alone and two peers of one speed do not trade blocks back and forth. The queue is read live
     * because a date set when the block was asked for goes wrong with the first theft: whatever
     * stood behind the stolen block comes sooner, and was stolen while already on the wire.
     *
     * The oldest pieces go first, because closing one is what frees the room, and each is searched
     * from its end: blocks are asked for in order, so the end is the tail of somebody's queue.
     *
     * **At most one thief per block**, and the owner keeps its request until the first copy
     * arrives and is cancelled then, as in the endgame. A thief that leaves costs nothing.
     */
    private fun stealFromSlower(
        peer: PeerAddress,
        bitfield: Bitfield,
        into: MutableList<BlockRequest>,
        count: Int,
    ) {
        if (queueOf(peer).pace <= 0) return
        started.forEach { (index, progress) ->
            if (into.size >= count) return
            if (!bitfield[index] || have[index]) return@forEach
            var from = progress.blocks - 1
            while (into.size < count) {
                val block = progress.steal(peer, from, now) ?: break
                into += request(index, block)
                from = block - 1
            }
        }
    }

    /** What each peer owes, in the order it was asked. */
    private val queues = HashMap<PeerAddress, PeerQueue>()

    private fun queueOf(peer: PeerAddress): PeerQueue = queues.getOrPut(peer) { PeerQueue() }

    /**
     * One peer's queue as two counters: every block asked of it takes a number, and every block it
     * no longer owes moves the queue up by one.
     *
     * A block stolen from the end moves up the ones ahead of it as well, which did not move. They
     * then look nearer than they are and are left alone, which is the harmless way to be wrong.
     */
    private class PeerQueue {
        /** Bytes a second, or zero while nobody has measured it. */
        var pace = 0L
        private var asked = 0L
        private var gone = 0L

        fun ask(): Long = ++asked

        fun moveUp() {
            gone++
        }

        /** Milliseconds until the block numbered [number] should arrive. */
        fun waitFor(number: Long): Long = (number - gone).coerceAtLeast(1) * PeerWire.BLOCK_SIZE * 1_000L / pace

        /** The same for a block not asked for yet. */
        fun waitForNext(): Long = waitFor(asked + 1)
    }

    /**
     * Blocks of started pieces that somebody else was asked for [STRAGGLER_MILLIS] ago and has not
     * delivered, asked of this peer as well (B-175).
     *
     * **Why outside the endgame.** The endgame waits for the last *reachable* block of the whole
     * torrent, and under the client's budget (B-174) that is far away: a torrent at its share may
     * begin nothing, so its peers ask for nothing new, while every block of the pieces it holds is
     * already on one peer's queue — and a piece closes at the speed of the slowest peer holding any
     * of its blocks. Seen in the window on 2026-10-31 with the limits off: 120 MiB reserved for all
     * of eight minutes, 1.3 MiB/s, peers connected with nothing asked of them.
     *
     * **Bounded by age, not by a count.** Only a block whose every request is older than the
     * threshold is taken, and taking it makes it young again, so one block gains one more peer per
     * threshold at most; the oldest pieces go first, because closing one is what frees the room. The
     * loser is cancelled when the first copy arrives, as in the endgame.
     */
    private fun fillFromStragglers(
        peer: PeerAddress,
        bitfield: Bitfield,
        into: MutableList<BlockRequest>,
        count: Int,
    ) {
        val before = now - STRAGGLER_MILLIS
        if (before < 0) return
        started.forEach { (index, progress) ->
            if (into.size >= count) return
            if (!bitfield[index] || have[index]) return@forEach
            while (into.size < count) {
                val block = progress.takeStraggler(peer, before, now) ?: break
                into += request(index, block)
            }
        }
    }

    private fun request(
        index: Int,
        block: Int,
    ): BlockRequest {
        val begin = block * PeerWire.BLOCK_SIZE
        val pieceLength = metainfo.pieceLengthAt(PieceIndex(index))
        return BlockRequest(PieceIndex(index), begin, minOf(PeerWire.BLOCK_SIZE, pieceLength - begin))
    }

    private fun blockCount(index: Int): Int {
        val pieceLength = metainfo.pieceLengthAt(PieceIndex(index))
        return (pieceLength + PeerWire.BLOCK_SIZE - 1) / PeerWire.BLOCK_SIZE
    }

    /**
     * The rarest piece this peer has that is neither had nor started, or — for the first piece of
     * the torrent — one of its pieces at random. In one pass, and without allocating.
     *
     * It used to build a `List<Int>` of every candidate and take the minimum of it, which is a
     * boxed integer per piece per request — nothing measurable on the 3 020-piece torrent the
     * profile ran on, and a hundred thousand of them per decision on a large one (B-43). The rules
     * are unchanged: rarest first, ties to the lowest index, and the very first piece of a torrent
     * chosen at random.
     *
     * The random cases are reservoir samples rather than second passes: keeping the *n*-th
     * candidate with probability 1/n leaves every candidate equally likely, which is what the
     * list-and-index version did with a list.
     *
     * **Ties are drawn, and that is not a detail.** They used to go to the lowest index, which on a
     * fresh swarm is every tie there is: a piece nobody has yet has availability 1, so *all* of them
     * are equally rare and every client resolved the tie identically and asked for the same piece.
     * Four clients that always want the same piece next stay in lock step, and a swarm in lock step
     * has nothing to trade — measured, on four clients and one seed, as **1.9 %** of the data moving
     * between them against **69 %** with the tie drawn, and a swarm that finished three times slower
     * for it ([B-128](../../../../../../../../docs/backlog/B-128-ties-among-equally-rare-pieces.md),
     * research §1.2c6). The first-piece rule was this same argument, applied to one tie out of many.
     */
    private fun rarestUnstarted(bitfield: Bitfield): Int? {
        // Two passes and not one scoring: the raised pool first, and the rest only when it has
        // nothing this peer can give. A single pass with a "priority" term in the comparison would
        // be a fourth rule in a function whose three are already each doing a different job.
        high?.let { pool -> pick(bitfield, within = pool)?.let { return it } }
        return pick(bitfield, within = null)
    }

    /**
     * The rarest (or, in order, the lowest) piece this peer has that is neither had nor started —
     * restricted to [within] when a pool is given.
     */
    private fun pick(
        bitfield: Bitfield,
        within: Bitfield?,
    ): Int? {
        // In order, and the first candidate wins — there is nothing to compare and no first-piece
        // randomisation to get past, because "the lowest one" is the whole rule. The two ends of
        // each file go before the order rather than inside it: a player reads the header and the
        // index before it can show a frame, and both of them sit at a file boundary (B-121).
        if (sequential) {
            for (index in boundaries) {
                if (wanted(index, bitfield, within)) return index
            }
            for (index in 0 until metainfo.pieceCount) {
                if (wanted(index, bitfield, within)) return index
            }
            return null
        }
        val chooseAtRandom = have.cardinality == 0 && started.isEmpty()
        var best = -1
        var rarest = Int.MAX_VALUE
        var seen = 0
        var tied = 0
        for (index in 0 until metainfo.pieceCount) {
            if (!wanted(index, bitfield, within)) continue
            seen++
            if (chooseAtRandom) {
                if (random.nextInt(seen) == 0) best = index
                continue
            }
            val availableFrom = availability[index]
            if (availableFrom < rarest) {
                rarest = availableFrom
                best = index
                tied = 1
            } else if (availableFrom == rarest) {
                // The tie is drawn, not resolved by position: the same reservoir sample as the
                // first-piece rule above, keeping the n-th candidate with probability 1/n.
                tied++
                if (random.nextInt(tied) == 0) best = index
            }
        }
        return if (best < 0) null else best
    }

    /**
     * Whether this peer could be asked for this piece right now: it has it, this client has not,
     * nothing has begun it, nobody has skipped it, and it is inside the pool being drawn from.
     */
    private fun wanted(
        index: Int,
        bitfield: Bitfield,
        within: Bitfield?,
    ): Boolean {
        if (!bitfield[index] || have[index] || isStarted[index]) return false
        if (unwanted?.get(index) == true) return false
        return within == null || within[index]
    }

    /** Which blocks of one started piece have been asked of whom. */
    private class PieceProgress(
        val blocks: Int,
        private val queueOf: (PeerAddress) -> PeerQueue,
    ) {
        /** Per block: which peers were asked, and when. The time is what makes expiry possible. */
        private val askedOf = arrayOfNulls<MutableMap<PeerAddress, Long>>(blocks)
        private val received = BooleanArray(blocks)
        private var remaining = blocks

        /** Per block: the queue of the peer asked last, the number there, and when it was due. */
        private val queue = arrayOfNulls<PeerQueue>(blocks)
        private val number = LongArray(blocks)
        private val dueAt = LongArray(blocks)

        private fun ask(
            block: Int,
            peer: PeerAddress,
            at: Long,
        ) {
            val asked = askedOf[block] ?: mutableMapOf<PeerAddress, Long>().also { askedOf[block] = it }
            asked[peer] = at
            val of = queueOf(peer)
            queue[block] = of
            number[block] = of.ask()
            dueAt[block] = if (of.pace > 0) at + of.waitFor(number[block]) else at + UNMEASURED_MILLIS
        }

        // Cap speculative traffic both as a fraction of a piece and in absolute blocks.
        val nearlyDone: Boolean get() = remaining in 1..minOf(blocks / 16, 8)

        fun hasUnrequested(): Boolean = (0 until blocks).any { !received[it] && askedOf[it].isNullOrEmpty() }

        fun hasMissing(): Boolean = (0 until blocks).any { !received[it] }

        fun has(block: Int): Boolean = block in 0 until blocks && received[block]

        /** The first block nobody has been asked for, now asked of [peer]. */
        fun takeUnrequested(
            peer: PeerAddress,
            at: Long,
        ): Int? {
            val block =
                (0 until blocks).firstOrNull { !received[it] && askedOf[it].isNullOrEmpty() }
                    ?: return null
            ask(block, peer, at)
            return block
        }

        /** A block still missing that this peer has not already been asked for. */
        fun takeForEndgame(
            peer: PeerAddress,
            at: Long,
        ): Int? {
            val block =
                (0 until blocks).firstOrNull { !received[it] && peer !in (askedOf[it] ?: emptyMap()) }
                    ?: return null
            ask(block, peer, at)
            return block
        }

        /**
         * A block still missing, asked of somebody, whose every request is older than [before] and
         * none of them of [peer] — now asked of [peer] as well.
         */
        fun takeStraggler(
            peer: PeerAddress,
            before: Long,
            at: Long,
            oneBackup: Boolean = false,
        ): Int? {
            for (block in 0 until blocks) {
                if (received[block]) continue
                val asked = askedOf[block] ?: continue
                if (oneBackup && asked.size > 1) continue
                if (peer in asked || asked.values.any { it >= before }) continue
                ask(block, peer, at)
                return block
            }
            return null
        }

        /**
         * The last block at or before [from] that one other peer owes and [peer] would deliver much
         * sooner — now asked of [peer] as well.
         */
        fun steal(
            peer: PeerAddress,
            from: Int,
            at: Long,
        ): Int? {
            val mine = queueOf(peer)
            val wait = STEAL_MARGIN_MILLIS + 2 * mine.waitForNext()
            for (block in from downTo 0) {
                if (received[block]) continue
                val asked = askedOf[block] ?: continue
                if (asked.size != 1) continue
                val owner = queue[block] ?: continue
                if (owner === mine) continue
                // Overdue is as bad as far off. For a peer nobody has measured it is the only test:
                // it is still earning its first sample (B-263), and taking its first blocks at once
                // would leave it unmeasured for good.
                val far = owner.pace > 0 && owner.waitFor(number[block]) > wait
                if (!far && at - dueAt[block] <= wait) continue
                // Last, because it compares addresses, and this loop runs over every open block.
                if (peer in asked) continue
                ask(block, peer, at)
                return block
            }
            return null
        }

        /** Marks a block arrived and reports the other peers it was asked of. */
        fun received(
            block: Int,
            from: PeerAddress,
        ): List<PeerAddress> {
            if (block !in 0 until blocks || received[block]) return emptyList()
            received[block] = true
            remaining--
            val asked = askedOf[block].orEmpty().keys
            asked.forEach { queueOf(it).moveUp() }
            val others = asked.filter { it != from }
            askedOf[block] = null
            return others
        }

        /** The piece is closing: whatever is still asked of somebody is not waited for any more. */
        fun abandon() {
            askedOf.forEach { asked -> asked?.keys?.forEach { queueOf(it).moveUp() } }
        }

        /** One block un-asked, rather than all of this peer's. */
        fun forgetBlock(
            peer: PeerAddress,
            block: Int,
        ) {
            if (block !in 0 until blocks) return
            val asked = askedOf[block] ?: return
            if (asked.remove(peer) != null) queueOf(peer).moveUp()
            if (asked.isEmpty()) askedOf[block] = null
        }

        fun forget(peer: PeerAddress) {
            (0 until blocks).forEach { block ->
                val asked = askedOf[block] ?: return@forEach
                if (asked.remove(peer) != null) queueOf(peer).moveUp()
                if (asked.isEmpty()) askedOf[block] = null
            }
        }

        /** Frees every block asked before [before] and reports who was asked and never delivered. */
        fun expire(
            before: Long,
            index: Int,
            into: MutableList<ExpiredRequest>,
        ) {
            (0 until blocks).forEach { block ->
                val asked = askedOf[block] ?: return@forEach
                asked.entries
                    .filter { it.value < before }
                    .forEach { (peer, _) ->
                        asked.remove(peer)
                        queueOf(peer).moveUp()
                        into += ExpiredRequest(peer, PieceIndex(index), block)
                    }
                if (asked.isEmpty()) askedOf[block] = null
            }
        }
    }

    public companion object {
        /**
         * Started pieces at once. Each one holds its blocks in pooled buffers until it completes,
         * so this number times `pieceLength / 16 KiB` is the pool's working set. The default is a
         * placeholder until [B-26] measures it.
         */
        public const val DEFAULT_MAX_STARTED: Int = 8

        /**
         * How long a block may sit on one peer's queue before an idle peer is asked for it too
         * (B-175). A guess, not a measurement: a pipeline of 64 blocks is a mebibyte, which a peer
         * giving 100 KiB/s works through in ten seconds, so a block older than that is behind a
         * peer slower than that — and a third of the request timeout, so it is taken over well
         * before the timeout would have freed it.
         */
        public const val STRAGGLER_MILLIS: Long = 10_000L
        private const val TAIL_MILLIS = 3_000L

        /**
         * How much sooner than its owner a thief must deliver a block, on top of twice its own wait
         * (B-268). It covers what is already on the wire: a cancel needs half a round trip to reach
         * the owner, and what it sent before that arrives twice.
         */
        internal const val STEAL_MARGIN_MILLIS: Long = 1_000L

        /** How long a peer with no measured rate keeps its blocks to itself. */
        internal const val UNMEASURED_MILLIS: Long = 3_000L

        /**
         * The pieces covering a piece-length of bytes at each end of each file, once, in order.
         *
         * **A piece-length of bytes and not one piece, and the difference was measured.** A file
         * ends wherever it ends inside a piece, so "the piece holding the last byte" delivers
         * between one byte and a whole piece of that file's tail. In the run that found this the
         * file ended 19 KB into its last piece and its `moov` atom was 52 KB, so the atom began in
         * the piece *before* — one tail piece, and `ffprobe` still said `moov atom not found`
         * (B-121). Asking for a piece-length of bytes instead costs one piece where the boundary
         * happens to be aligned and two where it is not, and guarantees a whole piece of contiguous
         * tail whatever the alignment.
         *
         * It does not guarantee an index *larger* than a piece: nothing short of parsing the
         * container can, and a picker that parsed MP4 would be a picker that knows what a file is
         * for. What it buys is the common case, at a bounded cost.
         *
         * A zero-length file holds no byte and has no ends; two files inside one piece give that
         * piece once, which is what the `Bitfield` is for.
         */
        private fun boundaryPieces(metainfo: Metainfo): IntArray {
            val marked = Bitfield(metainfo.pieceCount)
            val reach = metainfo.pieceLength.toLong()
            metainfo.files.forEach { file ->
                if (file.length <= 0) return@forEach
                val last = file.offset + file.length - 1
                marked.mark(file.offset, minOf(file.offset + reach - 1, last), metainfo.pieceLength)
                marked.mark(maxOf(last - reach + 1, file.offset), last, metainfo.pieceLength)
            }
            val pieces = IntArray(marked.cardinality)
            var at = 0
            for (index in 0 until metainfo.pieceCount) {
                if (marked[index]) pieces[at++] = index
            }
            return pieces
        }

        /** Sets every piece the byte range [from]..[to] touches. */
        private fun Bitfield.mark(
            from: Long,
            to: Long,
            pieceLength: Int,
        ) {
            for (piece in (from / pieceLength).toInt()..(to / pieceLength).toInt()) {
                if (piece < size) set(piece)
            }
        }
    }
}
