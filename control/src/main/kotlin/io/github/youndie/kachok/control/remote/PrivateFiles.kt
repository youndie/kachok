package io.github.youndie.kachok.control.remote

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.PosixFilePermissions
import java.util.Properties

/**
 * Small files that only this user may read.
 *
 * The permissions are given to the file when it is created and not set after: between the two
 * anybody could have opened it. On Windows there are none to give, and the file has those of the
 * user's own configuration directory.
 */
internal object PrivateFiles {
    private val posix = "posix" in FileSystems.getDefault().supportedFileAttributeViews()

    private fun only(permissions: String): Array<FileAttribute<*>> =
        if (posix) {
            arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(permissions)))
        } else {
            emptyArray()
        }

    /** To a neighbour and moved into place, as everything in the configuration directory is. */
    fun store(
        file: Path,
        values: Map<String, String>,
    ) {
        Files.createDirectories(file.parent, *only("rwx------"))
        val temporary = file.resolveSibling("${file.fileName}.new")
        // One that a killed process left behind keeps the permissions it was made with.
        Files.deleteIfExists(temporary)
        Files.createFile(temporary, *only("rw-------"))
        Files.newOutputStream(temporary).use { out ->
            Properties().apply { putAll(values) }.store(out, null)
        }
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun load(file: Path): Properties = Properties().apply { Files.newInputStream(file).use { load(it) } }
}

internal fun sayOnStandardError(what: String) {
    System.err.println("kachok: $what")
}
