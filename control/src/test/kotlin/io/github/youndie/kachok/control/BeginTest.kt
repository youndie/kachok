package io.github.youndie.kachok.control

import io.github.youndie.kachok.engine.io.EngineDispatchers
import io.github.youndie.kachok.engine.metainfo.MetainfoParser
import io.github.youndie.kachok.engine.runtime.RuntimeOptions
import io.github.youndie.kachok.engine.runtime.TorrentSet
import io.github.youndie.kachok.swarm.LocalSwarm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

/** What becomes of a torrent somebody removed before its files were looked at (B-216). */
class BeginTest {
    @Test
    fun oneThatWasRemovedMeanwhileIsNotStartedAndNothingBreaks(): Unit =
        runBlocking {
            val root = Files.createTempDirectory("kachok-begin")
            val dispatchers = EngineDispatchers()
            val job = SupervisorJob()
            val scope = CoroutineScope(coroutineContext + dispatchers.io + job)
            val set = TorrentSet(dispatchers, scope)
            try {
                LocalSwarm.start().use { local ->
                    // A file to look at: of one that is not there nothing is read.
                    Files.write(root.resolve("payload.bin"), local.content)
                    val runtime = set.add(MetainfoParser.parse(local.torrent), RuntimeOptions(directory = root))
                    set.remove(runtime)
                    set.begin(runtime, scope)
                    delay(500.milliseconds)
                    assertEquals(0, runtime.state.value.knownPeers, "it asked its tracker")
                }
            } finally {
                set.close()
                job.cancelAndJoin()
                dispatchers.close()
                root.toFile().deleteRecursively()
            }
        }
}
