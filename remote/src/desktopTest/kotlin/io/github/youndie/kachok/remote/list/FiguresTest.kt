package io.github.youndie.kachok.remote.list

import kotlin.test.Test
import kotlin.test.assertEquals

class FiguresTest {
    /** The window's figures go through the same table: `FiguresTest` in `:ui`. */
    @Test
    fun aFigureIsWrittenAsTheWindowWritesIt() {
        val table =
            checkNotNull(javaClass.getResource("/figures.tsv"))
                .readText()
                .lines()
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .associate { line -> line.split('\t').let { (bytes, written) -> bytes.toLong() to written } }
        assertEquals(table, table.mapValues { Figures.bytes(it.key) })
        assertEquals("4.30 MiB/s", Figures.rate(4_508_877))
    }
}
