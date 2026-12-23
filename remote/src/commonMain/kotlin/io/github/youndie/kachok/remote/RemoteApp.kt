package io.github.youndie.kachok.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.youndie.kachok.remote.theme.RemoteTheme

/**
 * The phone's app. Its name and nothing else yet: the screens wait for their design
 * ([B-204](../../../../../../../../../docs/backlog/B-204-the-phone-is-paired.md)).
 */
@Composable
public fun RemoteApp() {
    RemoteTheme {
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            Text("kachok", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium)
        }
    }
}
