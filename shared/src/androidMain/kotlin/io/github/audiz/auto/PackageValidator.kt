package io.github.audiz.auto

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import java.security.MessageDigest

/**
 * Проверка прав доступа внешних контроллеров и браузеров (Android Auto, Assistant, Bluetooth, System UI)
 * к MediaLibrarySession YamSync.
 */
object PackageValidator {

    data class ValidationDecision(
        val allowed: Boolean,
        val reason: String
    )

    private val BLUETOOTH_PACKAGES = setOf(
        "com.android.bluetooth",
        "com.google.android.bluetooth"
    )

    private val SYSTEM_PACKAGES = setOf(
        "android",
        "com.android.systemui"
    )

    /**
     * Известные доверенные клиенты Android Auto, AAOS, Google Assistant, Wear OS и Media3 тестовых утилит.
     */
    private val KNOWN_MEDIA_CLIENTS = setOf(
        "com.google.android.projection.gearhead", // Android Auto
        "com.google.android.carassistant",        // Assistant in Android Auto
        "com.google.android.googlequicksearchbox", // Google Assistant / Search
        "com.google.android.apps.searchlite",
        "com.google.android.apps.automotive.templates.host",
        "com.android.car.media",                  // Android Automotive OS Media Center
        "com.google.android.wearable.app",        // Wear OS companion
        "com.google.android.mediashell",
        "androidx.media3.test.session",
        "androidx.media3.session.demo",
        "com.example.android.mediabrowserservice"
    )

    private val LEGACY_INTERNAL_CONTROLLERS = setOf(
        "android.media.session.MediaController",
        "android.media.browse.MediaBrowserService",
        "android.intent.action.MEDIA_BUTTON"
    )

    /**
     * Чистая (unit-testable) проверка клиента по метаданным пакета и UID.
     */
    fun evaluateCaller(
        packageName: String?,
        uid: Int,
        myUid: Int,
        myPackageName: String,
        isSystemOrUpdatedSystemApp: Boolean,
        isDebuggableBuild: Boolean,
        hasSignatureMatchWithSelf: Boolean = false
    ): ValidationDecision {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) {
            return ValidationDecision(allowed = false, reason = "empty_package")
        }

        if (uid < 0 && pkg in LEGACY_INTERNAL_CONTROLLERS) {
            return ValidationDecision(allowed = true, reason = "legacy_internal_controller")
        }

        if (uid == myUid || pkg == myPackageName || hasSignatureMatchWithSelf) {
            return ValidationDecision(allowed = true, reason = "own_app")
        }

        if (uid == Process.SYSTEM_UID || pkg in SYSTEM_PACKAGES) {
            return ValidationDecision(allowed = true, reason = "system_uid_or_ui")
        }

        // Bluetooth UID = 1002
        if (uid == 1002 || pkg in BLUETOOTH_PACKAGES) {
            return ValidationDecision(allowed = true, reason = "bluetooth")
        }

        if (pkg in KNOWN_MEDIA_CLIENTS) {
            if (isSystemOrUpdatedSystemApp || isDebuggableBuild || pkg == "com.google.android.projection.gearhead" || pkg == "com.google.android.googlequicksearchbox") {
                return ValidationDecision(allowed = true, reason = "known_media_client")
            }
        }

        if (isDebuggableBuild && (pkg.startsWith("com.google.android.") || pkg.startsWith("androidx.media"))) {
            return ValidationDecision(allowed = true, reason = "debuggable_google_or_media_test")
        }

        return ValidationDecision(allowed = false, reason = "untrusted_caller")
    }

    fun isCallerAllowed(context: Context, packageName: String?, uid: Int): ValidationDecision {
        val pkg = packageName?.trim().orEmpty()
        val myUid = Process.myUid()
        val myPackageName = context.packageName
        val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

        var isSystemApp = false
        var sameSig = false
        if (pkg.isNotEmpty()) {
            try {
                val pm = context.packageManager
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
                isSystemApp = (appInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                sameSig = pm.checkSignatures(myPackageName, pkg) == PackageManager.SIGNATURE_MATCH
            } catch (_: Throwable) {
            }
        }

        val decision = evaluateCaller(
            packageName = pkg,
            uid = uid,
            myUid = myUid,
            myPackageName = myPackageName,
            isSystemOrUpdatedSystemApp = isSystemApp,
            isDebuggableBuild = isDebuggable,
            hasSignatureMatchWithSelf = sameSig
        )

        val logMsg = "Caller check: pkg='$pkg', uid=$uid, allowed=${decision.allowed}, reason=${decision.reason}, system=$isSystemApp, debug=$isDebuggable"
        if (decision.allowed) {
            AutoLogger.d("PackageValidator", logMsg)
        } else {
            AutoLogger.w("PackageValidator", logMsg)
        }
        return decision
    }

    @Suppress("unused")
    internal fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
