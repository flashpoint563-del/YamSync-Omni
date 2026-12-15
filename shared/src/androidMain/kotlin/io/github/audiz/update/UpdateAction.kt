package io.github.audiz.update

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

@Suppress("DEPRECATION")
@Composable
internal actual fun rememberUpdateAction(update: UpdateInfo): () -> Unit {
    val context = LocalContext.current
    val pm = context.packageManager
    val id = context.packageName
    val directory = File(context.cacheDir, "updates")
    val download = downloadAction(update, directory, "apk", validate = { file, version ->
        val installed = pm.getPackageInfo(id, PackageManager.GET_SIGNATURES)
        val apk = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
            ?: error("Не удалось прочитать APK")
        check(apk.packageName == id && apk.versionName == version &&
            PackageInfoCompat.getLongVersionCode(apk) > PackageInfoCompat.getLongVersionCode(installed)
        ) { "APK не подходит для обновления этой версии" }
        check(!apk.signatures.isNullOrEmpty() &&
            apk.signatures?.toSet() == installed.signatures?.toSet()
        ) { "Подпись APK отличается от установленной. Обновление поверх этой сборки невозможно." }
        directory.listFiles()?.filter { it != file && it.extension == "apk" }?.forEach { it.delete() }
    }) { file ->
        val uri = FileProvider.getUriForFile(context, "$id.fileprovider", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
    fun allowed() = Build.VERSION.SDK_INT < 26 || pm.canRequestPackageInstalls()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (allowed()) download()
        else Toast.makeText(context, "Установка обновлений не разрешена", Toast.LENGTH_LONG).show()
    }
    return {
        if (allowed()) download()
        else try {
            permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$id")))
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "Откройте настройки установки приложений", Toast.LENGTH_LONG).show()
        }
    }
}
