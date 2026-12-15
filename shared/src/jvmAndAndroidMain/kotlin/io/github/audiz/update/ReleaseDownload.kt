package io.github.audiz.update

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import io.github.audiz.core.BuildInfo
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun downloadAction(
    update: UpdateInfo,
    directory: File,
    extension: String,
    validate: (File, String) -> Unit,
    install: (File) -> Unit
): () -> Unit {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    fun cancel() {
        job?.cancel()
        message = null
    }
    fun start() {
        if (job?.isActive == true) return
        message = "Проверка релиза…"
        job = scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    downloadRelease(directory, extension, validate) { percent ->
                        withContext(Dispatchers.Main) { message = "Загрузка — $percent%" }
                    }
                }
                install(file)
                message = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Не удалось установить обновление"
            } finally {
                job = null
            }
        }
    }
    message?.let { status ->
        AlertDialog(
            onDismissRequest = ::cancel,
            title = { Text("Обновление Omni ${update.version}") },
            text = { Text(status) },
            confirmButton = {
                if (job == null) TextButton(onClick = ::start) { Text("Повторить") }
            },
            dismissButton = { TextButton(onClick = ::cancel) { Text("Закрыть") } }
        )
    }
    return ::start
}

private suspend fun <T> readUrl(url: String, read: suspend (java.io.InputStream) -> T): T {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 15000
    connection.readTimeout = 30000
    connection.setRequestProperty("User-Agent", "Omni")
    try {
        check(connection.responseCode == 200) { "GitHub вернул HTTP ${connection.responseCode}" }
        return connection.inputStream.use { read(it) }
    } finally {
        connection.disconnect()
    }
}

internal suspend fun downloadRelease(
    directory: File,
    extension: String,
    validate: (File, String) -> Unit,
    progress: suspend (Int) -> Unit
): File {
    val release = readUrl(UpdateManager.LATEST_RELEASE_API) {
        Json.parseToJsonElement(it.bufferedReader().readText()).jsonObject
    }
    val version = release.getValue("tag_name").jsonPrimitive.content.removePrefix("v")
    check(UpdateManager.isNewer(version, BuildInfo.APP_VERSION)) { "Новых версий нет" }
    val asset = release.getValue("assets").jsonArray.map { it.jsonObject }.singleOrNull {
        it.getValue("name").jsonPrimitive.content.endsWith(".$extension", ignoreCase = true)
    } ?: error("В релизе нет подходящего установщика")
    val size = asset.getValue("size").jsonPrimitive.long
    val digest = asset["digest"]?.jsonPrimitive?.content
    check(size in 1..2_000_000_000L && digest?.startsWith("sha256:") == true) {
        "Нет данных для проверки файла"
    }
    val url = asset.getValue("browser_download_url").jsonPrimitive.content
    check(url.startsWith(UpdateManager.RELEASES_PAGE.removeSuffix("latest") + "download/"))
    directory.mkdirs()
    val file = File.createTempFile("Omni-", ".$extension", directory)
    try {
        val hash = MessageDigest.getInstance("SHA-256")
        var total = 0L
        var last = -1
        readUrl(url) { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(65536)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= size) { "Неверный размер файла" }
                    output.write(buffer, 0, count)
                    hash.update(buffer, 0, count)
                    val percent = (total * 100 / size).toInt()
                    if (percent != last) {
                        progress(percent)
                        last = percent
                    }
                }
            }
        }
        val actual = hash.digest().joinToString("") { "%02x".format(it) }
        check(total == size && digest == "sha256:$actual") { "Файл повреждён" }
        validate(file, version)
        return file
    } catch (e: Throwable) {
        file.delete()
        throw e
    }
}
