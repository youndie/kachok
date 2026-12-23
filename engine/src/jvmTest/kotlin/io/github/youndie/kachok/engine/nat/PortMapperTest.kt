package io.github.youndie.kachok.engine.nat

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * B-103: the mapper against a router that answers, one that refuses, and one that is not there.
 *
 * **The third is the case this network actually has** — neither NAT-PMP nor UPnP drew an answer
 * from the gateway here, and the reference client's log says the same — so it is the one with the
 * timing assertion on it. A client that stalls at start-up waiting for a router that will never
 * answer is worse than one that never asked.
 */
class PortMapperTest {
    private val routers = mutableListOf<FakeRouter>()

    @AfterTest
    fun close() {
        routers.forEach { it.close() }
    }

    /** A router on the loopback that answers NAT-PMP however the test tells it to. */
    private inner class FakeRouter(
        private val answer: (ByteArray) -> ByteArray?,
    ) {
        private val socket = DatagramSocket(0, InetAddress.getLoopbackAddress())
        val port: Int get() = socket.localPort
        val received = mutableListOf<ByteArray>()

        /** When the first datagram got here, on [System.nanoTime]'s clock. */
        val firstAt = CompletableFuture<Long>()

        init {
            routers += this
            Thread
                .ofVirtual()
                .start {
                    while (!socket.isClosed) {
                        try {
                            val buffer = ByteArray(64)
                            val packet = DatagramPacket(buffer, buffer.size)
                            socket.receive(packet)
                            firstAt.complete(System.nanoTime())
                            val request = buffer.copyOf(packet.length)
                            synchronized(received) { received += request }
                            answer(request)?.let {
                                socket.send(DatagramPacket(it, it.size, packet.socketAddress))
                            }
                        } catch (closed: java.io.IOException) {
                            // The test closed the socket. That is how every one of these ends.
                            return@start
                        }
                    }
                }
        }

        fun close() = socket.close()
    }

    /**
     * A mapper pointed at a fake router, by talking to the loopback on the router's own port.
     *
     * [searched] is where the UPnP search goes and is never answered, with a short window: these
     * tests are about the NAT-PMP side, and a real discovery would add three seconds to every one
     * of them for an answer that is always no. **The local address is named too**, and [onListing]
     * hears when it is asked for: left at its default, the mapper listed the machine's own adapters
     * and opened a socket on each, and a test with a clock timed those (B-219).
     */
    private fun mapperFor(
        router: FakeRouter,
        attempts: Int = 2,
        searched: FakeRouter = FakeRouter { null },
        onListing: () -> Unit = {},
    ): PortMapper =
        PortMapper(
            gateway = InetAddress.getLoopbackAddress(),
            timeout = 300.milliseconds,
            attempts = attempts,
            routerPort = router.port,
            upnp =
                UpnpMapper(
                    discoveryTimeout = 50.milliseconds,
                    searchAddress = InetAddress.getLoopbackAddress().hostAddress,
                    searchPort = searched.port,
                    localAddresses = {
                        onListing()
                        listOf(InetAddress.getLoopbackAddress())
                    },
                ),
        )

    @Test
    fun aRouterThatForwardsTheportIsReportedAsMapped() {
        val router = FakeRouter { request -> reply(request, result = 0, external = 49_152, lifetime = 7200) }
        val mapped = mapperFor(router).map(6881) as PortMapping.Mapped

        assertEquals(49_152, mapped.externalPort, "the router's port, not the one asked for")
        assertEquals(7200, mapped.lifetimeSeconds)
        assertEquals(6881, requestedInternalPort(router), "the port asked for is the one that was bound")
    }

    /** A refusal reaches the caller in the router's own terms rather than as a silence. */
    @Test
    fun aRouterThatRefusesSaysWhy() {
        val router = FakeRouter { request -> reply(request, result = 2, external = 0, lifetime = 0) }
        val refused = mapperFor(router).map(6881) as PortMapping.NotMapped
        assertTrue(refused.because.contains("switched off"), refused.because)
    }

    /**
     * The case this network has, and the assertion is on the clock.
     *
     * The bound covers **both** protocols, because silence from NAT-PMP is what sends the mapper on
     * to UPnP — so the thing a person would wait through is the sum, not either half. With the real
     * settings that sum is two attempts of two seconds and then a three-second search; the ask is
     * off the opening path for exactly that reason, and this test is what keeps the total from
     * growing into something no launch can hide.
     *
     * **It covers the mapper's own waits and not the machine's adapters**: here two attempts of
     * 300 ms and a search of 50 ms, from one address the test names. Listing the adapters is outside
     * every one of the mapper's timeouts, and so is making its HTTP client, which is done before the
     * clock starts. This went red twice on a Windows runner and what took the seconds was not found
     * (B-219), so the message says where the time went, and what was left out of it.
     */
    @Test
    fun aRouterThatNeverAnswersGivesUpQuicklyAndSaysSo() {
        val silent = FakeRouter { null }
        val searched = FakeRouter { null }
        var listedAt = 0L
        val making = System.nanoTime()
        val mapper = mapperFor(silent, searched = searched, onListing = { listedAt = System.nanoTime() })
        val started = System.nanoTime()
        val result = mapper.map(6881) as PortMapping.NotMapped
        val ended = System.nanoTime()

        assertTrue(result.because.contains("does not answer NAT-PMP"), result.because)
        // And it says what the fallback found too, rather than reporting only the first failure.
        assertTrue(result.because.contains("UPnP", ignoreCase = true), result.because)
        // Without this the search could be failing to leave at all, and its wait would be in no clock.
        val searchedAt = searched.firstAt.get(5, TimeUnit.SECONDS)
        assertTrue(
            millis(started, ended) < 2_000,
            "gave up after ${millis(started, ended)}ms, which is a start-up somebody waits through: " +
                "NAT-PMP ${millis(started, listedAt)}ms, listing the addresses and opening a socket on each " +
                "${millis(listedAt, searchedAt)}ms, the UPnP search ${millis(searchedAt, ended)}ms; " +
                "making the mapper took ${millis(making, started)}ms more and is not counted",
        )
        assertEquals(2, silent.received.size, "it must retry once before giving up, and not more")
    }

    private fun millis(
        from: Long,
        to: Long,
    ): Long = (to - from) / 1_000_000

    /** Somebody else's traffic on the socket is not an answer and not a failure. */
    @Test
    fun anUnrelatedDatagramIsIgnoredRatherThanTakenAsAnAnswer() {
        val seen =
            java.util.concurrent.atomic
                .AtomicInteger()
        val noisy =
            FakeRouter { request ->
                // First a NAT-PMP *request* from another host on the segment — a datagram that
                // reaches our socket and is not a reply to anything — and only then the real answer.
                if (seen.incrementAndGet() == 1) ByteArray(NatPmp.REQUEST_SIZE) else reply(request, 0, 49_152, 7200)
            }
        val result = mapperFor(noisy, attempts = 3).map(6881)
        assertTrue(result is PortMapping.Mapped, "the noise was taken as the answer: $result")
    }

    /** Releasing names the port being dropped and asks for no time at all. */
    @Test
    fun releasingSendsTheReleasePacket() {
        val router = FakeRouter { request -> reply(request, 0, 0, 0) }
        mapperFor(router).release(6881)

        val sent = synchronized(router.received) { router.received.last() }
        assertEquals(6881, (sent[4].toInt() and 0xFF shl 8) or (sent[5].toInt() and 0xFF))
        assertEquals(
            0,
            (sent[6].toInt() and 0xFF shl 8) or (sent[7].toInt() and 0xFF),
            "a release names no external port",
        )
        assertEquals(0, sent.copyOfRange(8, 12).fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) })
    }

    /** Renewal is at half the lease, which leaves room for one failure before the hole closes. */
    @Test
    fun renewalIsHalfTheLease() {
        val router = FakeRouter { request -> reply(request, 0, 49_152, 7200) }
        val mapper = mapperFor(router)
        val mapped = mapper.map(6881) as PortMapping.Mapped
        assertEquals(3600, mapper.renewAfter(mapped).inWholeSeconds)
    }

    /** There is always a gateway guess, even when the platform's route command says nothing. */
    @Test
    fun aGatewayIsFoundOrGuessedRatherThanLeftNull() {
        val gateway = PortMapper.defaultGateway()
        assertTrue(gateway != null, "no gateway and no fallback: the mapper would never try at all")
    }

    private fun requestedInternalPort(router: FakeRouter): Int {
        val request = synchronized(router.received) { router.received.first() }
        return ((request[4].toInt() and 0xFF) shl 8) or (request[5].toInt() and 0xFF)
    }

    private fun reply(
        request: ByteArray,
        result: Int,
        external: Int,
        lifetime: Int,
    ): ByteArray {
        val packet = ByteArray(NatPmp.RESPONSE_SIZE)
        packet[0] = 0
        packet[1] = ((request[1].toInt() and 0xFF) + NatPmp.RESPONSE_FLAG).toByte()
        packet[2] = (result ushr 8).toByte()
        packet[3] = result.toByte()
        packet[8] = request[4]
        packet[9] = request[5]
        packet[10] = (external ushr 8).toByte()
        packet[11] = external.toByte()
        packet[12] = (lifetime ushr 24).toByte()
        packet[13] = (lifetime ushr 16).toByte()
        packet[14] = (lifetime ushr 8).toByte()
        packet[15] = lifetime.toByte()
        return packet
    }
}
