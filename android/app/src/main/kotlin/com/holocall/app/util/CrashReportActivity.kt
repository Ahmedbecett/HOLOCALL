package com.holocall.app.util

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Shows the saved crash report with a one-tap share button.
 *
 * DELIBERATELY built with classic Views only — no Compose, no Hilt, no
 * injected members. If Compose or DI is what crashes the app, this screen
 * still renders and the user can still send us the exact report.
 */
class CrashReportActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val report = try {
            val file = CrashCatcher.reportFile(this)
            if (file.exists()) file.readText() else "No crash report found."
        } catch (t: Throwable) {
            "Could not read the crash report: ${t.message}"
        }

        val title = TextView(this).apply {
            text = "HOLOCALL — تقرير العطل"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 8)
        }

        val subtitle = TextView(this).apply {
            text = "شارك التقرير التالي مع فريق التطوير لمعرفة سبب العطل بدقة."
            textSize = 13f
            setTextColor(Color.rgb(170, 178, 200))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
        }

        val reportView = TextView(this).apply {
            text = report
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
        }

        val scroller = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(14, 18, 30))
            addView(reportView)
        }

        val shareButton = Button(this).apply {
            text = "مشاركة التقرير"
            setOnClickListener {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "HOLOCALL crash report")
                    putExtra(Intent.EXTRA_TEXT, report)
                }
                startActivity(Intent.createChooser(send, "Share crash report"))
            }
        }

        val continueButton = Button(this).apply {
            text = "حذف ومتابعة"
            setOnClickListener {
                CrashCatcher.clearReport(this@CrashReportActivity)
                startActivity(
                    Intent(this@CrashReportActivity, com.holocall.app.presentation.MainActivity::class.java),
                )
                finish()
            }
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 8, 16, 16)
            gravity = Gravity.CENTER
            addView(shareButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(continueButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(9, 11, 18))
            addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(subtitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        setContentView(root)
    }
}
