package io.github.youndie.kachok.control.remote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties
import kotlin.io.path.name
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** A phone that was let in, as the person sees it. */
public class RemoteDevice internal constructor(
    public val id: String,
    /** A stranger's text, already cut and cleaned. */
    public val name: String,
    public val pairedAtMillis: Long,
    /** When it was last here: when its connection ended, or its last accepted `hello` where that was never seen. */
    public val lastConnectedAtMillis: Long,
)

/** What `paired` carries. [token] exists here and on the phone, and nowhere on this side again. */
public class IssuedToken internal constructor(
    public val deviceId: String,
    public val token: String,
)

/**
 * Which phones were let in, one file each under [directory]
 * ([B-198](../../../../../../../../../../docs/backlog/B-198-the-devices-codes-tokens-and-revoking.md)).
 *
 * **The disk has the token's SHA-256 and not the token**: the configuration directory is in people's
 * backups. It is 256 random bits, so the hash needs no salt.
 *
 * **A phone is a device from its first [hello].** The answer to `pair` can be lost on the way, and a
 * device made there would be a row no phone knows. Until then it is held in memory, for as long as a
 * connection has to say who it is.
 *
 * **A file that cannot be read costs that device its pairing and nobody else's**, and is said once.
 */
public class RemoteDevices(
    private val directory: Path,
    private val random: SecureRandom = SecureRandom(),
    private val time: TimeSource = TimeSource.Monotonic,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
    private val report: (String) -> Unit = ::sayOnStandardError,
) {
    private class Record(
        val device: RemoteDevice,
        val hash: ByteArray,
    )

    private class Pending(
        val name: String,
        val hash: ByteArray,
        val replaces: String?,
        val pairedAtMillis: Long,
        val until: TimeMark,
    )

    private val lock = Any()
    private val records = LinkedHashMap<String, Record>()
    private val pending = HashMap<String, Pending>()
    private val undeletable = LinkedHashMap<String, RemoteDevice>()
    private val listed = MutableStateFlow<List<RemoteDevice>>(emptyList())
    private val left = MutableStateFlow<List<RemoteDevice>>(emptyList())

    /** In the order they were paired. A device that leaves this list is not let in any more. */
    public val devices: StateFlow<List<RemoteDevice>> = listed.asStateFlow()

    /**
     * Revoked, and their files could not be deleted: out until a restart, which would let them in
     * again. To [revoke] one once more is to try its file once more.
     */
    public val undeleted: StateFlow<List<RemoteDevice>> = left.asStateFlow()

    init {
        load()
        publish()
    }

    /**
     * An id and a token for a phone whose code was right. Nothing is listed or written yet.
     *
     * [replaces] is the device the phone says it was; its record goes when the new one is made, and
     * not before, so a phone that never got this answer still has its old pairing.
     */
    public fun issue(
        name: String,
        replaces: String?,
    ): IssuedToken =
        synchronized(lock) {
            val issued = IssuedToken(deviceId = randomBytes(ID_BYTES).toHexString(), token = token())
            pending[issued.deviceId] =
                Pending(cleaned(name), hash(issued.token), replaces, currentTimeMillis(), time.markNow() + PENDING)
            issued
        }

    /**
     * The device, when [token] is the one it was given; null for a wrong token, for one that was
     * revoked and for one that never was, which are told the same.
     *
     * [letIn] is where the caller notes whose connection it is. It is called before a [revoke] can
     * come between, so whoever closes a revoked device's connection always finds it.
     */
    public fun hello(
        deviceId: String,
        token: String,
        letIn: (RemoteDevice) -> Unit = {},
    ): RemoteDevice? =
        synchronized(lock) {
            val given = hash(token)
            val waiting = pending[deviceId]
            val record = records[deviceId]
            val accepted =
                when {
                    waiting != null && !waiting.until.hasPassedNow() && same(waiting.hash, given) -> {
                        RemoteDevice(deviceId, waiting.name, waiting.pairedAtMillis, currentTimeMillis())
                    }

                    record != null && same(record.hash, given) -> {
                        RemoteDevice(deviceId, record.device.name, record.device.pairedAtMillis, currentTimeMillis())
                    }

                    else -> {
                        return null
                    }
                }
            pending.remove(deviceId)
            remember(accepted, given)
            waiting?.replaces?.let(::forget)
            letIn(accepted)
            publish()
            accepted
        }

    /**
     * The device's connection ended, and it was here until now. The time of its `hello` is on the disk
     * since it came, for a computer that never gets to this.
     */
    public fun closed(deviceId: String): Unit =
        synchronized(lock) {
            val record = records[deviceId] ?: return
            val device = RemoteDevice(deviceId, record.device.name, record.device.pairedAtMillis, currentTimeMillis())
            remember(device, record.hash)
            publish()
        }

    /** The device is not let in any more, now or after a restart; the second not when it is [undeleted]. */
    public fun revoke(deviceId: String): Unit =
        synchronized(lock) {
            forget(deviceId)
            publish()
        }

    private fun forget(deviceId: String) {
        // Only an id this side made is ever a file name: what a stranger says is looked up first.
        val device = records.remove(deviceId)?.device ?: undeletable.remove(deviceId) ?: return
        try {
            Files.deleteIfExists(fileOf(deviceId))
        } catch (refused: IOException) {
            undeletable[deviceId] = device
            report("cannot forget a paired device, and it will be let in after a restart: ${refused.message}")
        }
    }

    private fun publish() {
        listed.value = records.values.map { it.device }
        left.value = undeletable.values.toList()
    }

    private fun remember(
        device: RemoteDevice,
        hash: ByteArray,
    ) {
        records[device.id] = Record(device, hash)
        try {
            PrivateFiles.store(
                fileOf(device.id),
                mapOf(
                    NAME to device.name,
                    PAIRED_AT to device.pairedAtMillis.toString(),
                    LAST_CONNECTED_AT to device.lastConnectedAtMillis.toString(),
                    TOKEN_SHA256 to hash.toHexString(),
                ),
            )
        } catch (unwritable: IOException) {
            report("cannot remember a paired device: ${unwritable.message}")
        }
    }

    private fun load() {
        val files =
            try {
                if (!Files.isDirectory(directory)) return
                Files.list(directory).use { paths -> paths.filter { it.name.endsWith(SUFFIX) }.toList() }
            } catch (unreadable: IOException) {
                report("cannot read the paired devices: ${unreadable.message}")
                return
            }
        files
            .mapNotNull(::read)
            .sortedWith(compareBy({ it.device.pairedAtMillis }, { it.device.id }))
            .forEach { records[it.device.id] = it }
    }

    private fun read(file: Path): Record? {
        val problem =
            try {
                val properties = PrivateFiles.load(file)
                val record = recordOf(file.name.removeSuffix(SUFFIX), properties)
                if (record != null) return record
                "it is not whole"
            } catch (unreadable: IOException) {
                unreadable.message
            } catch (malformed: IllegalArgumentException) {
                malformed.message
            }
        report("a paired device has to be paired again, $file cannot be used: $problem")
        return null
    }

    private fun recordOf(
        id: String,
        properties: Properties,
    ): Record? {
        val name = properties.getProperty(NAME) ?: return null
        val pairedAt = properties.getProperty(PAIRED_AT)?.toLongOrNull() ?: return null
        val lastConnectedAt = properties.getProperty(LAST_CONNECTED_AT)?.toLongOrNull() ?: return null
        val hash = properties.getProperty(TOKEN_SHA256)?.takeIf { it.length == HASH_CHARACTERS } ?: return null
        return Record(RemoteDevice(id, cleaned(name), pairedAt, lastConnectedAt), hash.hexToByteArray())
    }

    private fun fileOf(deviceId: String): Path = directory.resolve("$deviceId$SUFFIX")

    private fun token(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(TOKEN_BYTES))

    private fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    private fun hash(token: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(token.encodeToByteArray())

    /** In a time that does not depend on where the two differ. */
    private fun same(
        one: ByteArray,
        other: ByteArray,
    ): Boolean = MessageDigest.isEqual(one, other)

    internal companion object {
        /** As long as a connection has to say `hello` after it was given its token. */
        internal val PENDING = 5.seconds
        private const val ID_BYTES = 16
        private const val TOKEN_BYTES = 32
        private const val HASH_CHARACTERS = 64
        private const val NAME_CHARACTERS = 64
        private const val UNNAMED = "a phone"

        private const val SUFFIX = ".properties"
        private const val NAME = "name"
        private const val PAIRED_AT = "pairedAt"
        private const val LAST_CONNECTED_AT = "lastConnectedAt"
        private const val TOKEN_SHA256 = "tokenSha256"

        /**
         * [name] without what is not drawn, cut to what a row can hold.
         *
         * Control characters, and with them the ones that turn the direction of the text around or
         * break a line: a name from a stranger's program is drawn beside the button that revokes it.
         */
        internal fun cleaned(name: String): String {
            val drawn = name.filterNot { it.category in NOT_DRAWN }.trim()
            val cut = drawn.take(NAME_CHARACTERS)
            // A character outside the first plane is two of these, and half of one is not a character.
            return cut
                .removeSuffix(
                    cut
                        .lastOrNull()
                        ?.takeIf { it.isHighSurrogate() }
                        ?.toString()
                        .orEmpty(),
                ).ifEmpty { UNNAMED }
        }

        private val NOT_DRAWN =
            setOf(
                CharCategory.CONTROL,
                CharCategory.FORMAT,
                CharCategory.LINE_SEPARATOR,
                CharCategory.PARAGRAPH_SEPARATOR,
            )
    }
}
