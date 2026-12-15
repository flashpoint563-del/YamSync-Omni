package io.github.audiz.update

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler

@Composable
internal actual fun rememberUpdateAction(update: UpdateInfo): () -> Unit {
    val handler = LocalUriHandler.current
    return { handler.openUri(update.url) }
}
