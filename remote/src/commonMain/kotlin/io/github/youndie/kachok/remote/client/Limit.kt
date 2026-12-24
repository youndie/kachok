package io.github.youndie.kachok.remote.client

import io.github.youndie.kachok.remote.list.Figures
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Snapshot

/** One of the computer's limits, over all its torrents together. Zero is no limit, here and in the contract. */
public enum class Limit(
    internal val title: String,
    /** What it is typed in, as in the window, so that whatever the window can set can be shown. Empty for a count. */
    internal val unit: String,
) {
    DOWNLOAD("Download limit", "KiB/s"),
    UPLOAD("Upload limit", "KiB/s"),
    ACTIVE("Active downloads", ""),
    ;

    internal val isRate: Boolean get() = unit.isNotEmpty()

    /** In what the computer counts in. */
    internal fun of(snapshot: Snapshot): Long =
        when (this) {
            DOWNLOAD -> snapshot.downloadLimitBytesPerSecond
            UPLOAD -> snapshot.uploadLimitBytesPerSecond
            ACTIVE -> snapshot.maxActiveDownloads.toLong()
        }

    /** What the field begins with. */
    internal fun typed(value: Long): String = if (value == 0L) "" else "${if (isRate) value / KIB else value}"

    /** Null for what is no number. The field takes digits only, and no more of them than an `Int` has room for. */
    internal fun read(typed: CharSequence): Long? = "$typed".toLongOrNull()?.let { if (isRate) it * KIB else it }

    /** In the unit that suits it; zero is said in words. */
    internal fun inWords(value: Long): String =
        when {
            value == 0L -> NONE
            isRate -> Figures.rate(value)
            else -> "$value"
        }

    internal fun request(value: Long): Request.SetLimits =
        when (this) {
            DOWNLOAD -> Request.SetLimits(downloadBytesPerSecond = value)
            UPLOAD -> Request.SetLimits(uploadBytesPerSecond = value)
            ACTIVE -> Request.SetLimits(maxActiveDownloads = value.toInt())
        }

    internal companion object {
        const val NONE = "No limit"

        /** Nine nines are less than an `Int` can be. */
        const val MOST_DIGITS = 9
        private const val KIB = 1024
    }
}
