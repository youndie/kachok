package io.github.youndie.kachok.wire

/**
 * What a client can say about a magnet link before it sends it
 * ([B-232](../../../../../../../../docs/backlog/B-232-what-the-phone-knows-and-says.md)).
 *
 * The backend has the last word, and it is the engine's `MagnetParser`. This is the same question answered on the
 * side that has no engine: `wire/src/tables/resources/magnets.tsv` goes through both, so that what is refused here is
 * refused there and the hash is the same.
 */
public sealed interface MagnetCheck {
    public class Usable(
        /** As [TorrentState.infoHash]. */
        public val infoHash: String,
    ) : MagnetCheck

    /** [why] is for the person who pasted it. */
    public class Unusable(
        public val why: String,
    ) : MagnetCheck

    public companion object {
        private const val SCHEME = "magnet:?"
        private const val URN = "urn:btih:"
        private const val HEX_LENGTH = 40
        private const val BASE32_LENGTH = 32
        private const val BASE32 = "abcdefghijklmnopqrstuvwxyz234567"

        public fun of(link: String): MagnetCheck {
            if (!link.startsWith(SCHEME)) return Unusable("This is not a magnet link. One begins with $SCHEME")
            // Every value is read, the ones nobody uses too: the engine refuses a link with a broken escape anywhere.
            val values =
                link.removePrefix(SCHEME).split('&').filter { it.indexOf('=') > 0 }.map {
                    val value = unescaped(it.substringAfter('=')) ?: return Unusable("The link is damaged: \"$it\"")
                    it.substringBefore('=') to value
                }
            val hash =
                values.firstOrNull { (key, value) -> key == "xt" && value.startsWith(URN) }?.second?.removePrefix(URN)
                    ?: return Unusable("The link does not say which torrent it is of. It has no $URN in it.")
            return hashOf(hash)?.let(::Usable)
                ?: Unusable("The link is damaged: its hash has ${hash.length} characters, or one that no hash has.")
        }

        /** Forty lowercase hexadecimal characters, whichever of the two spellings [text] is in. */
        private fun hashOf(text: String): String? {
            val lower = text.lowercase()
            return when (text.length) {
                HEX_LENGTH -> lower.takeIf { it.all { digit -> digit.isHex() } }
                BASE32_LENGTH -> hexOfBase32(lower)
                else -> null
            }
        }

        /** Thirty-two characters of five bits are forty of four. */
        private fun hexOfBase32(text: String): String? {
            val bits =
                text.map { character ->
                    val value = BASE32.indexOf(character)
                    if (value < 0) return null
                    value.toString(radix = 2).padStart(length = 5, padChar = '0')
                }
            return bits.joinToString("").chunked(4).joinToString("") { it.toInt(radix = 2).toString(radix = 16) }
        }

        /** `%XX` and nothing else, as the engine reads it; null when what follows a `%` is no number. */
        private fun unescaped(text: String): String? {
            if ('%' !in text) return text
            val bytes = mutableListOf<Byte>()
            var index = 0
            while (index < text.length) {
                if (text[index] == '%' && index + 2 < text.length) {
                    val digits = text.substring(index + 1, index + 3)
                    if (!digits.all { it.isHex() }) return null
                    bytes += digits.toInt(radix = 16).toByte()
                    index += 3
                } else {
                    bytes += text[index].code.toByte()
                    index++
                }
            }
            return bytes.toByteArray().decodeToString()
        }

        private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
    }
}
