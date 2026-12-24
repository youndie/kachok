package io.github.youndie.kachok.remote.adding

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import io.github.youndie.kachok.wire.MagnetCheck
import io.github.youndie.kachok.wire.Request
import kotlin.io.encoding.Base64

/** How every link begins: the field says so while it is empty. */
internal const val MAGNET: String = "magnet:?"

/**
 * The page where a torrent is added: a link or a file, and never both. [link] is what the field is drawn from and what is
 * typed into, so it is one object for as long as the page is open; the rest is as of [read], the text this was made of.
 */
public class Adding internal constructor(
    public val link: TextFieldState = TextFieldState(),
    public val file: TorrentFile? = null,
    private val read: String = link.text.toString(),
    /** The person has finished with the field, so what is wrong with it can be said. */
    internal val isJudged: Boolean = false,
    /** What was last asked for, while what it was made of is still here. */
    internal val sent: Request? = null,
) {
    /** After every change of the field. A link takes the place of a file, and what was asked for before is another thing. */
    internal fun typed(): Adding {
        val text = link.text.toString()
        if (text == read) return this
        val isPasted = text.length - read.length > 1 && !MAGNET.startsWith(text)
        return Adding(
            link,
            file.takeIf { text.isBlank() },
            text,
            isJudged = (isJudged || isPasted) && isWrong(text),
        )
    }

    internal fun left(): Adding = Adding(link, file, read, isJudged = isWrong(read), sent)

    /** Null takes it back. */
    internal fun chose(file: TorrentFile?): Adding {
        if (file != null) link.clearText()
        return Adding(link, file)
    }

    internal fun sent(request: Request): Adding = Adding(link, file, read, isJudged, request)

    /** What *Add* asks for; null while there is nothing that could be asked for. */
    internal fun request(): Request? {
        val text = link.text.trim().toString()
        val bytes = file?.takeIf { it.wrong == null }?.bytes
        return when {
            bytes != null -> Request.AddTorrent(Base64.encode(bytes))
            MagnetCheck.of(text) is MagnetCheck.Usable -> Request.AddMagnet(text)
            else -> null
        }
    }

    private fun isWrong(text: String) = text.isNotBlank() && MagnetCheck.of(text.trim()) is MagnetCheck.Unusable
}
