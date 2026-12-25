package io.github.youndie.kachok.remote.pairing

/**
 * What a browser is called in the computer's list: `Firefox on Windows`. A page is told no name of the device it is on, so
 * two of one kind are told apart by when they were let in.
 */
public fun browserName(userAgent: String): String {
    // Each says the names of those it wants to be taken for, so the order is what tells them apart.
    val browser = BROWSERS.firstOrNull { (mark, _) -> mark in userAgent }?.second ?: "A browser"
    val system = SYSTEMS.firstOrNull { (mark, _) -> mark in userAgent }?.second
    return if (system == null) browser else "$browser on $system"
}

private val BROWSERS =
    listOf(
        "Edg" to "Edge",
        "OPR/" to "Opera",
        "YaBrowser/" to "Yandex Browser",
        "SamsungBrowser/" to "Samsung Internet",
        "Firefox/" to "Firefox",
        "FxiOS/" to "Firefox",
        "CriOS/" to "Chrome",
        "Chrome/" to "Chrome",
        "Safari/" to "Safari",
    )

private val SYSTEMS =
    listOf(
        "iPhone" to "iPhone",
        "iPad" to "iPad",
        "Android" to "Android",
        "Windows" to "Windows",
        "Mac OS X" to "macOS",
        "CrOS" to "ChromeOS",
        "Linux" to "Linux",
    )
