package io.github.audiz

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object AndroidAudioDeletionBridge {
    // The launcher follows the foreground activity. Keep a pending result across recreation.
    var launcher: ((IntentSender) -> Unit)? = null
    private var pendingResult: CompletableDeferred<Boolean>? = null

    internal suspend fun request(sender: IntentSender): Boolean? = withContext(Dispatchers.Main.immediate) {
        val launch = launcher ?: return@withContext null
        if (pendingResult != null) return@withContext null
        val result = CompletableDeferred<Boolean>()
        pendingResult = result
        try {
            launch(sender)
        } catch (_: IllegalStateException) {
            pendingResult = null
            return@withContext null
        }
        result.await()
    }

    fun complete(approved: Boolean) {
        val result = pendingResult
        pendingResult = null
        result?.complete(approved)
    }
}

internal actual suspend fun confirmExternalAudioDeletion(path: String): Boolean? =
    withContext(Dispatchers.IO) {
        val approved = deleteMediaBatch(listOf(path))
        if (approved == true && File(path).exists()) null else approved
    }

internal actual suspend fun requestAudioDeletion(paths: List<String>) {
    withContext(Dispatchers.IO) {
        for (batch in paths.chunked(400)) {
            if (deleteMediaBatch(batch) == false) break
        }
    }
}

@Suppress("DEPRECATION")
private suspend fun deleteMediaBatch(paths: List<String>): Boolean? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    val resolver = AppContextHolder.appContext.contentResolver
    val files = paths.map { File(it).canonicalPath }.toSet()
    val uris = mutableSetOf<Uri>()
    val missing = files.toMutableSet()
    val data = MediaStore.MediaColumns.DATA
    val id = MediaStore.MediaColumns._ID
    val volume = MediaStore.MediaColumns.VOLUME_NAME
    // createDeleteRequest requires item URIs from a typed media collection.
    fun collectAudioItems(targets: List<String>) {
        resolver.query(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),
            arrayOf(id, volume, data),
            "$data IN (${targets.joinToString { "?" }})",
            targets.toTypedArray(),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                if (!missing.remove(cursor.getString(2))) continue
                val collection = MediaStore.Audio.Media.getContentUri(cursor.getString(1))
                uris += ContentUris.withAppendedId(collection, cursor.getLong(0))
            }
        }
        // Older downloads written via File may not have a MediaStore row yet.
    }
    collectAudioItems(files.toList())
    if (missing.isNotEmpty()) {
        val pending = ConcurrentHashMap.newKeySet<String>().apply { addAll(missing) }
        val done = CompletableDeferred<Unit>()
        MediaScannerConnection.scanFile(
            AppContextHolder.appContext, missing.toTypedArray(), null
        ) { path, _ ->
            pending.remove(path)
            if (pending.isEmpty()) done.complete(Unit)
        }
        withTimeoutOrNull(30_000) { done.await() }
        // Scanner callbacks can return generic file URIs. Resolve audio IDs again.
        collectAudioItems(missing.toList())
    }
    if (uris.isEmpty()) return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val request = MediaStore.createDeleteRequest(resolver, uris)
        return AndroidAudioDeletionBridge.request(request.intentSender)
    }
    for (uri in uris) {
        try {
            resolver.delete(uri, null, null)
        } catch (e: RecoverableSecurityException) {
            val approved = AndroidAudioDeletionBridge.request(e.userAction.actionIntent.intentSender)
            if (approved != true) return approved
            resolver.delete(uri, null, null)
        }
    }
    return true
}

actual fun getDefaultMusicDir(): String {
    val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
    val dir = File(musicDir, "YandexDownloader")
    return try {
        if (!dir.exists()) {
            dir.mkdirs()
        }
        if (dir.exists() && dir.canWrite()) {
            dir.absolutePath
        } else {
            val appExt = AppContextHolder.appContext?.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
            val appDir = if (appExt != null) File(appExt, "YandexDownloader") else null
            if (appDir != null && !appDir.exists()) appDir.mkdirs()
            appDir?.absolutePath ?: dir.absolutePath
        }
    } catch (_: Exception) {
        dir.absolutePath
    }
}

actual fun saveMusicStoragePath(path: String) {
    AppContextHolder.saveStoragePath(path)
}

actual fun loadMusicStoragePath(): String? {
    return AppContextHolder.loadStoragePath()
}

internal actual fun getAppPrivateCacheDir(): String? = runCatching {
    AppContextHolder.appContext.filesDir.absolutePath
}.getOrNull()
