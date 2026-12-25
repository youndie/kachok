package io.github.youndie.kachok.ui.session

import io.github.youndie.kachok.engine.runtime.SetLimits
import io.github.youndie.kachok.engine.session.SessionConfig
import io.github.youndie.kachok.engine.tracker.TrackerProtocol
import io.github.youndie.kachok.ui.settings.RemoteSettings
import io.github.youndie.kachok.ui.settings.Setting
import io.github.youndie.kachok.ui.settings.SettingKey
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The acceptance criterion of [B-51](../../../../../../../../docs/backlog/B-51-empty-and-settings.md):
 * every field's default label equals the value in `SessionConfig`, read from it rather than typed.
 *
 * The assertions compare against `SessionConfig()` itself, so changing a measured default in the
 * engine changes both sides at once and this test keeps passing — while a default *typed* into the
 * screen would fail here the moment the two diverged, which is what it is for.
 */
class SettingsFromTest {
    private val defaults = SessionConfig()
    private val screen = settingsOf(Preferences(directory = DEFAULT_DIRECTORY))

    private fun setting(label: String): Setting = screen.sections.flatMap { it.settings }.single { it.label == label }

    @Test
    fun everyDefaultComesOutOfTheEnginesOwnConfig() {
        assertEquals("${defaults.maxPeers}", setting("Connections to keep up").default)
        assertEquals("${defaults.pipelineDepth}", setting("Requests outstanding per peer").default)
        assertEquals("${TrackerProtocol.PORT_RANGE.first}", setting("Listening port").default)
    }

    /**
     * A limit of `no limit` is not a limit of zero.
     *
     * `SessionConfig` spells it `0`; the field says the words, and the words are dimmed because
     * they are an absence rather than a value somebody chose.
     */
    @Test
    fun aLimitOfNothingSaysTheWordsRatherThanZero() {
        listOf("Upload limit", "Download limit").forEach { label ->
            assertEquals("none", setting(label).default, label)
            assertEquals("no limit", setting(label).value, label)
            assertTrue(setting(label).absent, label)
            assertTrue(!setting(label).changed, label)
        }
        assertEquals(0L, defaults.uploadLimitBytesPerSecond, "and zero is what the engine means by it")
    }

    /** An agent, or a phone. The limits it left alone are not among those that say they were changed. */
    @Test
    fun aLimitThatSomebodyElseSetIsWhatTheRowsShow() {
        val limits =
            SetLimits(
                downloadBytesPerSecond = 5120 * 1024,
                maxActiveDownloads = 3,
                maxConnections = SetLimits.RECOMMENDED_MAX_CONNECTIONS,
                maxDialsInFlight = SetLimits.RECOMMENDED_MAX_DIALS,
            )
        val rows =
            settingsOf(Preferences(directory = DEFAULT_DIRECTORY).withLimits(limits)).sections.flatMap { it.settings }
        assertEquals(
            mapOf("Download limit" to "5 120", "Downloads at once" to "3"),
            rows.filter { it.changed }.associate { it.label to it.value },
        )
        assertEquals("no limit", rows.single { it.label == "Upload limit" }.value)
    }

    /** A value that is no longer the default is the one thing this screen highlights. */
    @Test
    fun aChangedFieldIsMarkedAndAnUnchangedOneIsNot() {
        val changed =
            settingsOf(
                Preferences(
                    directory = "~/Downloads",
                    pipelineDepth = defaults.pipelineDepth * 2,
                    downloadLimitKibPerSecond = 12_000,
                ),
            )
        val fields = changed.sections.flatMap { it.settings }.associateBy { it.label }
        assertTrue(fields.getValue("Requests outstanding per peer").changed)
        assertEquals("${defaults.pipelineDepth * 2}", fields.getValue("Requests outstanding per peer").value)
        assertTrue(fields.getValue("Download limit").changed)
        assertEquals("12 000", fields.getValue("Download limit").value)
        assertTrue(!fields.getValue("Connections to keep up").changed, "nobody touched this one")
    }

    /**
     * Setting a field back to the engine's own default is not a change.
     *
     * Otherwise the screen would highlight a field somebody typed the default into, which says
     * "this is different" about something that is not.
     */
    @Test
    fun typingTheDefaultBackIsNotAChange() {
        val same = settingsOf(Preferences(directory = "~/Downloads", maxPeers = defaults.maxPeers))
        assertTrue(
            !same.sections
                .flatMap { it.settings }
                .single { it.label == "Connections to keep up" }
                .changed,
        )
    }

    /**
     * A directory that is not the default is marked like any other changed field.
     *
     * It was not, because the folder control took a different path through the row and nobody
     * passed `changed` down it — visible the moment the window ran anywhere but `~/Downloads`.
     */
    @Test
    fun aDirectoryThatIsNotTheDefaultIsMarkedLikeAnyOtherChangedField() {
        assertTrue(!setting("Save to").changed, "the default is not a change")
        val moved = settingsOf(Preferences(directory = "/Volumes/big/torrents"))
        val saveTo = moved.sections.flatMap { it.settings }.single { it.label == "Save to" }
        assertTrue(saveTo.changed)
        assertEquals("/Volumes/big/torrents", saveTo.value)
        assertEquals(DEFAULT_DIRECTORY, saveTo.default)
        assertTrue(DEFAULT_DIRECTORY.endsWith("Downloads"), "resolved, not the tilde the design writes")
    }

    /**
     * The port shown is the one the listener bound, not the one somebody wished for.
     *
     * The status bar says `port N listening` from the same number; two screens disagreeing about
     * which port this process is on is worse than either being wrong.
     */
    @Test
    fun thePortShownIsTheOneThatWasActuallyBound() {
        val busy = settingsOf(Preferences(directory = DEFAULT_DIRECTORY, port = 6884))
        val port = busy.sections.flatMap { it.settings }.single { it.label == "Listening port" }
        assertEquals("6884", port.value)
        assertEquals("${TrackerProtocol.PORT_RANGE.first}", port.default)
        assertTrue(port.changed, "6884 is not 6881, whoever decided it")
    }

    /** Off is the default, and a window that lets no phone in does not offer to. */
    @Test
    fun remoteControlIsASectionOfItsOwnAndOff() {
        val preferences = Preferences(directory = "/tmp/x")
        assertEquals(emptyList(), settingsOf(preferences).sections.filter { it.remote != null })
        val remote = RemoteSettings()
        val sections = settingsOf(preferences, remote = remote).sections
        val section = sections.single { it.remote != null }
        assertEquals("REMOTE CONTROL", section.title)
        assertEquals(remote, section.remote)
        assertEquals("INTERFACE", sections[sections.indexOf(section) + 1].title)
        val switch = section.settings.single()
        assertEquals(false, switch.toggle)
        assertEquals("off", switch.default)
        val on = settingsOf(preferences.toggled(SettingKey.RemoteControl, true), remote = remote)
        assertEquals(
            true,
            on.sections
                .single { it.remote != null }
                .settings
                .single()
                .toggle,
        )
    }

    /** The second switch is there when it can do something, and off. */
    @Test
    fun theRemoteInABrowserIsOfferedWithRemoteControlOnAndNeedsAPageInTheBuild() {
        val off = Preferences(directory = "/tmp/x")
        val on = off.toggled(SettingKey.RemoteControl, true)
        val withPage = RemoteSettings(hasPage = true)
        assertEquals(1, remoteSectionOf(off, withPage).settings.size)
        assertEquals(1, remoteSectionOf(on, RemoteSettings()).settings.size)
        val switch = remoteSectionOf(on, withPage).settings.last()
        assertEquals(SettingKey.RemotePage, switch.key)
        assertEquals(false, switch.toggle)
        assertEquals("off", switch.default)
        val both = on.toggled(SettingKey.RemotePage, true)
        assertEquals(listOf(true, true), remoteSectionOf(both, withPage).settings.map { it.toggle })
        assertTrue(remoteSectionOf(both, withPage).settings.all { it.enabled })

        val without = remoteSectionOf(both, RemoteSettings(hasPage = false)).settings.last()
        assertEquals(SettingKey.RemotePage, without.key)
        assertEquals(false, without.toggle, "whatever the file says")
        assertEquals(false, without.enabled)
        assertContains(without.note.orEmpty(), "made without the page")
    }

    /** The one setting with a paragraph, and the reason it has one. */
    @Test
    fun theDhtToggleCarriesItsExplanation() {
        val dht = setting("Join the DHT (BEP 5)")
        assertEquals("on", dht.default, "B-99 turned it on; the measurement is in the item")
        assertEquals(true, dht.toggle)
        val note = dht.note.orEmpty()
        // The paragraph is the point of the row and outlives the default it explains: a switch that
        // announces this machine to strangers earns its explanation whichever way it is set.
        assertTrue(note.contains("announces this machine's address to strangers"), note)
        assertTrue(note.contains("A private torrent never joins"), note)
    }

    /** The port note names the range the listener actually walks, not a range typed here. */
    @Test
    fun thePortNoteNamesTheRangeTheListenerWalks() {
        assertEquals(
            "The first free port of ${TrackerProtocol.PORT_RANGE.first}–" +
                "${TrackerProtocol.PORT_RANGE.last} is taken if this one is busy.",
            setting("Listening port").note,
        )
    }

    /**
     * The footnote is a promise, and it is now kept for the settings it names.
     *
     * It used to say every change applied immediately, with the design's badge to admit that none
     * did. Three do — both rate limits and the peer count — so the badge is gone and the sentence
     * names them instead of claiming all of them.
     */
    @Test
    fun theFootnoteNamesTheSettingsItIsTrueOf() {
        assertTrue(!screen.footnotePlanned, "the badge outlived the gap it stood for")
        assertTrue(screen.footnote.contains("no Apply button"))
        assertTrue(screen.footnote.contains("Rate limits"), screen.footnote)
        assertTrue(screen.footnote.contains("peer count"), screen.footnote)
    }

    /**
     * And the one setting that can be changed and does not reach a running torrent says so.
     *
     * A third state, between editable and not: `disabledBecause` would make the row read-only, and
     * the number *can* be set — it is the next torrent that gets it.
     */
    @Test
    fun aSettingThatOnlyReachesTheNextTorrentSaysSoWithoutBeingLockedOut() {
        assertEquals(
            listOf(SettingKey.PipelineDepth),
            SettingKey.entries.filter { it.nextTorrentBecause != null },
        )
        assertTrue(SettingKey.PipelineDepth.editable, "the row was locked instead of annotated")
        assertTrue(
            SettingKey.entries.none { it.disabledBecause != null && it.nextTorrentBecause != null },
            "a row cannot be both unchangeable and changeable-later",
        )
    }

    /**
     * The two per-torrent choices reach the engine's options, and are not settings.
     *
     * Everything else `runtimeOptions` carries outlives the torrent; which files to skip and
     * whether to ask in order are decisions about *this* one, taken in its own dialog. They are
     * parameters for that reason, and this is the seam between the dialog and the picker.
     */
    @Test
    fun thePerTorrentChoicesReachTheEnginesOptions() {
        val here = Preferences(directory = DEFAULT_DIRECTORY)
        val plain = here.runtimeOptions()
        assertEquals(emptySet(), plain.unwantedFiles)
        assertEquals(false, plain.sequential, "rarest-first is the default and stays it")

        val chosen = here.runtimeOptions(unwanted = setOf(0, 4), sequential = true)
        assertEquals(setOf(0, 4), chosen.unwantedFiles)
        assertEquals(true, chosen.sequential)
        assertEquals(plain.directory, chosen.directory, "a per-torrent choice moved a setting")
    }
}
