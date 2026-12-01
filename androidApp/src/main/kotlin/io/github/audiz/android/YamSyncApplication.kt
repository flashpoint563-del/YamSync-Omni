package io.github.audiz.android

import android.app.Application
import android.content.Context
import io.github.audiz.AppContextHolder
import io.github.audiz.auto.AutoLogger
import io.github.audiz.util.AppLogger
import java.io.File
import java.util.Date
import kotlin.concurrent.Volatile

internal object CrashHandlerInstaller {
    @Volatile
    private var installed = false

    fun installIfNeeded(context: Context) {
        val appCtx = AppContextHolder.ensureInitialized(context)
        if (installed) return
        synchronized(this) {
            if (installed) return
            val crashFile = File(appCtx.filesDir, "crash_log.txt")
            if (crashFile.exists()) {
                try {
                    val prevCrash = crashFile.readText()
                    if (prevCrash.isNotBlank()) {
                        AppLogger.e("CrashHandler", "Предыдущее аварийное завершение:\n$prevCrash")
                    }
                } catch (_: Throwable) {}
            }

            val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    val stackTrace = throwable.stackTraceToString()
                    System.err.println("CRITICAL UNCAUGHT EXCEPTION on thread ${thread.name}: $stackTrace")
                    AppLogger.e("CrashHandler", "Критическая ошибка на потоке ${thread.name}", throwable)
                    crashFile.writeText("Time: ${Date()}\nThread: ${thread.name}\n$stackTrace\n")
                } catch (_: Throwable) {}
                originalHandler?.uncaughtException(thread, throwable)
            }
            installed = true
        }
    }
}

class YamSyncApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContextHolder.ensureInitialized(this)
        CrashHandlerInstaller.installIfNeeded(this)
        AutoLogger.i("App", "YamSyncApplication.onCreate()")
    }
}
