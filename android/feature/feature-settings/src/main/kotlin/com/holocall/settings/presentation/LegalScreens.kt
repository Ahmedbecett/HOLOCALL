package com.holocall.settings.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.holocall.design.theme.HolocallColors

/**
 * The legal / informational pages behind Settings.
 *
 * These used to be rows with `onClick = { /* Navigate */ }` — buttons that did
 * nothing. They are real screens now, and the text below describes what this
 * app actually does (consent-gated 3D presence, on-device segmentation, no
 * recording), so it can be shipped as-is.
 */
private const val POLICY_VERSION = "1.0"
private const val POLICY_DATE = "2026-12-04"
private const val SUPPORT_EMAIL = "support@holocall.app"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LegalScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, color = HolocallColors.TextPrimary, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = HolocallColors.PrimaryBackground),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { content() }
    }
}

@Composable
private fun LegalHeading(text: String) {
    Text(text, color = HolocallColors.TextPrimary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun LegalBody(text: String) {
    Text(text, color = HolocallColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun LegalBullets(items: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            Row(verticalAlignment = Alignment.Top) {
                Text("•", color = HolocallColors.PrimaryBlue, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(item, color = HolocallColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit) {
    LegalScaffold("سياسة الخصوصية · Privacy Policy", onBack) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Policy, contentDescription = null, tint = HolocallColors.PrimaryBlue, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "الإصدار $POLICY_VERSION · $POLICY_DATE",
                color = HolocallColors.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
            )
        }

        LegalHeading("ما نجمعه")
        LegalBullets(
            listOf(
                "بيانات الحساب: اسم المستخدم، الاسم الظاهر، البريد الإلكتروني، كلمة المرور مُشفّرة (hash) — لا نحفظ كلمة المرور نفسها.",
                "المحادثات والأصدقاء: الرسائل التي ترسلها، قائمة الأصدقاء، وطلبات الصداقة — لأنها جوهر الخدمة.",
                "المكالمات: بيانات وصفية فقط (من، إلى، الوقت، المدة، الحالة). لا نسجّل الصوت ولا الفيديو.",
                "الحضور ثلاثي الأبعاد: تحويل الخلفية إلى شفافة يحدث على هاتفك. صورة الشخص المقطوعة تُرسل للطرف الآخر عبر مكالمة WebRTC المشفّرة، بموافقتك الصريحة وفي أثناء المكالمة فقط.",
                "بيانات الأجهزة (اختيارية، تتحكم بها في الإعدادات): الطراز، إصدار أندرويد، مستوى البطارية — تظهر للطرف الآخر أثناء المكالمة فقط إن فعّلتها.",
            ),
        )

        LegalHeading("ما لا نفعله")
        LegalBullets(
            listOf(
                "لا نسجّل مكالماتك ولا نبثّها لطرف ثالث.",
                "لا نبني نموذجًا ثلاثي الأبعاد لشخص دون موافقته، ولا نعرض شخصًا حقيقيًا قبل موافقته (presence-consent).",
                "لا نبيع بياناتك ولا نستخدمها لإعلانات.",
            ),
        )

        LegalHeading("الأذونات ولماذا")
        LegalBullets(
            listOf(
                "الكاميرا والميكروفون: للمكالمات وميزة الحضور فقط.",
                "الإشعارات: لتنبيهك بالمكالمات والرسائل.",
                "لا نطلب جهات الاتصال ولا الموقع.",
            ),
        )

        LegalHeading("مدة الاحتفاظ والحذف")
        LegalBody(
            "تبقى رسائلك حتى تحذفها أو تحذف حسابك. حذف الحساب من الإعدادات يوقف الحساب فورًا ويحذف بياناته " +
                "الشخصية، مع الاحتفاظ بما يفرضه القانون (سجلات أمنية مجهولة الهوية).",
        )

        LegalHeading("حقوقك")
        LegalBullets(
            listOf(
                "الوصول إلى بياناتك وتصحيحها من شاشة الحساب.",
                "سحب موافقة الحضور 3D في أي لحظة — تُلغى فورًا ويستمر الاتصال بالفيديو العادي.",
                "حذف الحساب نهائيًا من الإعدادات > حذف الحساب.",
                "طلب نسخة من بياناتك عبر $SUPPORT_EMAIL.",
            ),
        )

        HorizontalDivider(color = HolocallColors.SurfaceCard)
        LegalBody(
            "English summary: HOLOCALL stores your account data, chats and call metadata (never call audio/video). " +
                "Background removal for 3D presence runs on your phone; a peer's likeness is only rendered after their " +
                "explicit in-call consent, which they can withdraw at any time. No advertising, no data sale, no call recording.",
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TermsOfServiceScreen(onBack: () -> Unit) {
    LegalScaffold("شروط الخدمة · Terms of Service", onBack) {
        Text(
            "الإصدار $POLICY_VERSION · $POLICY_DATE",
            color = HolocallColors.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
        )
        LegalHeading("استخدام الخدمة")
        LegalBullets(
            listOf(
                "تحتاج حسابًا صحيحًا وعمرًا لا يقل عن 13 عامًا (أو السن القانوني في بلدك).",
                "أنت مسؤول عن سرية كلمة مرورك وعن النشاط الجاري على حسابك.",
                "يُمنع التحرش، انتحال الشخصية، نشر المحتوى غير القانوني، أو محاولة اختراق الخدمة.",
                "يُمنع تسجيل أو إعادة نشر مكالمة أو حضور شخص آخر دون موافقته.",
            ),
        )
        LegalHeading("المكالمات والحضور ثلاثي الأبعاد")
        LegalBullets(
            listOf(
                "الحضور ثلاثي الأبعاد ميزة اختيارية؛ لكل طرف رفضها، وتبقى المكالمة العادية تعمل.",
                "الخدمة قد تسقط ميزة العرض الحجمي عند ضعف الجهاز أو الشبكة دون التأثير على المكالمة.",
                "لا نضمن جودة الصوت/الفيديو عند ضعف الاتصال.",
            ),
        )
        LegalHeading("الحساب والإنهاء")
        LegalBullets(
            listOf(
                "يمكنك حذف حسابك في أي وقت من الإعدادات.",
                "يمكننا تعليق الحساب عند إساءة الاستخدام أو مخالفة هذه الشروط.",
            ),
        )
        LegalHeading("حدود المسؤولية")
        LegalBody(
            "تُقدَّم الخدمة «كما هي». لا نتحمل مسؤولية انقطاع الشبكة أو الأجهزة أو الأطراف الثالثة " +
                "(مزوّد الشبكة، خوادم WebRTC/TURN) خارج سيطرتنا.",
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
    val version = rememberVersionLabel()
    LegalScaffold("المساعدة والدعم · Help & Support", onBack) {
        LegalHeading("أسئلة شائعة")
        HelpItem(
            "لا يظهر الطرف الآخر بجسمه الكامل؟",
            "الحضور 3D يحتاج موافقة الطرف الآخر. إن رفضها أو لم يردّ، تُعرض مكالمة الفيديو العادية بملء الشاشة. " +
                "تأكد أيضًا أن الكاميرا تُظهر الجسم كاملًا (ابعد الهاتف قليلًا).",
        )
        HelpItem(
            "الصورة ضبابية أو بطيئة؟",
            "معالجة الخلفية تعمل على الهاتف بمعدل محدود لتوفير البطارية. على الأجهزة الضعيفة تنخفض الدقة تلقائيًا، " +
                "وتبقى المكالمة الطبيعية كما هي.",
        )
        HelpItem(
            "المكالمة لا تتصل؟",
            "تحقق من الشبكة ثم أعد المحاولة. التطبيق يستخدم STUN/TURN من خادمنا؛ إن كان الطرفان خلف شبكة مقيّدة " +
                "قد تحتاج شبكة أخرى.",
        )
        HelpItem(
            "كيف أحذف حسابي؟",
            "الإعدادات > منطقة الخطر > حذف الحساب. الحذف يوقف الحساب فورًا.",
        )
        HorizontalDivider(color = HolocallColors.SurfaceCard)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Email, contentDescription = null, tint = HolocallColors.PrimaryBlue, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            SelectionContainer {
                Text(SUPPORT_EMAIL, color = HolocallColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text("الإصدار $version", color = HolocallColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "عند الإبلاغ، أرسل وقت المشكلة ومعرّف المكالمة إن أمكن — لا ترسل كلمات المرور أبدًا.",
            color = HolocallColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun HelpItem(question: String, answer: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(question, color = HolocallColors.TextPrimary, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
        Text(answer, color = HolocallColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun rememberVersionLabel(): String {
    val context = LocalContext.current
    return androidx.compose.runtime.remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (android.os.Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            "${info.versionName} ($code)"
        }.getOrDefault("unknown")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    LegalScaffold("حول التطبيق · About", onBack) {
        Text("HOLOCALL", color = HolocallColors.TextPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
        Text("حضور بشري حقيقي ثلاثي الأبعاد", color = HolocallColors.TextSecondary)
        Text("الإصدار ${rememberVersionLabel()}", color = HolocallColors.TextSecondary, style = MaterialTheme.typography.bodySmall)

        LegalHeading("كيف يعمل العرض البشري")
        LegalBody(
            "تُفصل خلفية صورة الطرف الآخر على هاتفك (MediaPipe SelfieSegmenter، Apache-2.0)، وتُبنى صورة الشخص " +
                "بدقة عالية، ثم تُعرض على مسرح ثلاثي الأبعاد بإضاءة وظل طبيعيين. خريطة العمق (MiDaS، MIT) تُحسب " +
                "محليًا لإضافة إحساس بالحجم. لا يُرسل أي شيء إلى خادم للمعالجة.",
        )

        LegalHeading("مكوّنات مفتوحة المصدر")
        LegalBullets(
            listOf(
                "Google MediaPipe — Apache-2.0 (تقسيم الشخص، موديل مضمّن في التطبيق).",
                "WebRTC (webrtc-sdk) — BSD-3 (الصوت والفيديو نقطة لنقطة).",
                "Intel MiDaS — MIT (خريطة العمق على الجهاز).",
                "Jetpack Compose / AndroidX — Apache-2.0.",
                "ملف المجسّم man-in-t-shirt.glb — CC0-1.0 (grab3d.com).",
            ),
        )
        LegalHeading("بيانات البناء")
        LegalBody(
            "المسرح: محرك GLES2 أصلي داخل التطبيق (لا WebView، لا خادم رسم). " +
                "هذا البناء: ${rememberVersionLabel()}",
        )
        LegalHeading("الخصوصية")
        LegalBody("اقرأ سياسة الخصوصية من الإعدادات — لا إعلانات، لا بيع بيانات، لا تسجيل مكالمات.")
    }
}
