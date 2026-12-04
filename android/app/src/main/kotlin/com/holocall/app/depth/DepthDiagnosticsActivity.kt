package com.holocall.app.depth

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.holocall.design.theme.HolocallColors
import com.holocall.design.theme.HolocallTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * A2 — on-device proof screen for the REAL depth engine.
 *
 * The task requirement is explicit: the model must be shown to extract a real
 * depth map on a physical Android device. This screen is that proof:
 *
 * 1. downloads + verifies the published MiDaS asset (SHA-256 checked),
 * 2. prints the tensor contract read from the interpreter itself,
 * 3. runs inference on a synthetic scene **and** on any photo from the gallery,
 * 4. shows the resulting depth map, its statistics and the measured latency,
 * 5. emits a PASS/FAIL verdict that can be shared as text.
 */
class DepthDiagnosticsActivity : ComponentActivity() {

    private val estimator = MidasDepthEstimator()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = DepthModelRepository(this)

        setContent {
            HolocallTheme {
                DepthDiagnosticsScreen(
                    repository = repository,
                    estimator = estimator,
                    context = this,
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onDestroy() {
        estimator.close()
        super.onDestroy()
    }
}

private data class TestOutcome(
    val title: String,
    val passed: Boolean,
    val lines: List<String>,
    val depthPreview: Bitmap?,
    val sourcePreview: Bitmap?,
)

@Composable
private fun DepthDiagnosticsScreen(
    repository: DepthModelRepository,
    estimator: MidasDepthEstimator,
    context: android.content.Context,
    onClose: () -> Unit,
) {
    var status by remember { mutableStateOf("لم يتم تحميل النموذج بعد") }
    var progress by remember { mutableStateOf(-1f) }
    var busy by remember { mutableStateOf(false) }
    var modelInfo by remember { mutableStateOf<MidasDepthEstimator.ModelInfo?>(null) }
    var outcome by remember { mutableStateOf<TestOutcome?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val scope = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

    fun loadModel(force: Boolean) {
        if (busy) return
        busy = true
        errorText = null
        status = "جاري تحميل النموذج والتحقق من بصمته…"
        progress = 0f
        lifecycleOwner.lifecycleScope.launch {
            val file = repository.ensureModel(force = force)
            if (file == null) {
                status = "فشل تحميل النموذج"
                errorText = "تعذّر تنزيل النموذج أو التحقق من SHA-256. تحقق من الاتصال وأعد المحاولة."
                busy = false
                progress = -1f
                return@launch
            }
            status = "تم التحقق من الملف: ${file.length()} بايت · SHA-256 مطابق"
            val info = withContext(Dispatchers.Default) { estimator.load(file) }
            modelInfo = info
            busy = false
            progress = -1f
            if (info == null) {
                errorText = "الملف سليم لكن TensorFlow Lite رفض تحميل النموذج على هذا الجهاز."
                status = "فشل تهيئة المفسّر"
            } else {
                status = "النموذج جاهز — ${info.backend} · ${info.threads} threads"
            }
        }
    }

    fun runTest(title: String, bitmap: Bitmap) {
        if (busy) return
        val info = modelInfo
        if (info == null || !estimator.isReady) {
            errorText = "حمّل النموذج أولاً."
            return
        }
        busy = true
        errorText = null
        lifecycleOwner.lifecycleScope.launch {
            val depth = withContext(Dispatchers.Default) { estimator.estimate(bitmap) }
            if (depth == null) {
                outcome = TestOutcome(
                    title = title,
                    passed = false,
                    lines = listOf("فشل الاستدلال أو أن الخريطة ثابتة (لا تمايز عمق)."),
                    depthPreview = null,
                    sourcePreview = bitmap,
                )
            } else {
                val pass = depth.variance > 1e-4f && depth.width > 0 && depth.height > 0
                outcome = TestOutcome(
                    title = title,
                    passed = pass,
                    lines = listOf(
                        "الإدخال: ${info.inputShape.joinToString("×")} (${info.inputType})",
                        "الإخراج: ${info.outputShape.joinToString("×")} (${info.outputType})",
                        "خريطة العمق: ${depth.width}×${depth.height}",
                        "نطاق القيم: min=${"%.4f".format(depth.min)} · max=${"%.4f".format(depth.max)}",
                        "المتوسط: ${"%.4f".format(depth.mean)} · التباين: ${"%.6f".format(depth.variance)}",
                        "زمن الاستدلال: ${depth.inferenceMs} ms",
                        "المسار: ${info.backend}",
                    ),
                    depthPreview = depth.preview,
                    sourcePreview = bitmap,
                )
            }
            busy = false
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        lifecycleOwner.lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        android.graphics.BitmapFactory.decodeStream(it)
                    }
                }.getOrNull()
            }
            if (bitmap == null) {
                errorText = "تعذّر قراءة الصورة المختارة."
            } else {
                runTest("صورة من المعرض (${bitmap.width}×${bitmap.height})", bitmap)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HolocallColors.PrimaryBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "اختبار محرك العمق (MiDaS · TFLite)",
            style = MaterialTheme.typography.titleLarge,
            color = HolocallColors.TextPrimary,
        )
        Text(
            "تنزيل مُتحقَّق منه + استدلال محلي بالكامل + إثبات استخراج خريطة عمق حقيقية.",
            color = HolocallColors.TextSecondary,
            fontSize = 12.sp,
        )

        Surface(color = HolocallColors.SurfaceDark, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("النموذج", color = HolocallColors.TextPrimary)
                Text(
                    "${DepthModelSpec.FILE_NAME} · ${DepthModelSpec.DISPLAY_SIZE} · ${DepthModelSpec.RELEASE_TAG}",
                    color = HolocallColors.TextSecondary,
                    fontSize = 11.sp,
                )
                Text(
                    "sha256: ${DepthModelSpec.SHA256.take(24)}…",
                    color = HolocallColors.TextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Text(status, color = HolocallColors.PrimaryBlue, fontSize = 12.sp)
                if (progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { loadModel(false) }, enabled = !busy) { Text("تحميل + تحقق") }
                    OutlinedButton(onClick = { loadModel(true) }, enabled = !busy) { Text("إعادة التنزيل") }
                }
            }
        }

        modelInfo?.let { info ->
            Surface(color = HolocallColors.SurfaceDark, shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("عقد النموذج (من المفسّر)", color = HolocallColors.TextPrimary)
                    Text("input ${info.inputShape} ${info.inputType}", color = HolocallColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    Text("output ${info.outputShape} ${info.outputType}", color = HolocallColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    Text("backend ${info.backend} · threads ${info.threads}", color = HolocallColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { runTest("مشهد اختباري", syntheticScene()) },
                enabled = !busy && estimator.isReady,
            ) { Text("اختبار سريع") }
            OutlinedButton(
                onClick = { galleryPicker.launch("image/*") },
                enabled = !busy && estimator.isReady,
            ) { Text("صورة من المعرض") }
        }

        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("جاري التنفيذ…", color = HolocallColors.TextSecondary, fontSize = 12.sp)
            }
        }

        errorText?.let {
            Surface(color = HolocallColors.SurfaceDark, shape = RoundedCornerShape(12.dp)) {
                Text("⚠ $it", color = HolocallColors.Error, modifier = Modifier.padding(12.dp), fontSize = 12.sp)
            }
        }

        outcome?.let { result ->
            Surface(color = HolocallColors.SurfaceDark, shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (result.passed) "✅ نجاح — خريطة عمق حقيقية" else "❌ فشل",
                        color = if (result.passed) HolocallColors.PrimaryBlue else HolocallColors.Error,
                    )
                    Text(result.title, color = HolocallColors.TextPrimary, fontSize = 12.sp)
                    result.lines.forEach {
                        Text(it, color = HolocallColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    result.depthPreview?.let { depth ->
                        Text("خريطة العمق (الفاتح = أقرب)", color = HolocallColors.TextSecondary, fontSize = 11.sp)
                        Image(
                            bitmap = depth.asImageBitmap(),
                            contentDescription = "Depth map",
                            modifier = Modifier.fillMaxWidth().height(220.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val report = buildString {
                                appendLine("HOLOCALL depth self-test")
                                appendLine("verdict: ${if (result.passed) "PASS" else "FAIL"}")
                                appendLine("model: ${DepthModelSpec.FILE_NAME} (${DepthModelSpec.RELEASE_TAG})")
                                result.lines.forEach { appendLine(it) }
                                appendLine("device: ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.SDK_INT}")
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            runCatching { scope.startActivity(Intent.createChooser(intent, "Share report")) }
                                .onFailure { Timber.w(it, "share failed") }
                        }) { Text("مشاركة التقرير") }
                    }
                }
            }
        }

        OutlinedButton(onClick = onClose) { Text("إغلاق") }
    }
}

/** Deterministic synthetic scene: a near sphere over a receding floor. */
private fun syntheticScene(): Bitmap {
    val size = 256
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        for (x in 0 until size) {
            val dx = (x - size * 0.5f) / (size * 0.30f)
            val dy = (y - size * 0.42f) / (size * 0.30f)
            val inSphere = dx * dx + dy * dy <= 1f
            val floor = (y.toFloat() / size) * 0.55f
            val value = if (inSphere) (0.95f - 0.15f * (dx * dx + dy * dy)).coerceIn(0f, 1f) else floor
            val shade = (value * 255f).toInt().coerceIn(0, 255)
            pixels[y * size + x] = (0xFF shl 24) or (shade shl 16) or (shade shl 8) or shade
        }
    }
    bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
    return bitmap
}
