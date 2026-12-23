package io.github.youndie.kachok.control.remote

import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class RemoteIdentityTest {
    private val root = Files.createTempDirectory("kachok-identity")
    private val file = root.resolve("remote").resolve("instance.properties")
    private val said = mutableListOf<String>()

    @AfterTest
    fun clean() {
        root.toFile().deleteRecursively()
    }

    private fun identity() = RemoteIdentity.of(file, report = { said += it })

    @Test
    fun theIdAndThePortAreMadeOnce() {
        val first = identity()
        assertEquals(32, first.instanceId.length)
        assertEquals(6890, first.port)
        val second = identity()
        assertEquals(first.instanceId, second.instanceId)
        assertEquals(first.port, second.port)
        assertEquals(emptyList(), said)
    }

    /** The port is kept and not only the default, so a later default moves nobody's phone. */
    @Test
    fun theKeptPortIsUsed() {
        val id = identity().instanceId
        file.writeText(file.readText().replace("6890", "65535"))
        assertEquals(65_535, identity().port)
        assertEquals(id, identity().instanceId)
        file.writeText(file.readText().replace("65535", "1"))
        assertEquals(1, identity().port)
    }

    @Test
    fun oneThatIsNotWholeIsReplacedAndSaid() {
        val whole = identity().let { file.readText() }
        val id = identity().instanceId
        listOf(
            whole.replace("6890", "0") to "it is not whole",
            whole.replace("6890", "65536") to "it is not whole",
            whole.replace("6890", "") to "it is not whole",
            whole.replace(id, id.drop(1)) to "it is not whole",
            "instanceId=\\uZZZZ" to "",
            "" to "it is not whole",
        ).forEach { (broken, problem) ->
            said.clear()
            file.writeText(broken)
            val made = identity()
            assertNotEquals(id, made.instanceId)
            assertEquals(6890, made.port)
            assertContains(said.single(), "know this client as another one")
            assertContains(said.single(), "cannot be used: $problem")
            assertEquals(made.instanceId, identity().instanceId, "the new one is kept")
        }
    }

    @Test
    fun oneThatCannotBeKeptLastsThisRunAndSaysSo() {
        root.resolve("remote").writeText("a file where the directory goes")
        assertEquals(32, identity().instanceId.length)
        assertContains(said.single(), "cannot keep")
    }
}
