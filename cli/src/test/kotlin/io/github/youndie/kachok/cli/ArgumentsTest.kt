package io.github.youndie.kachok.cli

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArgumentsTest {
    /** Nobody is let in from the network who was not asked for by name. */
    @Test
    fun remotesAreLetInOnlyWhenTheOptionIsThere() {
        assertFalse(Arguments.parseServe(emptyList()).remote)
        assertTrue(Arguments.parseServe(listOf("--ws-port", "0", "--remote", "--no-dht")).remote)
    }
}
