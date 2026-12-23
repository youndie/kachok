package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.control.socket.Backend
import io.github.youndie.kachok.wire.PairingLink
import kotlinx.coroutines.CoroutineScope
import java.nio.file.Path

/**
 * What this user's client keeps for its remotes, in one place on the disk whichever process it is: the
 * window and `kachok serve --remote` let the same phones in, at the same port.
 */
public class RemoteAccess(
    /** This user's kachok, as `configDirectory()` names it. */
    config: Path,
    public val codes: PairingCodes = PairingCodes(),
    /** [devicesIn] of this [config], from somebody who has them already: two would not see what the other revokes. */
    public val devices: RemoteDevices = devicesIn(config),
) {
    public val identity: RemoteIdentity = RemoteIdentity.of(config.resolve("remote").resolve("instance.properties"))

    /**
     * Listening when this returns. It may ask the network for this computer's name, so not from a
     * thread that draws.
     *
     * @throws java.io.IOException when the port is taken, in the system's words; nothing listens then.
     */
    public fun listen(
        scope: CoroutineScope,
        backend: () -> Backend?,
    ): RemoteListener =
        RemoteListener.open(identity.port, codes, devices, identity, HomeNetwork.hostName(), scope, backend)

    /**
     * What the QR code of [code] says, for a computer that is at [addresses]: the first [IN_A_LINK] of
     * them, which is what a code of the largest size here holds. A computer with more has them from
     * containers and virtual machines, whose networks the system numbers after its own.
     */
    public fun link(
        code: PairingCode,
        addresses: List<String>,
    ): PairingLink = PairingLink(addresses.take(IN_A_LINK), identity.port, code.value)

    public companion object {
        private const val IN_A_LINK = 8

        /** The devices alone, for somebody who only reads them: nothing is made where there is nothing. */
        public fun devicesIn(config: Path): RemoteDevices = RemoteDevices(config.resolve("remote").resolve("devices"))
    }
}
