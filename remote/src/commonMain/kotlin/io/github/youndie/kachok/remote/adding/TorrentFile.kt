package io.github.youndie.kachok.remote.adding

import io.github.youndie.kachok.wire.Request

/** A file somebody chose, whatever is in it: the computer says whether it is a torrent. */
public class TorrentFile(
    public val name: String,
    /** Null when it could not be read. Of a file over [Request.AddTorrent.MAX_BYTES], one byte more than that is enough. */
    internal val bytes: ByteArray?,
    /** Where the file's own keeper said it. */
    size: Long? = null,
) {
    public val size: Long? = size ?: bytes?.size?.toLong()

    /** Why it cannot be sent, in the app's own words. */
    internal val wrong: String? =
        when {
            bytes == null -> "The file cannot be read."
            bytes.size > Request.AddTorrent.MAX_BYTES -> "The file is too large."
            else -> null
        }
}

/** Where a person chooses one. What was chosen comes to `RemoteModel.choose`, perhaps in another run of the app. */
public fun interface FilePicker {
    public fun open()
}
