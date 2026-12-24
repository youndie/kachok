package io.github.youndie.kachok.control

import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * [temporary] renamed over [file], waiting out whoever is reading the old one (B-192, B-237).
 *
 * On Windows a file that any other handle has open cannot be renamed over: `Files.move` throws
 * `AccessDeniedException`, even though every reader opens it sharing deletion. The readers are other launches,
 * agents, a phone's request that looks a torrent up, and whatever else on the machine opens a file that was just
 * written; each holds it for the length of one read. Taking the first refusal as final lost what was being written:
 * a client came up with no lock, and a torrent that was resumed was paused after a restart.
 *
 * A refusal that outlasts a second is not a reader, and is thrown as it is.
 */
public fun replaceFile(
    temporary: Path,
    file: Path,
): Unit =
    waitingOutReaders {
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

/** Apart from the move: only Windows refuses one. */
internal fun waitingOutReaders(
    waitMillis: Long = REPLACE_WAIT_MILLIS,
    move: () -> Unit,
) {
    val deadline = System.nanoTime() + waitMillis * NANOS_PER_MILLI
    while (true) {
        try {
            move()
            return
        } catch (held: AccessDeniedException) {
            if (System.nanoTime() >= deadline) throw held
            Thread.sleep(REPLACE_POLL_MILLIS)
        }
    }
}

private const val NANOS_PER_MILLI = 1_000_000L

/** How long a reader may keep the file. An assumption about how long a read takes, not a measurement (B-192). */
private const val REPLACE_WAIT_MILLIS = 1_000L
private const val REPLACE_POLL_MILLIS = 10L
