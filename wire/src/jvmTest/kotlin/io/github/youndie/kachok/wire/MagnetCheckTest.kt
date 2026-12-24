package io.github.youndie.kachok.wire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** What a client says about a link before it sends it. The engine's parser goes through the same table. */
class MagnetCheckTest {
    private val table =
        checkNotNull(javaClass.getResource("/magnets.tsv"))
            .readText()
            .lines()
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.split('\t') }

    @Test
    fun itSaysOfEachLinkInTheTableWhatTheTableSays() {
        assertTrue(table.size > 30, "rows")
        for ((what, link, expected) in table) {
            val said =
                when (val check = MagnetCheck.of(link)) {
                    is MagnetCheck.Usable -> check.infoHash
                    is MagnetCheck.Unusable -> "refused"
                }
            assertEquals(expected, said, what)
        }
    }

    @Test
    fun whatIsWrongIsSaidToWhoeverPastedIt() {
        val hash = "0123456789abcdef0123456789abcdef0123456"
        assertEquals(
            listOf(
                "This is not a magnet link. One begins with magnet:?",
                "The link does not say which torrent it is of. It has no urn:btih: in it.",
                "The link is damaged: \"dn=%zz\"",
                "The link is damaged: its hash has 39 characters, or one that no hash has.",
            ),
            listOf(hash, "magnet:?dn=arch", "magnet:?xt=urn:btih:${hash}7&dn=%zz", "magnet:?xt=urn:btih:$hash")
                .map { assertIs<MagnetCheck.Unusable>(MagnetCheck.of(it)).why },
        )
    }

    @Test
    fun aRequestIsNamedAsARefusalOfItNamesIt() {
        assertEquals(
            listOf("pause", "removeWithData", "addTorrent"),
            listOf(Request.Pause(""), Request.RemoveWithData(""), Request.AddTorrent("")).map { it.wireName },
        )
    }
}
