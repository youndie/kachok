package io.github.youndie.kachok.remote

import io.github.youndie.kachok.remote.pairing.browserName
import kotlin.test.Test
import kotlin.test.assertEquals

/** What each says of itself is copied from the browser: nearly every one of them says it is three others too. */
class BrowserNameTest {
    @Test
    fun aBrowserIsListedByItsOwnNameAndItsSystem() {
        val blink = "AppleWebKit/537.36 (KHTML, like Gecko)"
        val webkit = "AppleWebKit/605.1.15 (KHTML, like Gecko)"
        val names =
            mapOf(
                "(Macintosh; Intel Mac OS X 10_15_7) $blink Chrome/142.0.0.0 Safari/537.36" to
                    "Chrome on macOS",
                "(Macintosh; Intel Mac OS X 10_15_7) $webkit Version/26.1 Safari/605.1.15" to
                    "Safari on macOS",
                "(iPhone; CPU iPhone OS 18_7 like Mac OS X) $webkit Version/26.1 Mobile/15E148 Safari/604.1" to
                    "Safari on iPhone",
                "(iPad; CPU OS 18_7 like Mac OS X) $webkit CriOS/142.0.0.0 Mobile/15E148 Safari/604.1" to
                    "Chrome on iPad",
                "(iPhone; CPU iPhone OS 18_7 like Mac OS X) $webkit FxiOS/145.0 Mobile/15E148 Safari/605.1.15" to
                    "Firefox on iPhone",
                "(Windows NT 10.0; Win64; x64; rv:145.0) Gecko/20100101 Firefox/145.0" to
                    "Firefox on Windows",
                "(Windows NT 10.0; Win64; x64) $blink Chrome/142.0.0.0 Safari/537.36 Edg/142.0.0.0" to
                    "Edge on Windows",
                "(Windows NT 10.0; Win64; x64) $blink Chrome/140.0.0.0 Safari/537.36 OPR/124.0.0.0" to
                    "Opera on Windows",
                "(Windows NT 10.0; Win64; x64) $blink Chrome/140.0.0.0 YaBrowser/25.10.0.0 Safari/537.36" to
                    "Yandex Browser on Windows",
                "(Linux; Android 10; K) $blink SamsungBrowser/29.0 Chrome/136.0.0.0 Mobile Safari/537.36" to
                    "Samsung Internet on Android",
                "(X11; CrOS x86_64 14541.0.0) $blink Chrome/142.0.0.0 Safari/537.36" to
                    "Chrome on ChromeOS",
                "(X11; Linux x86_64; rv:145.0) Gecko/20100101 Firefox/145.0" to
                    "Firefox on Linux",
                "something/1.0" to
                    "A browser",
            )
        assertEquals(names.values.toList(), names.keys.map { browserName("Mozilla/5.0 $it") })
    }
}
