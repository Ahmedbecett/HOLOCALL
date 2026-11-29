package com.holocall.app.util

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holocall.design.theme.HolocallTheme

/**
 * Shows the saved crash report in monospace with a one-tap share button —
 * the user sends the report through ANY app (WhatsApp / Telegram / email…)
 * so the exact device-only crash reaches the developer.
 *
 * Deliberately NOT Hilt-injected: it must render even when DI is broken.
 */
class CrashReportActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val report = try {
            val file = CrashCatcher.reportFile(this)
            if (file.exists()) file.readText() else "No crash report found."
        } catch (t: Throwable) {
            "Could not read the crash report: ${t.message}"
        }

        setContent {
            HolocallTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val scroll = rememberScrollState()
                    var sharedReport by remember { mutableStateOf(report) }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            "HOLOCALL — تقرير العطل",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            "شارك التقرير التالي مع فريق التطوير لتحديد سبب العطل بدقة.",
                            style = MaterialTheme.typography.bodySmall,
                        )

                        Text(
                            sharedReport,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(scroll),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = {
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "HOLOCALL crash report")
                                        putExtra(Intent.EXTRA_TEXT, sharedReport)
                                    }
                                    startActivity(
                                        Intent.createChooser(send, "Share crash report"),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("مشاركة التقرير")
                            }
                            OutlinedButton(
                                onClick = {
                                    try {
                                        CrashCatcher.reportFile(this@CrashReportActivity).delete()
                                    } catch (_: Throwable) {
                                    }
                                    startActivity(
                                        Intent(this@CrashReportActivity, com.holocall.app.presentation.MainActivity::class.java),
                                    )
                                    finish()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("حذف ومتابعة")
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}
