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
import com.holocall.avatar.ScanMotion
import com.holocall.avatar.ViewMode
import com.holocall.design.theme.HolocallColors
import androidx.compose.foundation.clickable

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

        // ---------------- Intelligent conversational motion (SYSTEM A) ----------------
        // Drives head nods/tilts/shakes, upper-torso lean, and arm/forearm emphasis
        // from the active phase (listening / thinking / speaking / idle), message
        // semantics (question / answer / greeting / agreement / empathy), and real
        // TTS audio amplitude.
        val liveAmplitude by rememberUpdatedState(state.amplitude)
        val liveListening by rememberUpdatedState(state.listening)
        val liveSending by rememberUpdatedState(state.sending)
        val liveSpeaking by rememberUpdatedState(state.speaking)
        val liveIntent by rememberUpdatedState(state.activeIntent)
        val liveCueId by rememberUpdatedState(state.motionCueId)
        val liveUserTyping by rememberUpdatedState(input.isNotBlank())
        var currentMotion by remember { mutableStateOf(ScanMotion()) }
        var viewMode by rememberSaveable { mutableStateOf(ViewMode.HALF_BODY) }

        LaunchedEffect(Unit) {
            val startedAt = System.nanoTime()
            var phaseStartedAt = startedAt
            var lastPhase = ConversationPhase.IDLE
            var lastCue = -1L
            while (true) {
                withFrameNanos { frame ->
                    val phase = when {
                        liveListening -> ConversationPhase.LISTENING
                        liveSending -> ConversationPhase.THINKING
                        liveSpeaking -> ConversationPhase.SPEAKING
                        else -> ConversationPhase.IDLE
                    }
                    if (phase != lastPhase || liveCueId != lastCue) {
                        phaseStartedAt = frame
                        lastPhase = phase
                        lastCue = liveCueId
                    }
                    val t = (frame - startedAt) / 1_000_000_000f
                    val phaseElapsed = (frame - phaseStartedAt) / 1_000_000_000f
                    currentMotion = AiMotionDirector.evaluate(
                        timeSec = t,
                        phaseElapsedSec = phaseElapsed,
                        phase = phase,
                        activeIntent = liveIntent,
                        speakingAmplitude = liveAmplitude,
                        userTyping = liveUserTyping,
                    )
                }
            }
        }

        // ---------------- 3D stage (real photorealistic human + intelligent motion) ----------------
        var glError by remember { mutableStateOf<String?>(null) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(316.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(HolocallColors.SurfaceDark),
        ) {
            HologramAvatar(
                modelUrl = null,
                personaId = (persona?.id ?: state.personaId).ifBlank { "NOVA" },
                scanAsset = "models/man-in-t-shirt-lite.glb",
                speaking = false, // real WAV RMS envelope drives the jaw cleanly
                speakingLevel = state.amplitude,
                scanMotion = currentMotion,
                photoreal = true,
                onStageFailure = { reason -> glError = reason },
                viewMode = viewMode,
                backgroundStyle = persona?.palette ?: 0,
                autoRotate = false,
                effectsEnabled = false,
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
                StageChip(
                    text = when {
                        glError != null -> "محرك العرض متوقف"
                        state.listening -> state.partialText.ifBlank { "يستمع…" }
                        state.sending -> "يفكّر…"
                        state.speaking && state.lipSyncActive -> "يتحدّث · مزامنة شفاه"
                        state.speaking -> "يتحدّث"
                        else -> "جاهز"
                    },
                    color = when {
                        glError != null -> HolocallColors.Error
                        state.listening -> HolocallColors.Warning
                        state.sending -> HolocallColors.PrimaryPurple
                        state.speaking -> HolocallColors.PrimaryBlue
                        else -> HolocallColors.Success
                    },
                )
            }
            // Quick camera framing switcher (Half-body / Full-body / Close-up Face).
            Surface(
                color = Color.Black.copy(alpha = 0.42f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clickable {
                        viewMode = when (viewMode) {
                            ViewMode.HALF_BODY -> ViewMode.FULL_BODY
                            ViewMode.FULL_BODY -> ViewMode.HEAD_ONLY
                            ViewMode.HEAD_ONLY -> ViewMode.HALF_BODY
                        }
                    },
            ) {
                Text(
                    text = when (viewMode) {
                        ViewMode.HALF_BODY -> "نصف الجسم"
                        ViewMode.FULL_BODY -> "كامل الجسم"
                        ViewMode.HEAD_ONLY -> "الوجه"
                    },
                    color = HolocallColors.TextPrimary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                )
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
