package com.osorio.freemanga

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/** Keep the last startup error on this device so the recovery screen can display it. */
class FreeMangaApplication : Application() {
    @Volatile private var opening = false
    private val report by lazy { AtomicFile(File(filesDir, "startup-error.txt")) }

    override fun onCreate() {
        super.onCreate()
        val androidHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (opening) writeReport(error)
            } finally {
                androidHandler?.uncaughtException(thread, error)
            }
        }
    }

    internal fun opening() { opening = true }

    internal fun opened() {
        opening = false
        report.delete()
    }

    internal fun startupError(): String? = try {
        String(report.readFully(), StandardCharsets.UTF_8)
    } catch (_: IOException) {
        null
    }

    internal fun recentlyCrashed(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val manager = getSystemService(ActivityManager::class.java) ?: return false
        val exit = try {
            manager.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()
        } catch (_: RuntimeException) {
            null
        } ?: return false
        return System.currentTimeMillis() - exit.timestamp in 0..TimeUnit.HOURS.toMillis(1) &&
            exit.reason in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)
    }

    private fun writeReport(error: Throwable) {
        val output = try {
            report.startWrite()
        } catch (_: IOException) {
            return
        }
        try {
            val version = packageManager.getPackageInfo(packageName, 0).let {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
            }
            val details = buildString {
                appendLine("FreeManga $version · Android ${Build.VERSION.RELEASE}")
                var cause: Throwable? = error
                repeat(4) {
                    val failure = cause ?: return@repeat
                    appendLine(failure.javaClass.name)
                    failure.stackTrace.take(24).forEach { frame -> appendLine("  at $frame") }
                    cause = failure.cause?.takeIf { it !== failure }
                }
            }
            output.write(details.toByteArray(StandardCharsets.UTF_8))
            report.finishWrite(output)
        } catch (_: Exception) {
            report.failWrite(output)
        }
    }
}
