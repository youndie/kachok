package io.github.youndie.kachok.remote.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which texts are left to the system, and where what it drew of them goes. */
@OptIn(ExperimentalTestApi::class)
class WordsTest {
    private val asked = mutableListOf<Pair<String, ForeignWords.Face>>()

    /** Lines of 10, red, in a bleed of 3 that is blue. */
    private var lines by mutableStateOf(1)

    private fun system(isRightToLeft: Boolean = false) =
        ForeignWords { text, _, face, _, _ ->
            asked += text to face
            val image = ImageBitmap(20 + 6, 10 * lines + 6)
            val canvas = Canvas(image)
            canvas.drawRect(0f, 0f, 26f, 10f * lines + 6, Paint().apply { color = Color.Blue })
            canvas.drawRect(3f, 3f, 23f, 10f * lines + 3, Paint().apply { color = Color.Red })
            ForeignWords.Picture(image, 3, isRightToLeft)
        }

    @Test
    fun onlyWhatTheFacesHaveNoLettersForIsLeftToTheSystem(): Unit =
        runComposeUiTest {
            val own =
                listOf("The Й: лекции 2026", "café “q” – №5 € …", "Tiếng Việt", "Łódź & Çeşme", "и\u0306", "a\nb", "")
            val foreign = listOf("日本語", "한국어", "中文 [1080p]", "שלום", "مرحبا", "😀", "ไทย", "हिन्दी", "Ελλάδα")
            setContent {
                RemoteTheme {
                    CompositionLocalProvider(LocalForeignWords provides system()) {
                        Column { for (text in own + foreign) Words(text, style = LocalRemoteType.current.body) }
                    }
                }
            }
            assertEquals(foreign, asked.map { it.first }.distinct())
            for (text in foreign) onNodeWithText(text).assertExists()
        }

    @Test
    fun theSystemIsToldTheFace(): Unit =
        runComposeUiTest {
            setContent {
                RemoteTheme {
                    CompositionLocalProvider(LocalForeignWords provides system()) {
                        val type = LocalRemoteType.current
                        Column {
                            for (style in listOf(type.title, type.figure, type.headline)) Words("語", style = style)
                        }
                    }
                }
            }
            assertEquals(
                listOf(ForeignWords.Face.SANS, ForeignWords.Face.MONO, ForeignWords.Face.SERIF),
                asked.map { it.second }.distinct(),
            )
        }

    /** The lines are where a text would have them, and what is around them takes no place. */
    @Test
    fun whatWasDrawnStandsWhereTheTextWould() {
        assertEquals((0..19).toList(), columnsOf(isRightToLeft = false))
        assertEquals((40..59).toList(), columnsOf(isRightToLeft = true))
    }

    /** Where in a box of 60 the lines are, in its first row of pixels and in its last. */
    private fun columnsOf(isRightToLeft: Boolean): List<Int> {
        var columns = emptyList<Int>()
        runComposeUiTest {
            setContent {
                RemoteTheme {
                    CompositionLocalProvider(LocalForeignWords provides system(isRightToLeft)) {
                        Box(Modifier.testTag("box").background(Color.White)) {
                            Words("語", Modifier.width(60.dp), LocalRemoteType.current.body)
                        }
                    }
                }
            }
            onNodeWithTag("box").assertHeightIsEqualTo(10.dp)
            val pixels = onNodeWithTag("box").captureToImage().toPixelMap()
            val rows =
                listOf(0, pixels.height - 1).map { y -> (0..<pixels.width).filter { pixels[it, y] == Color.Red } }
            assertEquals(rows.first(), rows.last())
            columns = rows.first()
            // It is asked again when what it read has changed.
            lines = 2
            waitForIdle()
            onNodeWithTag("box").assertHeightIsEqualTo(20.dp)
            lines = 1
        }
        return columns
    }
}
