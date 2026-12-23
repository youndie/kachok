package io.github.youndie.kachok.control.remote

import io.github.youndie.kachok.wire.PairingLink
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom

/**
 * What a phone remembers this client by: an id, and the port it is always at. Made once and kept
 * ([B-198](../../../../../../../../../../docs/backlog/B-198-the-devices-codes-tokens-and-revoking.md)).
 */
public class RemoteIdentity private constructor(
    public val instanceId: String,
    public val port: Int,
) {
    public companion object {
        /** The one a phone tries when it was told none. */
        public const val DEFAULT_PORT: Int = PairingLink.USUAL_PORT

        /** The identity in [file], or a new one written there. One that cannot be kept lasts this run, and says so. */
        public fun of(
            file: Path,
            random: SecureRandom = SecureRandom(),
            report: (String) -> Unit = ::sayOnStandardError,
        ): RemoteIdentity {
            read(file, report)?.let { return it }
            val made = RemoteIdentity(ByteArray(ID_BYTES).also(random::nextBytes).toHexString(), DEFAULT_PORT)
            try {
                PrivateFiles.store(file, mapOf(INSTANCE_ID to made.instanceId, PORT to made.port.toString()))
            } catch (unwritable: IOException) {
                report("cannot keep what phones know this client by: ${unwritable.message}")
            }
            return made
        }

        private fun read(
            file: Path,
            report: (String) -> Unit,
        ): RemoteIdentity? {
            if (!Files.exists(file)) return null
            val problem =
                try {
                    val properties = PrivateFiles.load(file)
                    val id = properties.getProperty(INSTANCE_ID)?.takeIf { it.length == ID_BYTES * 2 }
                    val port = properties.getProperty(PORT)?.toIntOrNull()?.takeIf { it in PairingLink.PORTS }
                    if (id != null && port != null) return RemoteIdentity(id, port)
                    "it is not whole"
                } catch (unreadable: IOException) {
                    unreadable.message
                } catch (malformed: IllegalArgumentException) {
                    malformed.message
                }
            report("phones will know this client as another one, $file cannot be used: $problem")
            return null
        }

        private const val ID_BYTES = 16
        private const val INSTANCE_ID = "instanceId"
        private const val PORT = "port"
    }
}
