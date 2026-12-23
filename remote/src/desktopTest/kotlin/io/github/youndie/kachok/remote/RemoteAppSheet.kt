package io.github.youndie.kachok.remote

import androidx.compose.runtime.Composable
import io.github.youndie.viddik.annotations.ViddikScreenshot

/** The app as it opens, at the size the design's artboards of a phone have. */
@ViddikScreenshot(name = "start", group = "app", width = 390, height = 844)
@Composable
internal fun RemoteAppSheet(): Unit = RemoteApp()
