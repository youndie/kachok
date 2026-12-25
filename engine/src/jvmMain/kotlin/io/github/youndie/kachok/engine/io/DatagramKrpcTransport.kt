package io.github.youndie.kachok.engine.io

import io.github.youndie.kachok.engine.bencode.BDictionary
import io.github.youndie.kachok.engine.dht.Krpc
import io.github.youndie.kachok.engine.dht.KrpcException
import io.github.youndie.kachok.engine.dht.KrpcMessage
import io.github.youndie.kachok.engine.dht.KrpcTransport
import io.github.youndie.kachok.engine.peer.PeerAddress
import io.github.youndie.kachok.engine.utp.UtpRefuser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * KRPC over one unconnected datagram socket (BEP 5).
 *
 * **One socket for the whole DHT**, unlike the UDP tracker's, which opens one per announce. A
 * lookup has three queries in flight at a time to three different nodes and walks eight rounds
 * deep; a socket per query would be a file descriptor per hop and a source port the network has
 * never seen before on each — and `announce_peer`'s `implied_port` tells nodes to remember the
 * port a query arrived from, so it has to be the same port every time or the announce points at
 * nothing.
 *
 * That makes this a multiplexer, and the transaction id is what multiplexes: one reader coroutine
 * takes every datagram, looks its `t` up, and hands it to whoever asked. A reply nobody is waiting
 * for is dropped — on an open UDP port that is the ordinary case, not an error.
 *
 * **One kind of stranger is answered: a peer dialling µTP** (B-262). In a
 * [io.github.youndie.kachok.engine.runtime.TorrentSet] this is the UDP port of the listener's
 * number, so that is where its SYN arrives, and [UtpRefuser] sends it to TCP.
 */
public class DatagramKrpcTransport(
    private val dispatcher: CoroutineDispatcher,
    public val socket: DatagramSocket = DatagramSocket(),
    private val timeout: Duration = DEFAULT_TIMEOUT,
    private val random: Random = Random.Default,
) : KrpcTransport,
    AutoCloseable {
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<KrpcMessage>>()

    public val port: Int get() = socket.localPort

    /** Queries other nodes sent this one, answered or not. */
    public var queriesSeen: Int = 0
        private set

    /**
     * What answers a query: the [io.github.youndie.kachok.engine.dht.Dht]'s `answer`, set before
     * [start]. Null answers nothing, which is what this transport did for every query until B-142
     * — it counted them.
     */
    @Volatile
    public var onQuery: ((KrpcMessage.Query, PeerAddress) -> KrpcMessage)? = null

    /**
     * Starts the reader.
     *
     * Separate from construction because the loop belongs to the caller's scope: a DHT that
     * outlived the session that made it would keep a socket open and a virtual thread parked on it.
     */
    public fun start(scope: CoroutineScope) {
        scope.launch(dispatcher) {
            val utp = UtpRefuser()
            val buffer = ByteArray(MAX_DATAGRAM)
            while (!socket.isClosed) {
                val datagram = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(datagram)
                } catch (closed: IOException) {
                    return@launch
                }
                val refusal = utp.refusalOf(datagram.data, datagram.length)
                if (refusal != null) {
                    reply(refusal, datagram)
                    continue
                }
                val message =
                    try {
                        Krpc.decode(datagram.data, datagram.length)
                    } catch (malformed: KrpcException) {
                        // An open UDP port receives everything; a datagram that is not KRPC is
                        // somebody else's business.
                        continue
                    }
                when (message) {
                    is KrpcMessage.Query -> {
                        queriesSeen++
                        answer(message, datagram)
                    }

                    else -> {
                        waiting.remove(key(message.transactionId))?.complete(message)
                    }
                }
            }
        }
    }

    override suspend fun query(
        node: PeerAddress,
        method: String,
        arguments: BDictionary,
    ): KrpcMessage.Response? =
        withContext(dispatcher) {
            val transaction = ByteArray(TRANSACTION_SIZE) { random.nextInt(256).toByte() }
            val pending = CompletableDeferred<KrpcMessage>()
            waiting[key(transaction)] = pending
            try {
                val packet = Krpc.encode(KrpcMessage.Query(transaction, method, arguments))
                val endpoint = InetSocketAddress(node.host, node.port)
                if (endpoint.isUnresolved) return@withContext null
                socket.send(DatagramPacket(packet, packet.size, endpoint))
                // A node that does not answer is a null and not an exception: on UDP that is the
                // ordinary case, and every caller above treats it as information.
                withTimeoutOrNull(timeout) { pending.await() } as? KrpcMessage.Response
            } catch (unreachable: IOException) {
                null
            } finally {
                waiting.remove(key(transaction))
            }
        }

    /** Answers the query where it came from; a send that fails is a node that left. */
    private fun answer(
        query: KrpcMessage.Query,
        datagram: DatagramPacket,
    ) {
        val respond = onQuery ?: return
        reply(Krpc.encode(respond(query, PeerAddress(datagram.address.hostAddress, datagram.port))), datagram)
    }

    private fun reply(
        bytes: ByteArray,
        datagram: DatagramPacket,
    ) {
        try {
            socket.send(DatagramPacket(bytes, bytes.size, datagram.socketAddress))
        } catch (unreachable: IOException) {
            // UDP has no one to tell: the asker will time out, as it would on a lost datagram.
            return
        }
    }

    override fun close() {
        socket.close()
        waiting.values.forEach { it.cancel() }
        waiting.clear()
    }

    private fun key(transaction: ByteArray): String = transaction.joinToString(",") { it.toString() }

    public companion object {
        /** Two bytes, which is what every implementation uses and what BEP 5's examples show. */
        public const val TRANSACTION_SIZE: Int = 2

        /** Larger than any KRPC reply: `nodes` is eight nodes of 26 bytes plus a little. */
        public const val MAX_DATAGRAM: Int = 4096

        public val DEFAULT_TIMEOUT: Duration = 5.seconds
    }
}
