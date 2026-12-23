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
) {
    public val codes: PairingCodes = PairingCodes()
    public val devices: RemoteDevices = RemoteDevices(config.resolve("remote").resolve("devices"))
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

    /** What the QR code of [code] says, for a computer that is at [addresses]. */
    public fun link(
        code: PairingCode,
        addresses: List<String>,
    ): PairingLink = PairingLink(addresses, identity.port, code.value)
}
