package io.github.youndie.kachok.ui.session

import io.github.youndie.kachok.control.remote.HomeNetwork
import io.github.youndie.kachok.control.remote.PairingCode
import io.github.youndie.kachok.control.remote.PairingCodes
import io.github.youndie.kachok.control.remote.QrCode
import io.github.youndie.kachok.control.remote.RemoteAccess
import io.github.youndie.kachok.control.remote.RemoteDesk
import io.github.youndie.kachok.control.remote.RemoteDevice
import io.github.youndie.kachok.control.remote.RemoteDevices
import io.github.youndie.kachok.control.remote.RemoteListener
import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.control.socket.WebPage
import io.github.youndie.kachok.ui.settings.QrModules
import io.github.youndie.kachok.ui.settings.RemoteAction
import io.github.youndie.kachok.ui.settings.RemoteBody
import io.github.youndie.kachok.ui.settings.RemoteCode
import io.github.youndie.kachok.ui.settings.RemoteDeviceRow
import io.github.youndie.kachok.ui.settings.RemoteSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import java.io.IOException
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The window's side of the phones: whether they may connect, the code a person is showing, and who is
 * in ([B-202](../../../../../../../../../../docs/backlog/B-202-the-window-s-section-remote-control.md)).
 *
 * **One coroutine changes all of it**, and everybody else asks through a queue: opening the port may
 * wait for the network, and revoking a device writes to the disk, so neither happens where the window
 * is drawn.
 *
 * **A code lives while it can be seen**: while the settings are on the screen and the code's own row is
 * in sight. Nobody can use one that nobody is showing.
 */
internal class RemoteControl(
    private val config: Path,
    private val codes: PairingCodes = PairingCodes(),
    private val addresses: () -> List<String> = HomeNetwork::addresses,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val time: TimeSource = TimeSource.Monotonic,
    /** What a browser is given; null in a build that was made without it. Reads the disk. */
    private val page: () -> WebPage? = { null },
    /** Told who answers `kachok remote`, and null when this has ended. */
    private val desk: (RemoteDesk?) -> Unit = {},
) {
    private sealed interface Request {
        class Turn(
            val on: Boolean,
        ) : Request

        class TurnPage(
            val on: Boolean,
        ) : Request

        class Shown(
            val isShown: Boolean,
        ) : Request

        class Act(
            val action: RemoteAction,
        ) : Request

        /** Something this follows has changed: a device, a connection, the code. */
        data object Look : Request
    }

    private val requests = Channel<Request>(Channel.UNLIMITED)
    private val drawn = MutableStateFlow(RemoteSettings())

    val settings: StateFlow<RemoteSettings> = drawn.asStateFlow()

    /** Off and on again is two requests and not none: it is how a taken port is tried once more. */
    fun turn(on: Boolean) {
        requests.trySend(Request.Turn(on))
    }

    /** Of use while the other switch is on, and kept while it is not. */
    fun turnPage(on: Boolean) {
        requests.trySend(Request.TurnPage(on))
    }

    /** The settings are on the screen. */
    fun shown() {
        requests.trySend(Request.Shown(true))
    }

    /** They are not any more, and the code goes with them. */
    fun left() {
        requests.trySend(Request.Shown(false))
    }

    fun act(action: RemoteAction) {
        requests.trySend(Request.Act(action))
    }

    /** Until it is cancelled, and nothing listens after. [backend] is who a phone speaks to. */
    @OptIn(ExperimentalCoroutinesApi::class) // `onTimeout`
    suspend fun run(
        scope: CoroutineScope,
        backend: Backend,
    ) {
        val devices = RemoteAccess.devicesIn(config)
        val session = Session(scope, backend, devices)
        val following =
            scope.launch { merge(devices.devices, devices.undeleted).collect { requests.trySend(Request.Look) } }
        desk(RemoteDesk(devices))
        try {
            while (true) {
                select {
                    requests.onReceive { session.handle(it) }
                    if (session.isCountingDown) onTimeout(COUNTDOWN) {}
                }
                session.settle()
                drawn.value = session.state()
            }
        } finally {
            session.stop()
            following.cancel()
            desk(null)
        }
    }

    private class Listening(
        val access: RemoteAccess,
        val listener: RemoteListener,
        val following: Job,
    )

    private inner class Session(
        private val scope: CoroutineScope,
        private val backend: Backend,
        private val devices: RemoteDevices,
    ) {
        private var access: RemoteAccess? = null
        private var listening: Listening? = null
        private var failure: RemoteBody.BindFailed? = null

        private val page = page()
        private var isPageOn = false

        /** What browsers are given now. */
        private val served: WebPage? get() = page.takeIf { isPageOn }

        private var isShown = false
        private var isCodeInSight = false
        private var isPairingAnother = false
        private var code: PairingCode? = null
        private var usedAt: TimeMark? = null
        private var revoking: String? = null

        private var here: List<String> = emptyList()
        private var lookedAt: TimeMark? = null
        private var picture: Pair<String, QrModules>? = null

        /** With nothing to count down there is nothing to wake up for: what else changes says so itself. */
        val isCountingDown: Boolean get() = isShown && listening != null

        fun handle(request: Request) {
            when (request) {
                is Request.Turn -> {
                    if (request.on) listen() else stop()
                }

                is Request.TurnPage -> {
                    isPageOn = request.on
                    listening?.listener?.page = served
                }

                is Request.Shown -> {
                    if (request.isShown) isShown = true else leave()
                }

                is Request.Act -> {
                    act(request.action)
                }

                Request.Look -> {}
            }
        }

        private fun act(action: RemoteAction) {
            when (action) {
                is RemoteAction.CodeSeen -> {
                    isCodeInSight = action.isSeen
                    if (!action.isSeen) dropCode()
                }

                RemoteAction.NewCode -> {
                    if (listening != null) code = codes.show()
                    usedAt = null
                }

                RemoteAction.PairAnother -> {
                    // Not the one that let the last phone in, which may still be here.
                    dropCode()
                    isPairingAnother = true
                }

                is RemoteAction.CopyLink, is RemoteAction.OpenLink -> {
                    // The window's to do: this has neither a clipboard nor a browser.
                }

                is RemoteAction.AskToRevoke -> {
                    revoking = action.id
                }

                RemoteAction.KeepDevice -> {
                    revoking = null
                }

                is RemoteAction.Revoke -> {
                    revoking = null
                    devices.revoke(action.id)
                }
            }
        }

        private fun listen() {
            if (listening != null) return
            failure = null
            val access = access ?: RemoteAccess(config, codes, devices).also { access = it }
            val listener =
                try {
                    access.listen(scope) { backend }
                } catch (taken: IOException) {
                    failure = RemoteBody.BindFailed(access.identity.port, taken.message ?: taken.toString())
                    return
                }
            listener.page = served
            val changes = merge(codes.shown, listener.connected)
            listening = Listening(access, listener, scope.launch { changes.collect { requests.trySend(Request.Look) } })
            desk(RemoteDesk(access, listener, addresses))
        }

        fun stop() {
            failure = null
            revoking = null
            isPairingAnother = false
            listening?.let {
                desk(RemoteDesk(devices))
                it.following.cancel()
                it.listener.close()
            }
            listening = null
            dropCode()
        }

        private fun leave() {
            isShown = false
            isPairingAnother = false
            revoking = null
            dropCode()
        }

        private fun dropCode() {
            if (code != null) codes.cancel()
            code = null
            usedAt = null
        }

        private val isPairing: Boolean get() = isPairingAnother || rows().isEmpty()

        fun settle() {
            if (listening == null || !isShown) return
            if (lookedAt.isOlderThan(LOOK_AGAIN)) {
                here = addresses()
                lookedAt = time.markNow()
            }
            if (code?.isUsed == true && usedAt == null) {
                usedAt = time.markNow()
                isPairingAnother = false
            }
            when {
                here.isEmpty() -> dropCode()
                isCodeInSight && isPairing -> renewCode()
            }
        }

        /**
         * A code that was used stays until its phone is listed, which is a moment later. One whose phone
         * never said who it is, that was guessed at too often, or that ran out, is followed by another.
         */
        private fun renewCode() {
            if (code?.isUsed == true && !usedAt.isOlderThan(PHONE_ARRIVES)) return
            val current = codes.shown.value
            code = if (current != null && current.left > Duration.ZERO) current else codes.show()
            usedAt = null
        }

        private fun TimeMark?.isOlderThan(age: Duration): Boolean = this == null || elapsedNow() > age

        fun state(): RemoteSettings {
            val rows = rows()
            return RemoteSettings(body(rows), revoking = rows.firstOrNull { it.id == revoking }, hasPage = page != null)
        }

        private fun body(rows: List<RemoteDeviceRow>): RemoteBody {
            failure?.let { return it }
            val access =
                listening?.access ?: return if (rows.isEmpty()) RemoteBody.Nothing else RemoteBody.Off(rows)
            val withPort = here.map { "$it:${access.identity.port}" }
            if (!isPairing) return RemoteBody.Devices(withPort, rows)
            return RemoteBody.Pairing(withPort, code?.let { drawnCode(access, it) }, rows)
        }

        private fun drawnCode(
            access: RemoteAccess,
            code: PairingCode,
        ): RemoteCode {
            val link = access.link(code, here)
            val page = link.page.takeIf { served != null }
            val text = page ?: link.text
            val picture = picture?.takeIf { it.first == text } ?: (text to modulesOf(text)).also { picture = it }
            return RemoteCode(code.text, timeLeft(code.left), picture.second, page)
        }

        private fun rows(): List<RemoteDeviceRow> {
            val connected =
                listening
                    ?.listener
                    ?.connected
                    ?.value
                    .orEmpty()
            val listed = devices.devices.value
            val undeleted = devices.undeleted.value
            val everybody = listed + undeleted
            return listed.map { it.row(everybody, isConnected = it.id in connected) } +
                undeleted.map { it.row(everybody, problem = UNDELETED) }
        }

        private fun RemoteDevice.row(
            everybody: List<RemoteDevice>,
            isConnected: Boolean = false,
            problem: String? = null,
        ) = RemoteDeviceRow(
            id = id,
            name = name,
            paired = pairedWhen(this, everybody),
            lastConnected = MINUTE.format(Instant.ofEpochMilli(lastConnectedAtMillis).atZone(zone)),
            isConnected = isConnected,
            problem = problem,
        )

        /** The day, and as much more as it takes to tell this phone from the others of its name. */
        private fun pairedWhen(
            device: RemoteDevice,
            everybody: List<RemoteDevice>,
        ): String {
            val namesakes = everybody.filter { it.name == device.name && it.id != device.id }

            fun isEnough(precision: DateTimeFormatter) =
                namesakes.none { it.paired(precision) == device.paired(precision) }
            return when {
                isEnough(DAY) -> device.paired(DAY)
                isEnough(MINUTE) -> device.paired(MINUTE)
                else -> "${device.paired(MINUTE)}, ${device.id.take(ID_SHOWN)}"
            }
        }

        private fun RemoteDevice.paired(precision: DateTimeFormatter): String =
            precision.format(Instant.ofEpochMilli(pairedAtMillis).atZone(zone))
    }

    private companion object {
        val COUNTDOWN = 250.milliseconds

        /** A laptop changes networks, and nothing says that it has. */
        val LOOK_AGAIN = 2.seconds

        /** A little longer than the client waits for it. */
        val PHONE_ARRIVES = 6.seconds

        const val UNDELETED =
            "Its record could not be deleted, so a restart will let it in again. Revoke it once more to try again."

        /** As much of it as `kachok remote` prints. */
        const val ID_SHOWN = 8

        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    }
}

internal fun modulesOf(text: String): QrModules = QrCode.of(text).let { QrModules(it.size, it::isDark) }

/** Rounded up, so that a code that still opens something never says that it has no time left. */
internal fun timeLeft(left: Duration): String {
    val seconds = (left + 1.seconds - 1.milliseconds).inWholeSeconds
    val minutes = seconds / 60
    return when {
        minutes == 0L -> "$seconds s left"
        seconds % 60 == 0L -> "$minutes min left"
        else -> "$minutes min ${seconds % 60} s left"
    }
}
