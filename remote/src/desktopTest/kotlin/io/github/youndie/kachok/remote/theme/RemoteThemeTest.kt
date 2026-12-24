package io.github.youndie.kachok.remote.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The phone says the design's colours again, so somebody has to notice when the design changes. */
class RemoteThemeTest {
    @Test
    fun theColoursAreTheOnesTheDesignDocumentNames() {
        val theirs =
            File("../docs/design/design-tokens.md")
                .readLines()
                .mapNotNull { ROLE.matchEntire(it)?.destructured }
                .associate { (role, hex) -> role to hex }
        assertEquals(theirs, ours.mapValues { "%06X".format(it.value.toArgb() and 0xFFFFFF) })
    }

    /** Archivo has no Cyrillic. What stands between two words of it is Archivo's. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aNameInCyrillicIsInTheFaceThatHasIt(): Unit =
        runComposeUiTest {
            lateinit var name: AnnotatedString
            var cyrillic: FontFamily? = null
            setContent {
                RemoteTheme {
                    name = inBothScripts("The Й: лекции 2026")
                    cyrillic = LocalRemoteType.current.cyrillic
                }
            }
            waitForIdle()
            assertEquals("The Й: лекции 2026", name.text)
            assertEquals(listOf("Й", "лекции"), name.spanStyles.map { name.text.substring(it.start, it.end) })
            assertEquals(listOf(cyrillic, cyrillic), name.spanStyles.map { it.item.fontFamily })
        }

    /** JetBrains Mono redraws :// with its alternates. Without them it is the three characters, one beside the other. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun anAddressIsDrawnCharacterByCharacter(): Unit =
        runComposeUiTest {
            setContent {
                RemoteTheme {
                    // At this size a character is twelve pixels wide.
                    val style = LocalRemoteType.current.figure.copy(fontSize = 20.sp)
                    Column {
                        BasicText("://", Modifier.testTag("together"), style)
                        Row(Modifier.testTag("apart")) {
                            for (character in "://") BasicText("$character", style = style)
                        }
                        BasicText("://", Modifier.testTag("redrawn"), style.copy(fontFeatureSettings = null))
                    }
                }
            }

            fun picture(tag: String) =
                onNodeWithTag(tag)
                    .captureToImage()
                    .toPixelMap()
                    .buffer
                    .toList()
            assertEquals(picture("apart"), picture("together"))
            assertNotEquals(picture("apart"), picture("redrawn"), "the face has nothing to turn off")
        }

    private val ours: Map<String, Color> =
        mapOf(
            "primary" to RemoteColours.primary,
            "primaryContainer" to RemoteColours.primaryContainer,
            "secondary" to RemoteColours.secondary,
            "tertiary" to RemoteColours.tertiary,
            "warning" to Warning,
            "error" to RemoteColours.error,
            "surface" to RemoteColours.surface,
            "onSurface" to RemoteColours.onSurface,
        )

    private companion object {
        val ROLE = Regex("""\| \**`(\w+)`\** \| `#([0-9A-F]{6})` \|""")
    }
}
