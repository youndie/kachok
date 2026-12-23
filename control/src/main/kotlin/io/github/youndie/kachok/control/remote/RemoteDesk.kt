package io.github.youndie.kachok.control.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What `kachok remote` asks of the client that is running. */
@Serializable
public sealed interface RemoteQuestion {
    @Serializable
    @SerialName("devices")
    public data object Devices : RemoteQuestion

    @Serializable
    @SerialName("code")
    public data object Code : RemoteQuestion

    /** [id] is the beginning of a device's id, as much of it as names one. */
    @Serializable
    @SerialName("revoke")
    public class Revoke(
        public val id: String,
    ) : RemoteQuestion
}

/** What it is told. */
@Serializable
public sealed interface RemoteAnswer {
    @Serializable
    @SerialName("devices")
    public class Devices(
        public val devices: List<Device>,
    ) : RemoteAnswer

    /** A code that is on the screen now, for a phone of this computer's [addresses]. */
    @Serializable
    @SerialName("code")
    public class Code(
        /** What a person types: `K7Q2-M4XD`. */
        public val text: String,
        /** What the QR code says. */
        public val link: String,
        public val addresses: List<String>,
        public val port: Int,
        public val seconds: Long,
    ) : RemoteAnswer

    @Serializable
    @SerialName("revoked")
    public class Revoked(
        public val device: Device,
    ) : RemoteAnswer

    @Serializable
    @SerialName("refused")
    public class Refused(
        public val why: String,
    ) : RemoteAnswer

    @Serializable
    public class Device(
        public val id: String,
        public val name: String,
        public val pairedAtMillis: Long,
        public val lastConnectedAtMillis: Long,
        public val isConnected: Boolean,
    )
}

/**
 * The devices and the code of a client that lets remotes in, for the person who is not at its window
 * or has none ([B-218](../../../../../../../../../../docs/backlog/B-218-kachok-remote-lists-revokes-and-shows-a-code.md)).
 *
 * Asked by another process of the same user through the single-instance lock, whose secret is what
 * says that it is one.
 */
public class RemoteDesk private constructor(
    private val devices: RemoteDevices,
    private val open: Open?,
) {
    private class Open(
        val access: RemoteAccess,
        val listener: RemoteListener,
        val addresses: () -> List<String>,
    )

    public constructor(
        access: RemoteAccess,
        listener: RemoteListener,
        addresses: () -> List<String> = HomeNetwork::addresses,
    ) : this(access.devices, Open(access, listener, addresses))

    /**
     * While no phone may connect. One is thrown out here all the same: whoever lost it has turned the
     * switch off already ([B-227](../../../../../../../../../../docs/backlog/B-227-a-phone-is-not-thrown-out-while-the-switch-is-off.md)).
     */
    public constructor(devices: RemoteDevices) : this(devices, open = null)

    public fun answer(question: RemoteQuestion): RemoteAnswer =
        when (question) {
            RemoteQuestion.Devices -> {
                if (open ==
                    null
                ) {
                    RemoteAnswer.Refused(OFF)
                } else {
                    RemoteAnswer.Devices(devices.devices.value.map(::shown))
                }
            }

            RemoteQuestion.Code -> {
                if (open == null) RemoteAnswer.Refused(OFF) else open.newCode()
            }

            is RemoteQuestion.Revoke -> {
                revoke(question.id)
            }
        }

    private fun Open.newCode(): RemoteAnswer {
        val here = addresses()
        if (here.isEmpty()) {
            return RemoteAnswer.Refused(
                "this computer is on no network a phone could reach it by, so there is no code to show",
            )
        }
        val code = access.codes.show()
        return RemoteAnswer.Code(
            text = code.text,
            link = access.link(code, here).text,
            addresses = here,
            port = access.identity.port,
            seconds = code.left.inWholeSeconds + 1,
        )
    }

    private fun revoke(id: String): RemoteAnswer {
        val meant = devices.devices.value.filter { it.id.startsWith(id.lowercase()) }
        return when {
            id.isEmpty() || meant.isEmpty() -> {
                RemoteAnswer.Refused("no device here has an id that begins with '$id'")
            }

            meant.size > 1 -> {
                RemoteAnswer.Refused("${meant.size} devices have an id that begins with '$id'; give more of it")
            }

            else -> {
                val device = shown(meant.single())
                devices.revoke(device.id)
                if (devices.undeleted.value.any { it.id == device.id }) {
                    RemoteAnswer.Refused(
                        "the record of ${device.name} could not be deleted, so the next kachok that starts lets it in again",
                    )
                } else {
                    RemoteAnswer.Revoked(device)
                }
            }
        }
    }

    private fun shown(device: RemoteDevice) =
        RemoteAnswer.Device(
            device.id,
            device.name,
            device.pairedAtMillis,
            device.lastConnectedAtMillis,
            isConnected = open != null && device.id in open.listener.connected.value,
        )

    internal companion object {
        private const val OFF =
            "the kachok that is running lets no remotes in: turn on Remote control in its window, " +
                "or stop it and start kachok serve --remote"

        /** Names are said and defaults too: the two ends may be of two releases. */
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
    }
}
