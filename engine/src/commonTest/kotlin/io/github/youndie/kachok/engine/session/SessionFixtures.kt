package io.github.youndie.kachok.engine.session

import io.github.youndie.kachok.engine.PieceIndex
import io.github.youndie.kachok.engine.bencode.BDictionary
import io.github.youndie.kachok.engine.bencode.BInteger
import io.github.youndie.kachok.engine.bencode.BString
import io.github.youndie.kachok.engine.bencode.Bencode
import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.metainfo.MetainfoParser
import io.github.youndie.kachok.engine.peer.Block
import io.github.youndie.kachok.engine.peer.PeerAddress
import io.github.youndie.kachok.engine.storage.PieceHasher
import io.github.youndie.kachok.engine.storage.Storage
import io.github.youndie.kachok.engine.tracker.AnnounceEvent
import io.github.youndie.kachok.engine.tracker.AnnounceRequest
import io.github.youndie.kachok.engine.tracker.AnnounceResponse
import io.github.youndie.kachok.engine.tracker.TrackerClient
import io.github.youndie.kachok.engine.tracker.TrackerException
import io.github.youndie.kachok.engine.wire.PeerWire

/** A single file of [pieces] equal pieces, one block each by default. */
internal fun torrent(
    pieces: Int,
    private: Boolean = false,
    pieceLength: Int = PeerWire.BLOCK_SIZE,
): Metainfo {
    val fields =
        mutableMapOf<BString, io.github.youndie.kachok.engine.bencode.BValue>(
            BString("length") to BInteger(pieces.toLong() * pieceLength),
            BString("name") to BString("fixture"),
            BString("piece length") to BInteger(pieceLength.toLong()),
            BString("pieces") to BString(ByteArray(pieces * Metainfo.HASH_SIZE) { it.toByte() }),
        )
    if (private) fields[BString("private")] = BInteger(1)
    val info = BDictionary(fields)
    val root =
        BDictionary(
            mapOf(
                BString("announce") to BString("http://tracker.example/annc"),
                BString("info") to info,
            ),
        )
    return MetainfoParser.parse(Bencode.encode(root))
}

internal class FakeTracker(
    private val peers: List<PeerAddress>,
    private val failWith: String? = null,
) : TrackerClient {
    val events = mutableListOf<AnnounceEvent?>()

    override suspend fun announce(
        tracker: String,
        request: AnnounceRequest,
    ): AnnounceResponse {
        events += request.event
        if (failWith != null) throw TrackerException(failWith)
        return AnnounceResponse(interval = 1800, peers = peers)
    }
}

internal class FakeStorage : Storage {
    val written = mutableListOf<PieceIndex>()
    var flushes = 0

    override suspend fun write(
        piece: PieceIndex,
        blocks: List<Block>,
    ) {
        written += piece
    }

    /** Pieces this fake claims to hold, so a restore test can put data on the "disk". */
    val present = mutableSetOf<Int>()

    override suspend fun readPiece(piece: PieceIndex): List<Block>? =
        if (piece.value in present) listOf(FakeBlock(piece, 0, PeerWire.BLOCK_SIZE)) else null

    override suspend fun flush() {
        flushes++
    }
}

/** Returns the torrent's own hash for the piece, so every piece verifies. */
internal class AgreeableHasher(
    private val metainfo: Metainfo,
) : PieceHasher {
    /** Counted, so a test can assert that a resume did *not* re-verify. */
    var hashed: Int = 0
        private set

    override suspend fun hash(blocks: List<Block>): ByteArray {
        hashed++
        return metainfo.pieceHash(blocks.first().piece)
    }
}

internal class FakeBlock(
    override val piece: PieceIndex,
    override val begin: Int,
    override val length: Int,
) : Block {
    var released = false

    override fun release() {
        released = true
    }
}
