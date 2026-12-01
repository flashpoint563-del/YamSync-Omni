package io.github.audiz.auto

import android.util.Log
import io.github.audiz.util.AppLogger

/**
 * Централизованный логгер Android Auto и MediaLibraryService.
 * Дублирует события в Android Logcat (тег YamSyncAuto) и во встроенный AppLogger (LogsDialog + файл).
 */
object AutoLogger {
    private const val LOGCAT_TAG = "YamSyncAuto"
    private const val APP_TAG = "AndroidAuto"

    fun d(area: String, message: String) {
        val formatted = "[$area] $message"
        Log.d(LOGCAT_TAG, formatted)
        AppLogger.d(APP_TAG, formatted)
    }

    fun i(area: String, message: String) {
        val formatted = "[$area] $message"
        Log.i(LOGCAT_TAG, formatted)
        AppLogger.i(APP_TAG, formatted)
    }

    fun w(area: String, message: String) {
        val formatted = "[$area] $message"
        Log.w(LOGCAT_TAG, formatted)
        AppLogger.w(APP_TAG, formatted)
    }

    fun e(area: String, message: String, throwable: Throwable? = null) {
        val formatted = "[$area] $message"
        if (throwable != null) {
            Log.e(LOGCAT_TAG, formatted, throwable)
        } else {
            Log.e(LOGCAT_TAG, formatted)
        }
        AppLogger.e(APP_TAG, formatted, throwable)
    }
}
