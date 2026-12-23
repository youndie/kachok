package io.github.youndie.kachok.wire

/**
 * What the QR code of a pairing carries: where the computer is, and the code on its screen
 * ([B-200](../../../../../../../../../../docs/backlog/B-200-serve-remote-prints-how-to-pair.md)).
 *
 * `kachok://pair?host=192.168.0.20&host=10.0.0.7&port=6890&code=K7Q2M4XD`. Every address the computer
 * has is a `host` of its own, because the computer cannot tell which one the phone shares with it; the
 * phone tries them together. Nothing in it has to be escaped: an IPv4 address, a number and a code are
 * letters, digits and dots.
 */
public class PairingLink(
    public val hosts: List<String>,
    public val port: Int,
    public val code: String,
) {
    public val text: String
        get() = "$SCHEME${hosts.joinToString("") { "$HOST=$it&" }}$PORT=$port&$CODE=$code"

    public companion object {
        /**
         * Where a computer is asked when a person typed its address and no port, and where it listens unless
         * told otherwise. The owner's to confirm (research, Open question 7).
         */
        public const val USUAL_PORT: Int = 6890

        public val PORTS: IntRange = 1..65_535

        /**
         * What [text] says, or null for anything else a camera may be pointed at. A name that is not
         * known is skipped, so that a later version can say more.
         */
        public fun parse(text: String): PairingLink? {
            if (!text.startsWith(SCHEME)) return null
            val said =
                text
                    .removePrefix(SCHEME)
                    .split('&')
                    .map { it.substringBefore('=') to it.substringAfter('=', missingDelimiterValue = "") }
            val hosts = said.filter { it.first == HOST && it.second.isNotEmpty() }.map { it.second }
            val port =
                said
                    .firstOrNull { it.first == PORT }
                    ?.second
                    ?.toIntOrNull()
                    ?.takeIf { it in PORTS }
            val code = said.firstOrNull { it.first == CODE }?.second.orEmpty()
            if (hosts.isEmpty() || port == null || code.isEmpty()) return null
            return PairingLink(hosts, port, code)
        }

        private const val SCHEME = "kachok://pair?"
        private const val HOST = "host"
        private const val PORT = "port"
        private const val CODE = "code"
    }
}
