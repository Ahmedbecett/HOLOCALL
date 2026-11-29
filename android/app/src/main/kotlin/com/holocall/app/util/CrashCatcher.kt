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
 * Layered bring-up diagnostics (v1.0.3).
 *
 * Problem being solved: on the user's device the app dies instantly and no
 * Java exception was ever captured. Layers:
 *
 *  1. [StartupCatcherProvider] (initOrder=100) installs the handler BEFORE
 *     any other ContentProvider (Firebase runs at the default order 0) — so
 *     even a provider-init crash is captured.
 *  2. [install] wraps the default UncaughtExceptionHandler: full report
 *     saved, then the system dialog/kill proceeds normally.
 *  3. Death markers: boot/UI timestamps detect "process died before
 *     reaching the UI" (native kill / hard kill with NO Java throwable) and
 *     synthesize a report for it.
 *  4. [CrashReportActivity] is plain classic Views (NO Compose, NO Hilt) so
 *     it renders even when Compose/DI is what's broken; MainActivity checks
 *     for a report BEFORE super.onCreate() — before its own Hilt injection.
 */
object CrashCatcher {

    private const val REPORT_FILE = "last-crash.txt"
    private const val BOOT_FILE = "boot-marker.txt"
    private const val UI_FILE = "ui-marker.txt"

    @Volatile
    private var installed = false

    private fun dir(context: Context): File =
        context.getExternalFilesDir(null) ?: context.filesDir

    fun reportFile(context: Context): File = File(dir(context), REPORT_FILE)
    private fun bootFile(context: Context): File = File(dir(context), BOOT_FILE)
    private fun uiFile(context: Context): File = File(dir(context), UI_FILE)

    /** Install FIRST (from the startup provider) — idempotent. */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                reportFile(appContext).writeText(buildReport(appContext, thread, throwable))
            } catch (_: Throwable) {
                // Never let the reporter itself crash.
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
        Timber.d("CrashCatcher installed")
    }

    /**
     * Called by the startup provider on every process start (BEFORE Firebase
     * and Hilt). Detects a previous session that died before reaching the UI
     * and synthesizes a report for it.
     */
    fun onProcessStart(context: Context) {
        try {
            val appContext = context.applicationContext
            val lastBoot = bootFile(appContext).takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
            val lastUi = uiFile(appContext).takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
            val report = reportFile(appContext)
            val diedBeforeUi = lastBoot != null && (lastUi == null || lastUi < lastBoot)
            val hasRealReport = report.exists() && report.length() > 0L

            if (diedBeforeUi && !hasRealReport) {
                report.writeText(
                    buildSyntheticReport(
                        appContext,
                        "Previous session (started " +
                            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(lastBoot ?: 0L)) +
                            ") died before reaching any UI with NO Java exception captured.\n" +
                            "Likely causes: native crash, provider-init hard kill, or system kill.\n" +
                            "This report was synthesized by the boot/UI death markers.",
                    ),
                )
            }
            bootFile(appContext).writeText(System.currentTimeMillis().toString())
        } catch (_: Throwable) {
        }
    }

    /** Called from MainActivity.onCreate — the UI was reached. */
    fun markUiReached(context: Context) {
        try {
            uiFile(context.applicationContext).writeText(System.currentTimeMillis().toString())
        } catch (_: Throwable) {
        }
    }

    /** A report is waiting to be shown (real crash or synthesized death). */
    fun hasFreshReport(context: Context): Boolean =
        try {
            reportFile(context).exists() && reportFile(context).length() > 0L
        } catch (_: Throwable) {
            false
        }

    fun clearReport(context: Context) {
        try {
            reportFile(context).delete()
        } catch (_: Throwable) {
        }
    }

    /** Open the report screen (backup path — MainActivity is the reliable one). */
    fun launchReportIfPresent(context: Context) {
        if (!hasFreshReport(context)) return
        try {
            context.startActivity(
                Intent(context, CrashReportActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        } catch (t: Throwable) {
            Timber.w(t, "Could not launch crash report screen")
        }
    }

    private fun header(context: Context): String {
        val appContext = context.applicationContext
        return StringBuilder()
            .appendLine("=== HOLOCALL CRASH REPORT ===")
            .appendLine(
                "time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
            )
            .appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            .appendLine("android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            .appendLine("abi: ${Build.SUPPORTED_ABIS.joinToString()}")
            .appendLine(
                "app: " + try {
                    appContext.packageManager
                        .getPackageInfo(appContext.packageName, 0).versionName
                } catch (_: Throwable) {
                    "?"
                },
            )
            .toString()
    }

    private fun buildSyntheticReport(context: Context, explanation: String): String =
        header(context) + "\n" + explanation + "\n"

    fun buildReport(context: Context, thread: Thread, throwable: Throwable): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val report = StringBuilder(header(context))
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
