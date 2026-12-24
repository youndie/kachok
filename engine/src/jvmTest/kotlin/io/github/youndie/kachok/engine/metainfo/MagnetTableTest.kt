package io.github.youndie.kachok.engine.metainfo

import io.github.youndie.kachok.engine.hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The links `:wire` checks before a phone sends them, read by what decides about them in the end
 * ([B-232](../../../../../../../../../../docs/backlog/B-232-what-the-phone-knows-and-says.md)).
 */
class MagnetTableTest {
    @Test
    fun theParserSaysOfEachLinkInTheTableWhatTheTableSays() {
        val table =
            checkNotNull(javaClass.getResource("/magnets.tsv"))
                .readText()
                .lines()
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { it.split('\t') }
        assertTrue(table.size > 30, "rows")
        for ((what, link, expected) in table) {
            val said =
                try {
                    MagnetParser.parse(link).infoHash.hex()
                } catch (refused: MetainfoException) {
                    "refused"
                }
            assertEquals(expected, said, what)
        }
    }
}
