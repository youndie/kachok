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

    /**
     * The same as the address of the page that this computer serves ([B-253](../../../../../../../../../../docs/backlog/B-253-the-remote-is-built-for-a-browser.md)):
     * `http://192.168.0.20:6890/#code=K7Q2M4XD&host=10.0.0.7`. A browser opens it and the app reads it. The code is after
     * the `#`, which a browser sends to nobody.
     */
    public val page: String
        get() = "$PAGE${hosts.first()}:$port/#$CODE=$code${hosts.drop(1).joinToString("") { "&$HOST=$it" }}"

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
            if (text.startsWith(PAGE)) return ofPage(text)
            if (!text.startsWith(SCHEME)) return null
            val said = saidIn(text.removePrefix(SCHEME))
            return of(said, hostsIn(said), said.firstOrNull { it.first == PORT }?.second)
        }

        private fun ofPage(text: String): PairingLink? {
            val server = text.removePrefix(PAGE).substringBefore('#').removeSuffix("/")
            val said = saidIn(text.substringAfter('#', missingDelimiterValue = ""))
            // A browser leaves out the port that every page has.
            val port = server.substringAfter(':', missingDelimiterValue = "80")
            return of(said, listOf(server.substringBefore(':')).filter { it.isNotEmpty() } + hostsIn(said), port)
        }

        private fun saidIn(query: String): List<Pair<String, String>> =
            query.split('&').map { it.substringBefore('=') to it.substringAfter('=', missingDelimiterValue = "") }

        private fun hostsIn(said: List<Pair<String, String>>) =
            said.filter { it.first == HOST && it.second.isNotEmpty() }.map { it.second }

        private fun of(
            said: List<Pair<String, String>>,
            hosts: List<String>,
            portSaid: String?,
        ): PairingLink? {
            val port = portSaid?.toIntOrNull()?.takeIf { it in PORTS }
            val code = said.firstOrNull { it.first == CODE }?.second.orEmpty()
            if (hosts.isEmpty() || port == null || code.isEmpty()) return null
            return PairingLink(hosts, port, code)
        }

        private const val SCHEME = "kachok://pair?"
        private const val PAGE = "http://"
        private const val HOST = "host"
        private const val PORT = "port"
        private const val CODE = "code"
    }
}
