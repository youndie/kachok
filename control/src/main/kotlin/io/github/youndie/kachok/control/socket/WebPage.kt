package io.github.youndie.kachok.control.socket

import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isRegularFile
import kotlin.io.path.relativeTo

/**
 * The files of a page, for a browser that asks a [WebSocketServer] for them
 * ([B-252](../../../../../../../../../../docs/backlog/B-252-the-listener-serves-a-page.md)).
 *
 * **What can be asked for is what was there when it was opened**, by name: a path is looked up and never followed, so
 * there is none that leads out of the directory. A file `x.gz` is not one of them; it is how `x` is sent to a browser
 * that takes it.
 */
public class WebPage private constructor(
    private val files: Map<String, Entry>,
) {
    private class Entry(
        val file: Path,
        val packed: Path?,
    ) {
        val type = TYPES[file.extension] ?: "application/octet-stream"
        val tag by lazy { tagOf(file) }
    }

    /** Answers the request [head], whole or not at all. */
    internal fun answer(
        head: RequestHead,
        output: OutputStream,
    ) {
        val host = head.headers["host"].orEmpty()
        val entry = files[head.path]
        val isWhole = head.method == "GET"
        when {
            !isAddress(host) -> {
                say(output, "421 Misdirected Request", "Open this page at the address kachok shows, not at a name.")
            }

            !isWhole && head.method != "HEAD" -> {
                say(output, "405 Method Not Allowed", "This page is only read.", "Allow: GET, HEAD")
            }

            entry == null -> {
                say(output, "404 Not Found", "There is no such file here.")
            }

            else -> {
                send(entry, head, host, isWhole, output)
            }
        }
    }

    private fun send(
        entry: Entry,
        head: RequestHead,
        host: String,
        isWhole: Boolean,
        output: OutputStream,
    ) {
        val packed = entry.packed?.takeIf { "gzip" in head.headers["accept-encoding"].orEmpty() }
        val file = packed ?: entry.file
        val tag = "\"${entry.tag}${if (packed != null) "-gz" else ""}\""
        val about =
            listOf("ETag: $tag", "Cache-Control: no-cache", "Vary: Accept-Encoding") + PROTECTION + policy(host)
        if (tag in head.headers["if-none-match"].orEmpty()) {
            return output.head("304 Not Modified", about)
        }
        // Opened first: once the head is out, there is no way to say that the file is gone.
        Files.newInputStream(file).use { content ->
            val encoding = if (packed != null) listOf("Content-Encoding: gzip") else emptyList()
            val body = listOf("Content-Type: ${entry.type}", "Content-Length: ${Files.size(file)}") + encoding
            output.head("200 OK", body + about)
            if (isWhole) content.transferTo(output)
        }
        output.flush()
    }

    public companion object {
        private const val INDEX = "index.html"

        /** The page in [directory], or null when there is none: a build without one has no `index.html`. */
        public fun at(directory: Path): WebPage? {
            if (!directory.resolve(INDEX).isRegularFile()) return null
            val names =
                Files.walk(directory).use { all ->
                    all.filter { it.isRegularFile() }.toList().associateBy {
                        it.relativeTo(directory).invariantSeparatorsPathString
                    }
                }
            val files =
                names
                    .filterKeys { !it.endsWith(PACKED) }
                    .map { (name, file) -> "/$name" to Entry(file, names[name + PACKED]) }
                    .toMap()
            return WebPage(files + ("/" to files.getValue("/$INDEX")))
        }

        /**
         * Whether [host], as a browser says it, is an IPv4 address or this computer itself. A name is neither: whoever
         * owns one can point it here, and a page of theirs would then be of the same origin as this one.
         */
        internal fun isAddress(host: String): Boolean {
            val name = host.substringBefore(':')
            val port = host.substringAfter(':', missingDelimiterValue = "0")
            if (port.toIntOrNull() !in PORTS) return false
            return name == "localhost" || name.split('.').let { it.size == 4 && it.all(::isByte) }
        }

        private fun isByte(text: String) =
            text.length <= 3 && text.all { it in '0'..'9' } && text.toIntOrNull() in 0..255

        /** A whole answer that is a sentence. */
        internal fun say(
            output: OutputStream,
            status: String,
            sentence: String,
            vararg more: String,
        ) {
            val body = "$sentence\n".encodeToByteArray()
            output
                .head(status, listOf("Content-Type: text/plain; charset=utf-8", "Content-Length: ${body.size}", *more))
            output.write(body)
            output.flush()
        }

        private fun OutputStream.head(
            status: String,
            lines: List<String>,
        ) {
            val head = listOf("HTTP/1.1 $status") + lines + "Connection: close"
            write(head.joinToString("\r\n", postfix = "\r\n\r\n").encodeToByteArray())
            flush()
        }

        private fun tagOf(file: Path): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            Files.newInputStream(file).use { content ->
                while (true) {
                    val read = content.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().copyOf(16).toHexString()
        }

        /**
         * Its own files and its own socket, and no other site's frame around it. The socket is named: not every
         * browser takes `'self'` for one. Compose writes its styles into the page.
         */
        private fun policy(host: String) =
            "Content-Security-Policy: default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; " +
                "style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self'; " +
                "connect-src 'self' ws://$host; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"

        private val PROTECTION =
            listOf("X-Content-Type-Options: nosniff", "X-Frame-Options: DENY", "Referrer-Policy: no-referrer")
        private const val PACKED = ".gz"
        private val PORTS = 0..65_535
        private val TYPES =
            mapOf(
                "html" to "text/html; charset=utf-8",
                "js" to "text/javascript; charset=utf-8",
                "mjs" to "text/javascript; charset=utf-8",
                "css" to "text/css; charset=utf-8",
                "json" to "application/json",
                "wasm" to "application/wasm",
                "ttf" to "font/ttf",
                "svg" to "image/svg+xml",
                "png" to "image/png",
                "ico" to "image/x-icon",
            )
    }
}

/** What a client asked for before there was a WebSocket, or instead of one. */
internal class RequestHead(
    line: String,
    /** By name in lower case: a browser's `Sec-WebSocket-Key` and a test's `sec-websocket-key` are one. */
    val headers: Map<String, String>,
) {
    val method: String = line.substringBefore(' ')
    val path: String = line.substringAfter(' ').substringBefore(' ').substringBefore('?')
}
