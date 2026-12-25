@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.youndie.kachok.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The browser's *back* closes what is open, as a phone's does. The history has one entry more while there is something to
 * close, and loses it when that is closed on the page, so that the next *back* leaves. *Escape* closes the same, and never leaves.
 */
internal class BrowserBack(
    private val model: RemoteModel,
    scope: CoroutineScope,
) {
    private var isEntryThere = false

    /** How many of the browser's steps back are this class's own and have not happened yet. */
    private var ownSteps = 0

    init {
        whenGoneBack(::gone)
        whenEscaped { if (model.state.value.goesBack) model.act(RemoteAction.Back) }
        scope.launch {
            model.state.map { it.goesBack }.distinctUntilChanged().collect { goesBack ->
                if (goesBack && !isEntryThere) add()
                if (!goesBack && isEntryThere) {
                    isEntryThere = false
                    ownSteps++
                    goBack()
                }
            }
        }
    }

    private fun gone() {
        if (ownSteps > 0) {
            ownSteps--
            // Something was opened before the step was taken, and what it took was the new entry.
            if (isEntryThere) add()
            return
        }
        if (!isEntryThere) return
        isEntryThere = false
        model.act(RemoteAction.Back)
        if (model.state.value.goesBack) add()
    }

    private fun add() {
        isEntryThere = true
        addEntry()
    }
}

@JsFun("() => window.history.pushState(null, '', window.location.pathname)")
private external fun addEntry()

@JsFun("() => window.history.back()")
private external fun goBack()

@JsFun("(gone) => window.addEventListener('popstate', () => gone())")
private external fun whenGoneBack(gone: () -> Unit)

/**
 * Not for each repeat of a key that is held, nor for the *Escape* that ends an input method's word. Before Compose, which uses the
 * key up where a button has the focus.
 */
@JsFun(
    """(escaped) => window.addEventListener('keydown', (event) => {
        if (event.key === 'Escape' && !event.repeat && !event.isComposing) escaped();
    }, true)""",
)
private external fun whenEscaped(escaped: () -> Unit)
