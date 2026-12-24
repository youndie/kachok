package io.github.youndie.kachok.remote.adding

internal const val MAGNET: String = "magnet:?"

/**
 * The hash a magnet link is about, as the list writes it, or null when there is none to read. The computer reads the link
 * again and has the last word: this only keeps what is no link from being sent, by the same rules (`MagnetParser`).
 */
internal fun infoHashOf(link: String): String? {
    if (!link.startsWith(MAGNET)) return null
    return link
        .removePrefix(MAGNET)
        .split('&')
        .firstNotNullOfOrNull { TOPIC.matchEntire(it.replace("%3A", ":", ignoreCase = true)) }
        ?.let { hex(it.groupValues[1]) }
}

/** What is wrong with it, in the app's own words; null when it can be sent. */
internal fun whatIsWrongWith(link: String): String? =
    when {
        infoHashOf(link) != null -> null
        link.startsWith(MAGNET) -> "This magnet link has no info hash in it."
        else -> "This is not a magnet link. One begins with $MAGNET"
    }

private val TOPIC = Regex("xt=urn:btih:([0-9a-fA-F]{40}|[a-zA-Z2-7]{32})")

/** The other spelling in circulation is base32: thirty-two characters of five bits. */
private fun hex(hash: String): String =
    if (hash.length == 40) {
        hash.lowercase()
    } else {
        hash
            .uppercase()
            .map { BASE32.indexOf(it).toString(2).padStart(5, '0') }
            .joinToString("")
            .chunked(4)
            .joinToString("") { it.toInt(2).toString(16) }
    }

private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
