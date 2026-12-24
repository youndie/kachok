package io.github.youndie.kachok.control

import io.github.youndie.kachok.engine.metainfo.Metainfo
import io.github.youndie.kachok.engine.runtime.RuntimeOptions
import io.github.youndie.kachok.engine.runtime.TorrentRuntime
import io.github.youndie.kachok.engine.runtime.TorrentSet
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/**
 * [TorrentSet.add], whose failure is a sentence when it is the disk's: which torrent, which folder and why
 * ([B-241](../../../../../../../../../docs/backlog/B-241-an-add-that-the-disk-refuses-is-not-answered.md)).
 *
 * @throws IllegalArgumentException when the set refuses it.
 * @throws IOException when the disk does. What it had made of the torrent is gone again.
 */
public fun TorrentSet.addOrSayWhy(
    metainfo: Metainfo,
    options: RuntimeOptions,
): TorrentRuntime =
    try {
        add(metainfo, options)
    } catch (failed: IOException) {
        throw IOException("${metainfo.name} cannot be saved in ${options.directory}: ${failed.inWords()}", failed)
    }

/**
 * For a torrent of the list, before it is opened again: with its disk not there it waits like one that cannot be
 * opened ([B-250](../../../../../../../../../docs/backlog/B-250-a-disk-that-is-not-mounted-is-downloaded-to-again.md)).
 *
 * Not in [addOrSayWhy]: somebody who adds a torrent wants it downloaded, whatever was here before.
 *
 * @throws IOException when it was open in [directory] and has none of its files there.
 */
public fun TorrentSet.expectItsFiles(
    metainfo: Metainfo,
    directory: Path,
) {
    if (!hasLostItsFiles(metainfo, directory)) return
    throw IOException(
        "none of its files is in $directory. If its disk is connected, remove the torrent and add it anew to download it",
    )
}

/**
 * What the disk said, for somebody to read.
 *
 * The message of a [FileSystemException] is the path, and for the commonest of them nothing else: why is in its class.
 */
internal fun IOException.inWords(): String =
    when {
        this !is FileSystemException -> message
        why() != null -> "$file: ${why()}"
        this is FileAlreadyExistsException -> "$file is in the way"
        this is NoSuchFileException -> "$file is not there"
        else -> message
    } ?: toString()

/** The reason alone, for a sentence that has named the file already (B-245). Null when there is none to give. */
internal fun IOException.why(): String? =
    when {
        this !is FileSystemException -> message
        reason != null -> reason
        this is AccessDeniedException -> "access denied"
        this is DirectoryNotEmptyException -> "it is a folder, and not empty"
        else -> null
    }
