@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.youndie.kachok.remote

/**
 * The address the page was opened at, which has the code in it, and is then without it: what stands in the address bar is
 * kept in the history, sent to other devices, and read by whoever looks at the screen.
 */
@JsFun(
    """() => {
        const opened = window.location.href;
        window.history.replaceState(null, '', window.location.pathname);
        window.addEventListener('hashchange', () => { if (window.location.hash.length > 1) window.location.reload(); });
        return opened;
    }""",
)
internal external fun takeAddress(): String

@JsFun("() => window.location.hostname")
internal external fun hostname(): String

@JsFun("() => Number(window.location.port) || 80")
internal external fun port(): Int

@JsFun("() => navigator.userAgent")
internal external fun userAgent(): String

/** Now, and at every change. A tab that is behind another one is not seen. */
@JsFun(
    """(changed) => {
        const tell = () => changed(document.visibilityState === 'visible');
        document.addEventListener('visibilitychange', tell);
        tell();
    }""",
)
internal external fun whenSeen(changed: (Boolean) -> Unit)

/** Calls [seen] once, when somebody can see the page: at once, or when its tab comes to the front. */
internal fun whenFirstSeen(seen: () -> Unit): Unit =
    js(
        """{
        const look = () => {
            if (document.visibilityState !== 'visible') return;
            document.removeEventListener('visibilitychange', look);
            seen();
        };
        document.addEventListener('visibilitychange', look);
        look();
    }""",
    )
