package io.github.youndie.kachok.engine.io

import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * B-261: whether one virtual thread and one unconnected datagram socket can carry µTP.
 *
 * µTP is every peer's packets on one socket, so two things decide it that TCP never asked: how many
 * datagrams a second one thread takes, and what each one allocates. The second is not obvious from
 * outside. `DatagramChannelImpl.sourceSocketAddress` keeps the *last* sender's address and builds a
 * new `InetSocketAddress` when the next datagram is from somebody else — free with one peer, and
 * one allocation a packet with sixty-four taking turns, which is what a swarm is.
 *
 * Allocation is counted for the whole process, because the per-thread count does not exist for a
 * virtual thread; the other side of each arm is a connected channel, which allocates nothing, and
 * the first row is there to show that. The last receiving row is `DatagramSocket`, the shape the
 * DHT uses now, and is the control: it has to come out higher.
 */
public object DatagramProbe {
    private const val PAYLOAD = 1_400
    private const val PEERS = 64
    private const val ROUNDS = 4
    private val length = 3.seconds
    private val loopback = java.net.InetAddress.getByName("127.0.0.1")
    private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

    private class Sample(
        val perSecond: Double,
        val bytesEach: Double,
    )

    @JvmStatic
    public fun main(args: Array<String>) {
        println(
            "datagram probe: ${System.getProperty("os.name")} ${System.getProperty("os.arch")}, " +
                "JDK ${System.getProperty("java.version")}, ${Runtime.getRuntime().availableProcessors()} cores, " +
                "$PAYLOAD-byte datagrams over loopback, ${ROUNDS - 1} counted rounds of $length",
        )
        val arms =
            linkedMapOf<String, () -> Sample>(
                "receive, DatagramChannel, one peer" to { receiving(1, ::channelReader) },
                "receive, DatagramChannel, $PEERS peers in turn" to { receiving(PEERS, ::channelReader) },
                "receive, DatagramSocket, $PEERS peers in turn" to { receiving(PEERS, ::socketReader) },
                "send, DatagramChannel, one peer" to { sending(1) },
                "send, DatagramChannel, $PEERS peers in turn" to { sending(PEERS) },
            )
        val samples = arms.keys.associateWith { mutableListOf<Sample>() }
        repeat(ROUNDS) { round ->
            arms.forEach { (name, run) ->
                val sample = run()
                if (round > 0) samples.getValue(name) += sample
            }
        }
        println()
        println("| Arm | Datagrams a second, each round | MB/s, the slowest round | Bytes allocated each |")
        println("|---|---|---|---|")
        samples.forEach { (name, taken) ->
            val rates = taken.joinToString(" / ") { "%.0f".format(it.perSecond) }
            val slowest = taken.minOf { it.perSecond } * PAYLOAD / 1e6
            println("| $name | $rates | %.0f | %.1f |".format(slowest, taken.maxOf { it.bytesEach }))
        }
    }

    /** One virtual thread takes what [peers] sockets send it, in turn, as fast as one thread can. */
    private fun receiving(
        peers: Int,
        reader: (DatagramChannel, AtomicBoolean) -> Long,
    ): Sample {
        val stop = AtomicBoolean()
        return open().use { receiver ->
            val senders = List(peers) { open().connect(receiver.localAddress) }
            val sender =
                Thread.ofPlatform().start {
                    val packet = ByteBuffer.allocateDirect(PAYLOAD)
                    var next = 0
                    while (!stop.get()) {
                        packet.clear()
                        senders[next].write(packet)
                        next = if (next + 1 == peers) 0 else next + 1
                    }
                    // The reader may be parked: one more datagram is what lets it see the flag.
                    repeat(3) {
                        Thread.sleep(20)
                        packet.clear()
                        senders[0].write(packet)
                    }
                }
            val sample = measured(stop) { reader(receiver, stop) }
            sender.join()
            senders.forEach { it.close() }
            sample
        }
    }

    /** One virtual thread sends to [peers] addresses in turn; nobody reads, and the kernel drops them. */
    private fun sending(peers: Int): Sample {
        val stop = AtomicBoolean()
        val receivers = List(peers) { open() }
        val targets = receivers.map { it.localAddress }.toTypedArray()
        return open().use { sender ->
            val sample =
                measured(stop) {
                    val packet = ByteBuffer.allocateDirect(PAYLOAD)
                    var sent = 0L
                    while (!stop.get()) {
                        packet.clear()
                        sender.send(packet, targets[(sent % peers).toInt()])
                        sent++
                    }
                    sent
                }
            receivers.forEach { it.close() }
            sample
        }
    }

    private fun measured(
        stop: AtomicBoolean,
        work: () -> Long,
    ): Sample {
        var count = 0L
        val before = threads.totalThreadAllocatedBytes
        val started = TimeSource.Monotonic.markNow()
        val worker = Thread.ofVirtual().start { count = work() }
        Thread.sleep(length.inWholeMilliseconds)
        stop.set(true)
        worker.join()
        val took = started.elapsedNow()
        val allocated = threads.totalThreadAllocatedBytes - before
        return Sample(count / (took.inWholeMicroseconds / 1e6), allocated.toDouble() / count)
    }

    private fun channelReader(
        channel: DatagramChannel,
        stop: AtomicBoolean,
    ): Long {
        val packet = ByteBuffer.allocateDirect(2_048)
        var count = 0L
        while (!stop.get()) {
            packet.clear()
            channel.receive(packet)
            count++
        }
        return count
    }

    private fun socketReader(
        channel: DatagramChannel,
        stop: AtomicBoolean,
    ): Long {
        val socket: DatagramSocket = channel.socket()
        val buffer = ByteArray(2_048)
        var count = 0L
        while (!stop.get()) {
            socket.receive(DatagramPacket(buffer, buffer.size))
            count++
        }
        return count
    }

    private fun open(): DatagramChannel = DatagramChannel.open().bind(InetSocketAddress(loopback, 0))
}
