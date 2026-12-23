package io.github.youndie.kachok.cli

import io.github.youndie.kachok.cli.serve.Phone
import io.github.youndie.kachok.cli.serve.Serving
import io.github.youndie.kachok.cli.serve.Text
import io.github.youndie.kachok.cli.serve.atFreePort
import io.github.youndie.kachok.control.SingleInstance
import io.github.youndie.kachok.control.remote.RemoteAccess
import io.github.youndie.kachok.control.remote.RemoteQuestion
import io.github.youndie.kachok.wire.Reply
import io.github.youndie.kachok.wire.Request
import io.github.youndie.kachok.wire.Version
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.io.path.copyTo
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** `kachok remote`, by what it prints and what becomes of the phone (B-218). */
class RemoteTest {
    private val root = Files.createTempDirectory("kachok-remote")
    private val config = root.resolve("config")

    @AfterTest
    fun clean() {
        root.toFile().deleteRecursively()
    }

    private class Said(
        val exit: Int,
        val out: String,
        val err: String,
    )

    private fun ask(
        question: RemoteQuestion,
        zone: ZoneId = ZoneOffset.UTC,
    ): Said {
        val out = Text()
        val err = Text()
        val exit = Remote.run(question, out, err, config, isTerminal = false, zone = zone)
        return Said(exit, out.toString(), err.toString())
    }

    private fun Phone.pair(
        code: String,
        name: String,
    ): Reply.Paired {
        val paired = assertIs<Reply.Paired>(ask(Request.Pair(code, name, Version.CURRENT)))
        assertIs<Reply.Welcome>(ask(Request.Hello(paired.deviceId, paired.token, Version.CURRENT)))
        return paired
    }

    @Test
    fun aSecondPhonePairsWithANewCodeAndALostOneIsShutOut() {
        atFreePort(config)
        Serving(config, root).use { serve ->
            assertEquals("kachok: no device is paired with this computer\n", ask(RemoteQuestion.Devices).out)
            serve.phone().use { lost ->
                val first = lost.pair(serve.code, "Pixel 9")
                val shown = ask(RemoteQuestion.Code)
                assertEquals(0, shown.exit, shown.err)
                assertContains(shown.out, Regex("remotes may connect to 127.0.0.1:\\d+\n"))
                assertContains(shown.out, Regex("[█▀▄ ]{29,}\n"))
                assertContains(
                    shown.out,
                    Regex("works once and for 1[12]\\d seconds; kachok remote code shows another\n$"),
                )
                val second = serve.phone().use { it.pair(Serving.codeIn(shown.out), "iPad") }

                val listed = ask(RemoteQuestion.Devices)
                assertEquals(0, listed.exit)
                val day = "\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d"
                val rows = listed.out.trimEnd().lines()
                assertEquals(2, rows.size, listed.out)
                assertContains(rows[0], Regex("^${first.deviceId.take(8)}  Pixel 9, paired $day, connected now$"))
                assertContains(rows[1], Regex("^${second.deviceId.take(8)}  iPad, paired $day, "))

                val revoked = ask(RemoteQuestion.Revoke(rows[0].substringBefore(' ')))
                assertEquals("kachok: Pixel 9 is not let in any more\n", revoked.out)
                assertEquals(0, revoked.exit)
                assertEquals(1008, lost.closedWith(), "it was connected, and is not")
                assertFalse("Pixel" in ask(RemoteQuestion.Devices).out)
            }
        }
    }

    @Test
    fun aDeviceThatIsNotThereIsRefused() {
        atFreePort(config)
        Serving(config, root).use { serve ->
            serve.phone().use { it.pair(serve.code, "Pixel") }
            for (nobody in listOf("zz", "")) {
                val said = ask(RemoteQuestion.Revoke(nobody))
                assertEquals(1, said.exit)
                assertEquals("kachok: no device here has an id that begins with '$nobody'\n", said.err)
            }
            assertContains(ask(RemoteQuestion.Devices).out, "Pixel")
        }
    }

    private fun paired(name: String) {
        val devices = RemoteAccess.devicesIn(config)
        val issued = devices.issue(name, replaces = null)
        assertNotNull(devices.hello(issued.deviceId, issued.token))
        val file = config.resolve("remote/devices/${issued.deviceId}.properties")
        file.writeText(
            file.readText().lines().joinToString("\n") {
                when {
                    it.startsWith("pairedAt") -> it.substringBefore('=') + "=0"
                    it.startsWith("lastConnectedAt") -> it.substringBefore('=') + "=90061000"
                    else -> it
                }
            },
        )
    }

    @Test
    fun whileNothingRunsTheDevicesAreReadAndOneIsRevoked() {
        paired("Pixel")
        val listed = ask(RemoteQuestion.Devices)
        assertEquals(1, listed.exit)
        assertContains(listed.out, "  Pixel, paired 1970-01-01 00:00, last connected 1970-01-02 01:01\n")
        assertContains(ask(RemoteQuestion.Devices, ZoneOffset.ofHours(3)).out, "paired 1970-01-01 03:00")
        val id = listed.out.substringBefore(' ')
        for (question in listOf(RemoteQuestion.Devices, RemoteQuestion.Code)) {
            val said = ask(question)
            assertEquals(1, said.exit)
            assertEquals(
                "kachok: no kachok is running; start its window, or kachok serve --remote, and ask again\n",
                said.err,
            )
        }
        assertEquals(listed.out, ask(RemoteQuestion.Devices).out)
        val revoked = ask(RemoteQuestion.Revoke(id))
        assertEquals("", revoked.err)
        assertEquals("kachok: Pixel is not let in any more\n", revoked.out)
        assertEquals(0, revoked.exit)
        assertEquals("kachok: no device is paired with this computer\n", ask(RemoteQuestion.Devices).out)
        assertFalse(config.resolve("remote/instance.properties").exists(), "nothing is made by asking")
    }

    /** Eight characters are printed, and more where eight name two: what is printed is what `revoke` takes. */
    @Test
    fun idsThatBeginAlikeArePrintedAsFarAsTheyDiffer() {
        paired("Pixel")
        val kept = config.resolve("remote/devices")
        val file = kept.listDirectoryEntries().single()
        val id = file.name.removeSuffix(".properties")
        val twin = id.take(10) + (if (id[10] == '0') '1' else '0') + id.drop(11)
        file.copyTo(kept.resolve("$twin.properties"))
        val printed =
            ask(RemoteQuestion.Devices)
                .out
                .trimEnd()
                .lines()
                .map { it.substringBefore(' ') }
        assertEquals(setOf(id.take(11), twin.take(11)), printed.toSet())
    }

    @Test
    fun aClientThatLetsNoRemotesInSaysWhereTheSwitchIs() {
        paired("Pixel")
        assertNotNull(SingleInstance.claim(config, emptyList())).use {
            for (question in listOf(RemoteQuestion.Devices, RemoteQuestion.Code)) {
                val said = ask(question)
                assertEquals(1, said.exit)
                assertContains(said.err, "lets no remotes in: turn on Remote control in its window")
                assertEquals(question is RemoteQuestion.Devices, "Pixel" in said.out)
            }
            val id = ask(RemoteQuestion.Devices).out.substringBefore(' ')
            assertEquals("kachok: Pixel is not let in any more\n", ask(RemoteQuestion.Revoke(id)).out)
            assertEquals("kachok: no device is paired with this computer\n", ask(RemoteQuestion.Devices).out)
        }
    }

    @Test
    fun theCommandLine() {
        assertIs<RemoteQuestion.Devices>(Arguments.parseRemote(emptyList()))
        assertIs<RemoteQuestion.Code>(Arguments.parseRemote(listOf("code")))
        assertEquals("3f2a", assertIs<RemoteQuestion.Revoke>(Arguments.parseRemote(listOf("revoke", "3f2a"))).id)
        for ((line, why) in mapOf(
            listOf("list") to "remote does not know 'list'",
            listOf("revoke") to "revoke needs a value",
            listOf("code", "3f2a") to "remote takes nothing after that: '3f2a'",
            listOf("revoke", "3f2a", "all") to "remote takes nothing after that: 'all'",
        )) {
            val err = Text()
            assertEquals(2, Cli.run(listOf("remote") + line, Text(), err))
            assertEquals("kachok: $why\n${Arguments.USAGE}\n", err.toString())
        }
    }
}
