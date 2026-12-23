package io.github.youndie.kachok.remote.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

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
