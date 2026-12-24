package io.github.youndie.kachok.cli.serve

import io.github.youndie.kachok.control.remote.RemoteAccess
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal fun serveOptions(
    downloads: Path,
    remote: Boolean = true,
) = ServeOptions(downloads, port = 0, peerPort = 0, dht = false, allowedOrigins = emptySet(), remote = remote)

/** Below what the systems hand out themselves: one of theirs may be somebody else's when it is opened again. */
internal fun freePort(): Int =
    generateSequence { Random.nextInt(20_000, 32_000) }.first { port ->
        runCatching { ServerSocket(port).close() }.isSuccess
    }

/** This computer's identity as an earlier run would have left it, at [port]. */
internal fun atPort(
    config: Path,
    port: Int = freePort(),
) {
    val file = Files.createDirectories(config.resolve("remote")).resolve("instance.properties")
    Files.writeString(file, "instanceId=${"0f".repeat(16)}\nport=$port\n")
}

/** `kachok serve` in this process, up when this returns, at the address of this computer alone. */
internal class Serving(
    private val config: Path,
    downloads: Path,
    remote: Boolean = true,
) : AutoCloseable {
    val out = Text()
    val err = Text()

    @Volatile
    var exit: Int? = null
        private set
    private val command =
        thread {
            try {
                val options = serveOptions(downloads, remote)
                exit = Serve.run(options, out, err, config, isTerminal = false) { listOf("127.0.0.1") }
            } catch (stopped: InterruptedException) {
                // As a signal would.
            }
        }

    init {
        await(if (remote) "works once" else "no --origin given")
    }

    fun await(
        printed: String,
        where: Text = out,
    ) {
        val deadline = System.nanoTime() + 30_000_000_000
        while (printed !in where.toString()) {
            assertTrue(System.nanoTime() < deadline, "'$printed' was never printed. out: $out err: $err")
            Thread.sleep(20)
        }
    }

    val code: String get() = codeIn(out.toString())

    fun page() = Phone("127.0.0.1", Regex("ws://127.0.0.1:(\\d+)").find(out.toString())!!.groupValues[1].toInt())

    fun phone() = Phone("127.0.0.1", RemoteAccess(config).identity.port)

    fun join() {
        command.join(20_000)
        assertFalse(command.isAlive, "it did not end. out: $out err: $err")
    }

    override fun close() {
        command.interrupt()
        join()
    }

    companion object {
        /** The code a person would type, without its dash. */
        fun codeIn(printed: String): String {
            val (first, second) = Regex("the code (\\S{4})-(\\S{4})").find(printed)!!.destructured
            return first + second
        }
    }
}
