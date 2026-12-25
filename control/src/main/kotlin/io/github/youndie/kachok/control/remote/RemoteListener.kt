package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.control.socket.WebPage
import io.github.youndie.kachok.control.socket.WebSocketServer
import io.github.youndie.kachok.wire.Refusal
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Version
import io.github.youndie.kachok.wire.wireName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.StandardProtocolFamily
import java.nio.channels.ServerSocketChannel

/**
 * The socket the home network reaches, which lets in nobody it does not know
 * ([B-199](../../../../../../../../../../docs/backlog/B-199-the-listener-refuses-everything-unpaired.md)).
 *
 * **Everybody is asked, this computer's own programs too.** Who a connection is follows from the
 * socket it arrived at and not from the address it came from: a proxy or an emulator on this
 * computer would otherwise make a stranger the owner. `serve`'s loopback socket is another one.
 *
 * **IPv4 alone.** The phone is given IPv4 addresses, and an IPv6 address of this computer may be one
 * the whole internet reaches: there is no router's translation in front of it.
 *
 * The port is the caller's, and one that is taken is the system's own exception and never another
 * port: the phones know this one. It is not told to `PortMapper`, which maps the peers' port and has no
 * way to hear of this one.
 */
public class RemoteListener internal constructor(
    server: ServerSocket,
    private val codes: PairingCodes,
    private val devices: RemoteDevices,
    private val identity: RemoteIdentity,
    private val hostName: String?,
    scope: CoroutineScope,
    guard: WebSocketServer.Guard,
    /** Null while there is no engine to speak for: the window listens before it has one. */
    private val backend: () -> Backend?,
) : AutoCloseable {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    private val socket =
        WebSocketServer(server, allowedOrigins = emptySet(), guard = guard, page = { page }) { stranger ->
            stranger.onMessage = { text -> greet(stranger, text) }
        }
    private val letIn = MutableStateFlow<Map<String, WebSocketServer.Connection>>(emptyMap())
    private val ids = MutableStateFlow<Set<String>>(emptySet())
    private val watching: Job

    public val port: Int get() = socket.port

    /**
     * What a browser finds at this port, and the only page whose socket is let in, to be asked who it is like any
     * other. Taken away, the browsers that are connected are told goodbye and the phones are not
     * ([B-252](../../../../../../../../../../docs/backlog/B-252-the-listener-serves-a-page.md)).
     */
    @Volatile
    public var page: WebPage? = null
        set(value) {
            field = value
            if (value == null) letIn.value.values.forEach(::closeIfOfPage)
        }

    /** The devices that are connected now. */
    public val connected: StateFlow<Set<String>> = ids.asStateFlow()

    init {
        socket.start()
        watching = scope.launch { devices.devices.collect { closeUnlisted() } }
    }

    /**
     * What a connection says before it is anybody, on the thread that reads it, so the next thing it
     * says is not looked at before this one is settled. One refusal ends it.
     */
    private fun greet(
        stranger: WebSocketServer.Connection,
        text: String,
    ) {
        val request =
            try {
                json.decodeFromString<Request>(text)
            } catch (unreadable: IllegalArgumentException) {
                return refuse(stranger, "?", "not a request this client understands", Refusal.OTHER)
            }
        when (request) {
            is Request.Pair -> pair(stranger, request)
            is Request.Hello -> hello(stranger, request)
            else -> refuse(stranger, request.wireName, "say who you are first", Refusal.OTHER)
        }
    }

    private fun pair(
        stranger: WebSocketServer.Connection,
        request: Request.Pair,
    ) {
        // Everything that could refuse it whatever the code is comes before the code is spent.
        Version.refusal(PAIR, request.version)?.let { return refuse(stranger, it) }
        if (backend() == null) return refuse(stranger, PAIR, NOT_READY, Refusal.OTHER)
        codes.use(request.code)?.let { return refuse(stranger, PAIR, it.why, it.reason) }
        val issued = devices.issue(request.name, replaces = request.deviceId)
        // As long again: the time it took to pair is not taken from the hello that follows.
        stranger.allow(RemoteDevices.PENDING)
        send(stranger, Reply.Paired(issued.deviceId, issued.token, nameFor(stranger), identity.instanceId))
    }

    private fun hello(
        stranger: WebSocketServer.Connection,
        request: Request.Hello,
    ) {
        Version.refusal(HELLO, request.version)?.let { return refuse(stranger, it) }
        val engine = backend() ?: return refuse(stranger, HELLO, NOT_READY, Refusal.OTHER)
        val device =
            devices.hello(request.deviceId, request.token, letIn = { arrived(it.id, stranger) })
                ?: return refuse(stranger, HELLO, "this device is no longer paired", Refusal.NOT_PAIRED)
        stranger.prove(MAX_MESSAGE)
        send(stranger, Reply.Welcome(nameFor(stranger), Version.CURRENT))
        engine.connected(stranger, remote = true, onClosed = { left(device.id, stranger) })
    }

    private fun arrived(
        deviceId: String,
        connection: WebSocketServer.Connection,
    ) {
        var older: WebSocketServer.Connection? = null
        letIn.update {
            older = it[deviceId]
            it + (deviceId to connection)
        }
        ids.value = letIn.value.keys
        // One each: a phone that lost its network comes back before this side has noticed.
        older?.finish(REPLACED, "this device connected again")
        // Taken away while it was saying hello.
        if (page == null) closeIfOfPage(connection)
    }

    private fun closeIfOfPage(connection: WebSocketServer.Connection) {
        if (connection.isOfPage) connection.finish(NOT_ALLOWED, "the remote in a browser was turned off")
    }

    private fun left(
        deviceId: String,
        connection: WebSocketServer.Connection,
    ) {
        // The time first: whoever is told that it has gone reads when.
        devices.closed(deviceId)
        letIn.update { if (it[deviceId] === connection) it - deviceId else it }
        ids.value = letIn.value.keys
    }

    private fun closeUnlisted() {
        val listed = devices.devices.value.mapTo(HashSet()) { it.id }
        letIn.value.forEach { (id, connection) ->
            if (id !in listed) connection.finish(NOT_ALLOWED, "this device is no longer paired")
        }
    }

    private fun nameFor(connection: WebSocketServer.Connection): String =
        HomeNetwork.nameOf(hostName, connection.localAddress.hostAddress.orEmpty())

    private fun refuse(
        stranger: WebSocketServer.Connection,
        request: String,
        why: String,
        reason: Refusal,
    ): Unit = refuse(stranger, Reply.Refused(request, why, reason))

    private fun refuse(
        stranger: WebSocketServer.Connection,
        refused: Reply.Refused,
    ) {
        send(stranger, refused)
        stranger.finish(NOT_ALLOWED)
    }

    private fun send(
        connection: WebSocketServer.Connection,
        reply: Reply,
    ): Unit = connection.sendText(json.encodeToString<Reply>(reply))

    /**
     * Nobody reaches this computer any more, and a code that is on the screen opens nothing. The
     * devices stay paired.
     */
    override fun close() {
        codes.cancel()
        socket.close()
        watching.cancel()
    }

    public companion object {
        /**
         * Listening on [port] when this returns.
         *
         * @throws java.io.IOException when it is taken, in the system's words; nothing listens then.
         */
        public fun open(
            port: Int,
            codes: PairingCodes,
            devices: RemoteDevices,
            identity: RemoteIdentity,
            hostName: String?,
            scope: CoroutineScope,
            backend: () -> Backend?,
        ): RemoteListener =
            RemoteListener(bound(port), codes, devices, identity, hostName, scope, WebSocketServer.Guard(), backend)

        internal fun bound(port: Int): ServerSocket {
            val channel = ServerSocketChannel.open(StandardProtocolFamily.INET)
            try {
                channel.bind(InetSocketAddress(port))
            } catch (taken: java.io.IOException) {
                channel.close()
                throw taken
            }
            return channel.socket()
        }

        /**
         * The largest `.torrent` there may be, in base64, and a kibibyte for the request around it. It comes to
         * four mebibytes, and the window's whole heap is sixty-four.
         */
        private const val MAX_MESSAGE = Request.AddTorrent.MAX_BYTES / 3 * 4 + 1024L
        private const val PAIR = "pair"
        private const val HELLO = "hello"
        private const val NOT_READY = "the client on the computer is not ready yet; try again in a moment"

        /** A close code for a policy, which is what a refusal is (RFC 6455 §7.4.1). */
        private const val NOT_ALLOWED = 1008

        /** Of the range that is an application's own. */
        private const val REPLACED = 4000
    }
}
