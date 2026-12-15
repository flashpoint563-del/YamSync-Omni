package io.github.audiz.update

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import java.io.File

@Composable
internal actual fun rememberUpdateAction(update: UpdateInfo): () -> Unit {
    val os = System.getProperty("os.name")
    val extension = when {
        os.startsWith("Windows") -> "exe"
        os.startsWith("Linux") && File("/etc/debian_version").exists() -> "deb"
        else -> {
            val handler = LocalUriHandler.current
            return { handler.openUri(update.url) }
        }
    }
    val directory = File(System.getProperty("user.home"), ".omni/updates")
    return downloadAction(update, directory, extension, validate = { file, _ ->
        directory.listFiles()?.filter { it != file && it.name.startsWith("Omni-") &&
            it.extension == extension }?.forEach { it.delete() }
    }) { file ->
        if (extension == "exe") ProcessBuilder(file.absolutePath).start()
        else ProcessBuilder("xdg-open", file.absolutePath).start()
    }
}
