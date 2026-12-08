package io.github.audiz

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.IntentSender
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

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

@Suppress("DEPRECATION")
internal actual suspend fun confirmExternalAudioDeletion(path: String): Boolean? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return withContext(Dispatchers.IO) {
        val resolver = AppContextHolder.appContext.contentResolver
        val file = File(path).canonicalFile
        val audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.query(
            audio,
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.MediaColumns.VOLUME_NAME),
            "${MediaStore.MediaColumns.DATA} = ?",
            arrayOf(file.path),
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val volume = cursor.getString(1)
            ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(volume), cursor.getLong(0))
        } ?: return@withContext null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val request = MediaStore.createDeleteRequest(resolver, listOf(uri))
            return@withContext AndroidAudioDeletionBridge.request(request.intentSender)
        }

        try {
            if (resolver.delete(uri, null, null) > 0) true else null
        } catch (e: RecoverableSecurityException) {
            when (AndroidAudioDeletionBridge.request(e.userAction.actionIntent.intentSender)) {
                true -> if (resolver.delete(uri, null, null) > 0) true else null
                false -> false
                null -> null
            }
        }
    }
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
