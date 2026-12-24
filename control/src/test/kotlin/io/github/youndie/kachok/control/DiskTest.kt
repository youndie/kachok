package io.github.youndie.kachok.control

import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the JDK leaves out of a message is what somebody would have to know. */
class DiskTest {
    @Test
    fun aFailureOfTheDiskSaysWhichFileAndWhy() {
        assertEquals(
            listOf("/a: No space left on device", "/a: access denied", "/a is in the way", "/a is not there"),
            listOf(
                FileSystemException("/a", null, "No space left on device"),
                AccessDeniedException("/a"),
                FileAlreadyExistsException("/a"),
                NoSuchFileException("/a"),
            ).map { it.inWords() },
        )
    }

    @Test
    fun theSystemsOwnReasonGoesBeforeOurs() {
        assertEquals(
            "/a: Operation not permitted",
            AccessDeniedException("/a", null, "Operation not permitted").inWords(),
        )
    }

    /** For a sentence that has the file in it already. One nobody explains has nothing after it. */
    @Test
    fun theReasonAloneDoesNotNameTheFileAgain() {
        assertEquals(
            listOf("No space left on device", "access denied", "it is a folder, and not empty", null, "gone"),
            listOf(
                FileSystemException("/a", null, "No space left on device"),
                AccessDeniedException("/a"),
                DirectoryNotEmptyException("/a"),
                FileSystemException("/a"),
                IOException("gone"),
            ).map { it.why() },
        )
    }

    @Test
    fun oneWithoutAReasonSaysWhatItHas() {
        assertEquals("/a", FileSystemException("/a").inWords())
        assertEquals("/a (Permission denied)", IOException("/a (Permission denied)").inWords())
        assertEquals("java.io.IOException", IOException().inWords())
    }
}
