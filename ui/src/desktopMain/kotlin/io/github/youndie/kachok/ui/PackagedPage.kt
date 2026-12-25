package io.github.youndie.kachok.ui

import io.github.youndie.kachok.control.socket.WebPage
import java.nio.file.Path

/**
 * The remote's page, which lies beside the application and not in one of its jars, where it would be read through the
 * window's heap ([B-254](../../../../../../../../docs/backlog/B-254-the-switch-for-the-remote-in-a-browser.md)). Null in
 * a window that was not started from the image or by `:ui:run`, which is every test's.
 */
internal fun packagedPage(): WebPage? = pageDirectory()?.let(WebPage::at)

internal fun pageDirectory(): Path? =
    System.getProperty("compose.application.resources.dir")?.let { Path.of(it, "page") }
