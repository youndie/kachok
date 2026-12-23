package io.github.youndie.kachok.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * What the two sides say before a remote is let in, and the reason a refusal carries.
 *
 * The JSON is written out here, not only sent there and back: a name that changes on both sides at
 * once passes a round trip and breaks every phone that is already installed.
 */
class PairingMessagesTest {
    /** As the backend has it: defaults are written, and what it does not know is skipped. */
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    @Test
    fun pairGoesToJsonAndBack() {
        val text = json.encodeToString<Request>(Request.Pair("K7Q2M4XD", "Pixel", 1, "d-1"))
        assertEquals("""{"type":"pair","code":"K7Q2M4XD","name":"Pixel","version":1,"deviceId":"d-1"}""", text)
        val back = assertIs<Request.Pair>(json.decodeFromString<Request>(text))
        assertEquals("K7Q2M4XD", back.code)
        assertEquals("Pixel", back.name)
        assertEquals(1, back.version)
        assertEquals("d-1", back.deviceId)
    }

    @Test
    fun aPhoneThatWasNeverPairedNamesNoDevice() {
        val text = """{"type":"pair","code":"K7Q2M4XD","name":"Pixel","version":1}"""
        assertNull(assertIs<Request.Pair>(json.decodeFromString<Request>(text)).deviceId)
    }

    @Test
    fun helloGoesToJsonAndBack() {
        val text = json.encodeToString<Request>(Request.Hello("d-1", "secret", 1))
        assertEquals("""{"type":"hello","deviceId":"d-1","token":"secret","version":1}""", text)
        val back = assertIs<Request.Hello>(json.decodeFromString<Request>(text))
        assertEquals("d-1", back.deviceId)
        assertEquals("secret", back.token)
        assertEquals(1, back.version)
    }

    @Test
    fun pairedGoesToJsonAndBack() {
        val text = json.encodeToString<Reply>(Reply.Paired("d-1", "secret", "study-pc", "i-1"))
        assertEquals(
            """{"type":"paired","deviceId":"d-1","token":"secret","name":"study-pc","instanceId":"i-1"}""",
            text,
        )
        val back = assertIs<Reply.Paired>(json.decodeFromString<Reply>(text))
        assertEquals("d-1", back.deviceId)
        assertEquals("secret", back.token)
        assertEquals("study-pc", back.name)
        assertEquals("i-1", back.instanceId)
    }

    @Test
    fun welcomeGoesToJsonAndBack() {
        val text = json.encodeToString<Reply>(Reply.Welcome("study-pc", 1))
        assertEquals("""{"type":"welcome","name":"study-pc","version":1}""", text)
        val back = assertIs<Reply.Welcome>(json.decodeFromString<Reply>(text))
        assertEquals("study-pc", back.name)
        assertEquals(1, back.version)
    }

    /** The words are the contract: a phone branches on them and is not updated with the computer. */
    @Test
    fun everyReasonHasItsOwnWordAndComesBackAsItself() {
        val words =
            Refusal.entries.associateWith { reason ->
                val text = json.encodeToString<Reply>(Reply.Refused("pair", "no", reason))
                assertEquals(reason, assertIs<Reply.Refused>(json.decodeFromString<Reply>(text)).reason)
                text.substringAfter(""""reason":"""").substringBefore('"')
            }
        assertEquals(
            mapOf(
                Refusal.CODE_EXPIRED to "codeExpired",
                Refusal.CODE_USED to "codeUsed",
                Refusal.CODE_WRONG to "codeWrong",
                Refusal.NOT_PAIRED to "notPaired",
                Refusal.VERSION to "version",
                Refusal.NOT_FOR_REMOTE to "notForRemote",
                Refusal.OTHER to "other",
            ),
            words,
        )
    }

    @Test
    fun aRefusalWithoutAReasonStillParses() {
        val text = """{"type":"refused","request":"pause","why":"no torrent here"}"""
        val back = assertIs<Reply.Refused>(json.decodeFromString<Reply>(text))
        assertEquals("pause", back.request)
        assertEquals("no torrent here", back.why)
        assertEquals(Refusal.OTHER, back.reason)
    }

    @Test
    fun aReasonThisSideDoesNotKnowIsAnythingElseAndKeepsItsSentence() {
        val text = """{"type":"refused","request":"pair","why":"it is Sunday","reason":"sunday"}"""
        val back = assertIs<Reply.Refused>(json.decodeFromString<Reply>(text))
        assertEquals(Refusal.OTHER, back.reason)
        assertEquals("it is Sunday", back.why)
    }

    /** `Reply.Refused` as a client built before the reason existed has it. */
    @Serializable
    private class RefusedBefore(
        val request: String,
        val why: String,
    )

    @Test
    fun aClientOfTheVersionBeforeReadsARefusalWithAReason() {
        val text = json.encodeToString<Reply>(Reply.Refused("pause", "no torrent here", Refusal.NOT_PAIRED))
        val back = json.decodeFromString<RefusedBefore>(text)
        assertEquals("pause", back.request)
        assertEquals("no torrent here", back.why)
    }

    @Test
    fun aVersionThisSideSpeaksIsNotRefused() {
        assertNull(Version.refusal("hello", Version.CURRENT))
        assertNull(Version.refusal("hello", Version.OLDEST))
        assertNull(Version.refusal("hello", theirs = 3, current = 4, oldest = 3))
        assertNull(Version.refusal("hello", theirs = 4, current = 4, oldest = 3))
    }

    @Test
    fun anOlderAppIsToldToUpdateItself() {
        val refused = assertNotNull(Version.refusal("pair", theirs = Version.OLDEST - 1))
        assertEquals("pair", refused.request)
        assertEquals(Refusal.VERSION, refused.reason)
        assertContains(refused.why, "update the app")
    }

    @Test
    fun aNewerAppIsToldToUpdateTheClient() {
        val refused = assertNotNull(Version.refusal("hello", theirs = Version.CURRENT + 1))
        assertEquals("hello", refused.request)
        assertEquals(Refusal.VERSION, refused.reason)
        assertContains(refused.why, "update the client")
    }
}
