package com.holocall.app.util

import android.content.Context
import android.content.Intent
import android.os.Build
import timber.log.Timber
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase: bring-up diagnostics.
 *
 * Catches every uncaught exception, saves a full report (device, Android
 * version, stack trace + all causes) and lets [CrashReportActivity] show /
 * share it on the next launch — so a device-only crash reaches the developer
 * as text, without ADB.
 *
 * Works even when Hilt is broken: [CrashReportActivity] is NOT
 * @AndroidEntryPoint (plain ComponentActivity, no injected members).
 */
object CrashCatcher {

    private const val REPORT_FILE = "last-crash.txt"

    fun reportFile(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, REPORT_FILE)

    /** Install FIRST in Application.onCreate — before anything that can crash. */
    fun install(context: Context) {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                reportFile(context).writeText(buildReport(context, thread, throwable))
            } catch (_: Throwable) {
                // Last-resort: never let the reporter itself crash.
            }
            // Let the system show the standard crash dialog + kill the process.
            defaultHandler?.uncaughtException(thread, throwable)
        }
        Timber.d("CrashCatcher installed")
    }

    /** Open the report screen (if a crash was saved) at process start. */
    fun launchReportIfPresent(context: Context) {
        val file = reportFile(context)
        if (!file.exists() || file.length() == 0L) return
        try {
            context.startActivity(
                Intent(context, CrashReportActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        } catch (t: Throwable) {
            Timber.w(t, "Could not launch crash report screen")
        }
    }

    fun buildReport(context: Context, thread: Thread, throwable: Throwable): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val report = StringBuilder()
        report.appendLine("=== HOLOCALL CRASH REPORT ===")
        report.appendLine("time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
        report.appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        report.appendLine("android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        report.appendLine("app: ${try { context.packageManager.getPackageInfo(context.packageName, 0).versionName } catch (_: Throwable) { "?" }}")
        report.appendLine("thread: ${thread.name}")
        report.appendLine()
        report.appendLine(sw.toString())
        var cause = throwable.cause
        var depth = 0
        while (cause != null && depth < 8) {
            report.appendLine("---- CAUSED BY (level ${++depth}) ----")
            val cw = StringWriter()
            cause.printStackTrace(PrintWriter(cw))
            report.appendLine(cw.toString())
            cause = cause.cause
        }
        return report.toString()
    }
}
