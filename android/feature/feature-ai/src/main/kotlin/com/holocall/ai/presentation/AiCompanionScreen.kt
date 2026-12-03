package com.holocall.ai.presentation

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.holocall.avatar.HologramAvatar
import com.holocall.avatar.ViewMode
import com.holocall.design.theme.HolocallColors

/**
 * SYSTEM A — the HOLOCALL AI digital human.
 *
 * This screen is deliberately a separate space from Contacts / Messages /
 * Calls: it shows a digital entity that belongs to HOLOCALL, never a real
 * person. SYSTEM B (real human 3D presence) happens inside a call and keeps
 * the peer's real face — the two are never mixed here.
 */
@Composable
fun AiCompanionScreen(
    onBack: () -> Unit,
    viewModel: AiCompanionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.startListening() else viewModel.dismissError()
    }

    LaunchedEffect(state.lines.size) {
        if (state.lines.isNotEmpty()) listState.animateScrollToItem(state.lines.lastIndex)
    }

    val persona = state.persona

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HolocallColors.PrimaryBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // ---------------- Header ----------------
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = HolocallColors.TextPrimary,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "HOLOCALL AI",
                    color = HolocallColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                )
                Text(
                    persona?.let { "${it.name} · ${it.tagline}" } ?: "شخصية رقمية",
                    color = HolocallColors.TextSecondary,
                    fontSize = 12.sp,
                )
            }
            Surface(
                color = HolocallColors.PrimaryPurple.copy(alpha = 0.18f),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    "AI",
                    color = HolocallColors.PrimaryPurple,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        // ---------------- Honest identity banner ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = HolocallColors.TextSecondary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "كيان رقمي تابع لـ HOLOCALL — ليس شخصًا حقيقيًا ولا يحل محل مكالمات أصدقائك",
                color = HolocallColors.TextSecondary,
                fontSize = 11.sp,
            )
        }

        // ---------------- Natural head motion (SYSTEM A) ----------------
        // The AI character breathes and moves its head while talking, driven by
        // the same real audio amplitude that drives the jaw. It is a slow sway,
        // not a cosmetic trick: the values go into the rig's head bone.
        val liveAmplitude by rememberUpdatedState(state.amplitude)
        var headYaw by remember { mutableStateOf(0f) }
        var headRoll by remember { mutableStateOf(0f) }
        LaunchedEffect(Unit) {
            val startedAt = System.nanoTime()
            while (true) {
                withFrameNanos { frame ->
                    val t = (frame - startedAt) / 1_000_000_000f
                    val energy = 0.3f + 0.7f * liveAmplitude.coerceIn(0f, 1f)
                    headYaw = (kotlin.math.sin(t * 0.9f) * 12f + kotlin.math.sin(t * 2.1f) * 4f) * energy
                    headRoll = kotlin.math.sin(t * 0.63f + 1.2f) * 6f * energy
                }
            }
        }

        // ---------------- 3D stage (real 3D mesh + audio-driven lips) ----------------
        var glError by remember { mutableStateOf<String?>(null) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(292.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(HolocallColors.SurfaceDark),
        ) {
            HologramAvatar(
                // A REAL rigged human body per companion (head, face, torso,
                // arms, legs) built by PersonaHumanoid — no GLB needed, no beam.
                modelUrl = null,
                personaId = (persona?.id ?: state.personaId).ifBlank { "NOVA" },
                // Real scanned person (man-in-t-shirt.glb, decimated + textured
                // for Android). The procedural persona body stays as the
                // fallback if this asset ever fails to load.
                scanAsset = "models/man-in-t-shirt-lite.glb",
                speaking = false, // amplitude drives the mouth below, not a fake toggle
                speakingLevel = state.amplitude,
                presenceYaw = headYaw,
                presenceRoll = headRoll,
                onStageFailure = { reason -> glError = reason },
                viewMode = ViewMode.FULL_BODY,
                backgroundStyle = persona?.palette ?: 0,
                autoRotate = true,
                effectsEnabled = true,
                modifier = Modifier.fillMaxSize(),
            )
            glError?.let { reason ->
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "تعذّر تشغيل محرك العرض 3D على هذا الجهاز",
                        color = HolocallColors.TextPrimary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        reason,
                        color = HolocallColors.TextSecondary,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "الشخصية تعمل بالصوت والنص — أرسل هذه الرسالة للدعم لإصلاح العرض",
                        color = HolocallColors.TextSecondary,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Row(
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Never advertise "ready" while the GL stage is down: the chip
                // used to say جاهز over a black rectangle.
                StageChip(
                    text = when {
                        glError != null -> "محرك العرض متوقف"
                        state.speaking && state.lipSyncActive -> "صوت + مزامنة شفاه"
                        else -> "جاهز"
                    },
                    color = when {
                        glError != null -> HolocallColors.Error
                        state.speaking -> HolocallColors.PrimaryBlue
                        else -> HolocallColors.Success
                    },
                )
                if (state.listening) {
                    StageChip(text = state.partialText.ifBlank { "يستمع…" }, color = HolocallColors.Warning)
                }
            }
            if (state.loadingPersonas) {
                CircularProgressIndicator(
                    color = HolocallColors.PrimaryBlue,
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                )
            }
        }

        // ---------------- Personas ----------------
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.personas, key = { it.id }) { item ->
                FilterChip(
                    selected = item.id == state.personaId,
                    onClick = { viewModel.selectPersona(item.id) },
                    label = { Text(item.name, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = HolocallColors.PrimaryPurple.copy(alpha = 0.30f),
                        labelColor = HolocallColors.TextSecondary,
                        selectedLabelColor = HolocallColors.TextPrimary,
                    ),
                )
            }
        }

        // ---------------- Transcript ----------------
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
        ) {
            items(state.lines, key = { it.id }) { line ->
                val fromUser = line.role == "user"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (fromUser) Arrangement.End else Arrangement.Start,
                ) {
                    Surface(
                        color = if (fromUser) HolocallColors.PrimaryBlue else HolocallColors.SurfaceCard,
                        shape = RoundedCornerShape(
                            topStart = 16.dp,
                            topEnd = 16.dp,
                            bottomStart = if (fromUser) 16.dp else 4.dp,
                            bottomEnd = if (fromUser) 4.dp else 16.dp,
                        ),
                        // Bubble hugs its text like a messenger: only long
                        // messages reach the maximum width.
                        modifier = Modifier.widthIn(max = 320.dp),
                    ) {
                        Text(
                            line.text,
                            color = if (fromUser) Color.White else HolocallColors.TextPrimary,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }

        // ---------------- Error / status ----------------
        state.error?.let { message ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    message,
                    color = HolocallColors.Error,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { viewModel.retryLast() }) {
                    Text("إعادة المحاولة", color = HolocallColors.PrimaryBlue, fontSize = 12.sp)
                }
                TextButton(onClick = { viewModel.dismissError() }) {
                    Text("إغلاق", color = HolocallColors.TextSecondary, fontSize = 12.sp)
                }
            }
        }

        if (!state.loadingPersonas && state.personas.isEmpty()) {
            TextButton(onClick = { viewModel.loadPersonas() }) {
                Text("إعادة تحميل الشخصيات", color = HolocallColors.PrimaryBlue)
            }
        }

        // ---------------- Composer ----------------
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("اكتب رسالتك…", fontSize = 13.sp, color = HolocallColors.TextSecondary) },
                maxLines = 3,
            )
            val micGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            IconButton(
                onClick = {
                    when {
                        state.listening -> viewModel.stopListening()
                        micGranted -> viewModel.startListening()
                        else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
            ) {
                Icon(
                    if (state.listening) Icons.Default.MicOff else Icons.Default.Mic,
                    contentDescription = "Voice",
                    tint = if (state.listening) HolocallColors.Warning else HolocallColors.PrimaryBlue,
                )
            }
            if (state.speaking) {
                IconButton(onClick = { viewModel.stopSpeaking() }) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop", tint = HolocallColors.TextSecondary)
                }
            } else {
                IconButton(onClick = { viewModel.replayLastReply() }) {
                    Icon(Icons.Default.Replay, contentDescription = "Replay", tint = HolocallColors.TextSecondary)
                }
            }
            IconButton(
                enabled = input.isNotBlank() && !state.sending,
                onClick = {
                    val text = input.trim()
                    input = ""
                    viewModel.send(text)
                },
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = if (input.isNotBlank()) HolocallColors.PrimaryBlue else HolocallColors.TextSecondary,
                )
            }
        }
        if (state.sending) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    color = HolocallColors.PrimaryBlue,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("يفكّر…", color = HolocallColors.TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun StageChip(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.20f), shape = RoundedCornerShape(8.dp)) {
        Text(
            text,
            color = color,
            fontSize = 10.sp,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
