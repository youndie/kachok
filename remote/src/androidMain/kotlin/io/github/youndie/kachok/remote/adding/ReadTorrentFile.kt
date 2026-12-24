package io.github.youndie.kachok.remote.adding

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import io.github.youndie.kachok.wire.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** The file another app handed over. It is read at once: the right to read it may not outlive that app. */
public suspend fun ContentResolver.readTorrentFile(uri: Uri): TorrentFile =
    withContext(Dispatchers.IO) {
        val (name, size) = nameAndSize(uri)
        TorrentFile(name ?: uri.lastPathSegment ?: "a file without a name", bytes(uri), size)
    }

private fun ContentResolver.bytes(uri: Uri): ByteArray? =
    try {
        openInputStream(uri)?.use { it.upTo(Request.AddTorrent.MAX_BYTES + 1) }
    } catch (unreadable: IOException) {
        unread(unreadable)
    } catch (notAllowed: SecurityException) {
        unread(notAllowed)
    }

/** What the app that keeps it says. Any app can be that, so whatever goes wrong there is only a file without a name. */
private fun ContentResolver.nameAndSize(uri: Uri): Pair<String?, Long?> =
    try {
        query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) to (if (it.isNull(1)) null else it.getLong(1)) else null
        }
    } catch (unknown: RuntimeException) {
        Log.w(TAG, "the file's name cannot be read", unknown)
        null
    } ?: (null to null)

private fun InputStream.upTo(most: Int): ByteArray {
    val read = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (read.size() < most) {
        val count = read(buffer, 0, minOf(buffer.size, most - read.size()))
        if (count < 0) break
        read.write(buffer, 0, count)
    }
    return read.toByteArray()
}

private fun unread(problem: Exception): ByteArray? {
    Log.w(TAG, "the file cannot be read", problem)
    return null
}

private const val TAG = "kachok"
