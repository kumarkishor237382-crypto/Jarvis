package com.jarvis.assistant.ui.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.data.AssistantPersona
import com.jarvis.assistant.data.HudColorScheme
import com.jarvis.assistant.data.InputMode
import com.jarvis.assistant.data.SystemStats
import com.jarvis.assistant.live.TranscriptEntry
import com.jarvis.assistant.live.TranscriptSpeaker
import com.jarvis.assistant.service.CouncilMember
import com.jarvis.assistant.service.CouncilPhase
import com.jarvis.assistant.service.CouncilUiState
import com.jarvis.assistant.ui.orb.JarvisOrb
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlinx.coroutines.delay
import kotlin.math.min

/**
 * Exact Stark Arc Reactor HUD Blueprint:
 * 1. Top notched geometric HUD header with real live battery, network, and session status
 * 2. Compact Solo Leveling / Stark System RPG bar (tap to expand Quests)
 * 3. Centerpiece 0-allocation multi-layer Arc Reactor orb
 * 4. Chamfered live transcript card (transforms into text command input in TEXT mode)
 * 5. Floating red STOP pill during active Skydive/automation tasks
 * 6. Bottom 5-slot chamfered tactical command dock
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    orbState: OrbState,
    audioLevel: Float,
    hasApiKey: Boolean,
    selectedModel: String,
    wakeWordEnabled: Boolean,
    hudScheme: HudColorScheme,
    activePersona: AssistantPersona = AssistantPersona.JARVIS,
    transientError: String?,
    toolStatus: String? = null,
    inputMode: InputMode = InputMode.VOICE,
    silentOutput: Boolean = false,
    liveScreenWatch: Boolean = false,
    phoneTaskRunning: Boolean = false,
    councilState: CouncilUiState = CouncilUiState(),
    systemStats: SystemStats = SystemStats(),
    transcript: List<TranscriptEntry> = emptyList(),
    onOrbTap: () -> Unit,
    onTogglePersona: () -> Unit = {},
    onToggleHudTheme: () -> Unit,
    onToggleInputMode: () -> Unit = {},
    onToggleSilentOutput: () -> Unit = {},
    onToggleLiveScreenWatch: () -> Unit = {},
    onInterruptAutomation: () -> Unit = {},
    onToggleCouncil: () -> Unit = {},
    onCompleteQuest: (String) -> Unit = {},
    onSendTextCommand: (String) -> Unit = {},
    onClearTranscript: () -> Unit = {},
    onOpenSettings: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current

    var debugVisible by remember { mutableStateOf(false) }
    var debugState by remember { mutableStateOf<OrbState?>(null) }
    var debugAudio by remember { mutableFloatStateOf(0.45f) }
    var pulseEnabled by remember { mutableStateOf(true) }
    var questsExpanded by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf("") }

    var batteryPct by remember { mutableIntStateOf(readBatteryPercent(context)) }
    var isOnline by remember { mutableStateOf(readIsNetworkConnected(context)) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (level >= 0 && scale > 0) {
                    batteryPct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
                }
            }
        }
        runCatching {
            context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(context) {
        while (true) {
            isOnline = readIsNetworkConnected(context)
            delay(5_000L)
        }
    }

    val effectiveState = when {
        debugState != null -> debugState!!
        !transientError.isNullOrBlank() -> OrbState.ERROR
        else -> orbState
    }
    val effectiveAudio = if (debugState != null) debugAudio else audioLevel

    val stateAccent = when (effectiveState) {
        OrbState.ERROR -> palette.accentAlert
        else -> palette.accentCyan
    }

    val headerStatusWord = when {
        !transientError.isNullOrBlank() && debugState == null -> "ALERT"
        !hasApiKey && debugState == null -> "SETUP"
        phoneTaskRunning && debugState == null -> "SKYDIVE"
        effectiveState == OrbState.LISTENING -> "LISTENING"
        effectiveState == OrbState.THINKING -> "THINKING"
        effectiveState == OrbState.SPEAKING -> "ONLINE"
        effectiveState == OrbState.ERROR -> "FAULT"
        else -> if (wakeWordEnabled) "ONLINE" else "STANDBY"
    }
    val isLiveConnected = effectiveState != OrbState.STANDBY || liveScreenWatch || phoneTaskRunning

    // Keep unused parameters referenced cleanly for caller signature compatibility.
    @Suppress("UNUSED_EXPRESSION")
    selectedModel
    @Suppress("UNUSED_EXPRESSION")
    hudScheme
    @Suppress("UNUSED_EXPRESSION")
    onToggleHudTheme

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // 0-allocation tactical dot-grid background
        TacticalDotGridBackground(
            accentColor = stateAccent,
            bgColor = palette.background
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Top Notched HUD Header
            NotchedHudHeader(
                personaTag = activePersona.headerTag,
                statusWord = headerStatusWord,
                statusAccent = stateAccent,
                batteryPct = batteryPct,
                networkConnected = isOnline,
                isLive = isLiveConnected,
                liveDotColor = palette.liveDot,
                onBrandTap = onTogglePersona,
                onLongPress = {
                    debugVisible = !debugVisible
                    if (!debugVisible) debugState = null
                }
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Compact Solo Leveling / Stark System RPG Strip (preserved feature)
            Box(modifier = Modifier.padding(horizontal = 6.dp)) {
                SystemRpgStrip(
                    stats = systemStats,
                    expanded = questsExpanded,
                    accentColor = stateAccent,
                    onToggleExpand = { questsExpanded = !questsExpanded },
                    onCompleteQuest = onCompleteQuest
                )
            }

            // 2. Centerpiece: Multi-Layer Arc Reactor Orb
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val orbDim = min(maxWidth.value, maxHeight.value).coerceIn(180f, 326f).dp
                if (councilState.phase != CouncilPhase.IDLE && !Settings.canDrawOverlays(context)) {
                    CouncilInAppBanner(
                        state = councilState,
                        onDismiss = onToggleCouncil,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
                JarvisOrb(
                    state = effectiveState,
                    audioLevel = effectiveAudio,
                    pulseEnabled = pulseEnabled,
                    size = orbDim,
                    onClick = onOrbTap
                )
            }

            // Optional Hidden Debug Panel (long-press top header)
            if (debugVisible) {
                DebugControlsPanel(
                    effectiveState = effectiveState,
                    debugAudio = debugAudio,
                    pulseEnabled = pulseEnabled,
                    onSelectState = { option ->
                        debugState = if (debugState == option) null else option
                    },
                    onAudioChange = { debugAudio = it },
                    onTogglePulse = { pulseEnabled = !pulseEnabled }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            // 3. Lower-Middle Chamfered Live Transcript Card / Text Input
            ChamferedTranscriptCard(
                entries = transcript,
                accentColor = stateAccent,
                statusLine = when {
                    !transientError.isNullOrBlank() && debugState == null -> transientError
                    !hasApiKey && debugState == null -> "Add your API key in Settings."
                    effectiveState == OrbState.THINKING && !toolStatus.isNullOrBlank() -> toolStatus
                    liveScreenWatch -> "Live screen vision active."
                    activePersona == AssistantPersona.MAYA -> "Maya is online — tap to talk."
                    else -> "Jarvis is now online."
                },
                inputMode = inputMode,
                textDraft = textDraft,
                onTextDraftChange = { textDraft = it },
                onSendText = {
                    val trimmed = textDraft.trim()
                    if (trimmed.isNotEmpty()) {
                        onSendTextCommand(trimmed)
                        textDraft = ""
                    }
                },
                onClear = onClearTranscript,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
            )

            // Floating red STOP pill right above the dock while automating
            if (phoneTaskRunning || liveScreenWatch) {
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .clip(CutCornerShape(6.dp))
                        .background(palette.accentAlert.copy(alpha = 0.22f))
                        .border(1.3.dp, palette.accentAlert, CutCornerShape(6.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onInterruptAutomation
                        )
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "■ STOP ${if (phoneTaskRunning) "SKYDIVE" else "VISION"}",
                        style = JarvisTypography.hudTelemetry.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp
                        ),
                        color = palette.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 4. Bottom 5-Slot Chamfered Tactical Command Dock
            TacticalCommandDock(
                accentColor = stateAccent,
                micActive = effectiveState != OrbState.STANDBY && inputMode == InputMode.VOICE,
                isTextMode = inputMode == InputMode.TEXT,
                liveVisionActive = liveScreenWatch,
                muted = silentOutput,
                councilActive = councilState.phase != CouncilPhase.IDLE,
                onMicKbClick = onToggleInputMode,
                onLiveVisionClick = onToggleLiveScreenWatch,
                onMuteClick = onToggleSilentOutput,
                onCouncilClick = onToggleCouncil,
                onSettingsClick = onOpenSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun TacticalDotGridBackground(
    accentColor: Color,
    bgColor: Color
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(color = bgColor)
        val step = 22.dp.toPx()
        val dotColor = accentColor.copy(alpha = 0.12f)
        val dotRadius = 1.15.dp.toPx()
        var y = step * 0.5f
        while (y < size.height) {
            var x = step * 0.5f
            while (x < size.width) {
                drawCircle(
                    color = dotColor,
                    radius = dotRadius,
                    center = Offset(x, y)
                )
                x += step
            }
            y += step
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotchedHudHeader(
    personaTag: String,
    statusWord: String,
    statusAccent: Color,
    batteryPct: Int,
    networkConnected: Boolean,
    isLive: Boolean,
    liveDotColor: Color,
    onBrandTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val outlinePath = remember { Path() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = onLongPress
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val step = 10.dp.toPx()
            val stroke = 1.25.dp.toPx()
            val leftDropEnd = w * 0.38f
            val rightDropStart = w * 0.58f

            outlinePath.rewind()
            outlinePath.moveTo(0f, stroke)
            outlinePath.lineTo(w, stroke)
            outlinePath.lineTo(w, h - step * 1.4f)
            outlinePath.lineTo(w - step * 1.2f, h - stroke)
            outlinePath.lineTo(rightDropStart, h - stroke)
            outlinePath.lineTo(rightDropStart - step * 1.1f, h * 0.54f)
            outlinePath.lineTo(leftDropEnd + step * 1.1f, h * 0.54f)
            outlinePath.lineTo(leftDropEnd, h - stroke)
            outlinePath.lineTo(step * 1.2f, h - stroke)
            outlinePath.lineTo(0f, h - step * 1.4f)
            outlinePath.close()

            drawPath(path = outlinePath, color = palette.surface.copy(alpha = 0.72f))
            drawPath(
                path = outlinePath,
                color = statusAccent.copy(alpha = 0.85f),
                style = Stroke(width = stroke)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Pulsing dot + PERSONA // STATUS (tap to switch Jarvis <-> Maya)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBrandTap
                )
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusAccent)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = palette.primary, fontWeight = FontWeight.Bold)) {
                            append("$personaTag // ")
                        }
                        withStyle(SpanStyle(color = statusAccent, fontWeight = FontWeight.Bold)) {
                            append(statusWord)
                        }
                    },
                    style = JarvisTypography.hudTelemetry.copy(
                        fontSize = 11.sp,
                        letterSpacing = 1.4.sp
                    ),
                    maxLines = 1
                )
            }

            // Right: Battery | Wi-Fi | LIVE
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                BatteryMiniIcon(
                    percent = batteryPct,
                    color = palette.primary
                )
                Text(
                    text = if (batteryPct >= 0) "$batteryPct%" else "--%",
                    style = JarvisTypography.hudTelemetry.copy(fontSize = 10.sp),
                    color = palette.primary
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(14.dp)
                        .background(palette.divider)
                )
                WifiMiniIcon(
                    connected = networkConnected,
                    color = if (networkConnected) palette.primary else palette.secondary.copy(alpha = 0.45f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isLive) liveDotColor else palette.secondary.copy(alpha = 0.4f))
                    )
                    Text(
                        text = "LIVE",
                        style = JarvisTypography.hudTelemetry.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        ),
                        color = if (isLive) liveDotColor else palette.secondary.copy(alpha = 0.55f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChamferedTranscriptCard(
    entries: List<TranscriptEntry>,
    accentColor: Color,
    statusLine: String,
    inputMode: InputMode,
    textDraft: String,
    onTextDraftChange: (String) -> Unit,
    onSendText: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val listState = rememberLazyListState()
    val cardPath = remember { Path() }

    LaunchedEffect(entries.size, entries.lastOrNull()?.text) {
        if (entries.isNotEmpty()) {
            listState.animateScrollToItem(entries.lastIndex)
        }
    }

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val cut = 14.dp.toPx()
            val stroke = 1.4.dp.toPx()
            val notch = 6.dp.toPx()

            cardPath.rewind()
            cardPath.moveTo(cut, stroke)
            cardPath.lineTo(w - cut, stroke)
            cardPath.lineTo(w - stroke, cut)
            cardPath.lineTo(w - stroke, h - cut)
            cardPath.lineTo(w - cut, h - stroke)
            // Bottom-left stepped notch matching blueprint
            cardPath.lineTo(w * 0.62f, h - stroke)
            cardPath.lineTo(w * 0.59f, h - notch)
            cardPath.lineTo(cut, h - notch)
            cardPath.lineTo(stroke, h - notch - cut * 0.65f)
            cardPath.lineTo(stroke, cut)
            cardPath.close()

            drawPath(path = cardPath, color = palette.surface.copy(alpha = 0.80f))
            drawPath(
                path = cardPath,
                color = accentColor.copy(alpha = 0.88f),
                style = Stroke(width = stroke)
            )

            // Top-center subtle highlight line
            drawLine(
                color = palette.highlight.copy(alpha = 0.72f),
                start = Offset(w * 0.34f, stroke),
                end = Offset(w * 0.66f, stroke),
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Bottom-right diagonal /// tech slashes
            val sx = w - 26.dp.toPx()
            val sy = h - 10.dp.toPx()
            val slashColor = accentColor.copy(alpha = 0.65f)
            for (i in 0 until 3) {
                val ox = sx + i * 6.dp.toPx()
                drawLine(
                    color = slashColor,
                    start = Offset(ox, sy),
                    end = Offset(ox + 4.dp.toPx(), sy - 8.dp.toPx()),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 18.dp)
        ) {
            if (entries.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = ">> ",
                        style = JarvisTypography.hudTelemetry.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = accentColor
                    )
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = palette.primary)) {
                                append("Hello.\n")
                            }
                            withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.SemiBold)) {
                                append(statusLine)
                            }
                        },
                        style = JarvisTypography.bodyLight.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LIVE LOG",
                        style = JarvisTypography.hudTelemetry.copy(fontSize = 8.5.sp),
                        color = accentColor.copy(alpha = 0.72f)
                    )
                    Text(
                        text = "CLEAR",
                        style = JarvisTypography.hudTelemetry.copy(fontSize = 8.5.sp),
                        color = palette.secondary,
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClear
                        )
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(entries, key = { it.id }) { entry ->
                        val isUser = entry.speaker == TranscriptSpeaker.USER
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = if (isUser) ">> " else "JR ",
                                style = JarvisTypography.hudTelemetry.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (isUser) palette.highlight else accentColor
                            )
                            Text(
                                text = entry.text,
                                style = JarvisTypography.hudTelemetry.copy(
                                    fontSize = 11.sp,
                                    letterSpacing = 0.3.sp
                                ),
                                color = if (isUser) palette.primary else accentColor.copy(alpha = 0.92f),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (inputMode == InputMode.TEXT) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, accentColor.copy(alpha = 0.55f), CutCornerShape(6.dp))
                        .background(palette.background.copy(alpha = 0.72f), CutCornerShape(6.dp))
                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (textDraft.isEmpty()) {
                            Text(
                                text = "ENTER COMMAND...",
                                style = JarvisTypography.hudTelemetry.copy(fontSize = 10.5.sp),
                                color = palette.secondary.copy(alpha = 0.65f)
                            )
                        }
                        BasicTextField(
                            value = textDraft,
                            onValueChange = onTextDraftChange,
                            singleLine = true,
                            textStyle = JarvisTypography.hudTelemetry.copy(
                                fontSize = 12.sp,
                                letterSpacing = 0.4.sp,
                                color = palette.primary
                            ),
                            cursorBrush = SolidColor(accentColor),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { onSendText() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(CutCornerShape(4.dp))
                            .background(accentColor.copy(alpha = 0.22f))
                            .border(1.dp, accentColor, CutCornerShape(4.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onSendText
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "↵",
                            style = JarvisTypography.hudTelemetry.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = palette.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TacticalCommandDock(
    accentColor: Color,
    micActive: Boolean,
    isTextMode: Boolean,
    liveVisionActive: Boolean,
    muted: Boolean,
    councilActive: Boolean,
    onMicKbClick: () -> Unit,
    onLiveVisionClick: () -> Unit,
    onMuteClick: () -> Unit,
    onCouncilClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val dockPath = remember { Path() }

    Box(
        modifier = modifier.height(74.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cut = 14.dp.toPx()
            val tabTopOffset = 4.dp.toPx()
            val bodyTop = tabTopOffset
            val bodyBottom = h - tabTopOffset
            val stroke = 1.4.dp.toPx()

            dockPath.rewind()
            dockPath.moveTo(cut, bodyTop)
            dockPath.lineTo(w - cut, bodyTop)
            dockPath.lineTo(w - stroke, bodyTop + cut)
            dockPath.lineTo(w - stroke, bodyBottom - cut)
            dockPath.lineTo(w - cut, bodyBottom)
            dockPath.lineTo(cut, bodyBottom)
            dockPath.lineTo(stroke, bodyBottom - cut)
            dockPath.lineTo(stroke, bodyTop + cut)
            dockPath.close()

            drawPath(path = dockPath, color = palette.surface.copy(alpha = 0.85f))
            drawPath(
                path = dockPath,
                color = accentColor.copy(alpha = 0.88f),
                style = Stroke(width = stroke)
            )

            // Centered glowing top & bottom accent tabs
            val tabW = 54.dp.toPx()
            val tabH = 4.dp.toPx()
            drawRoundRect(
                color = accentColor,
                topLeft = Offset((w - tabW) * 0.5f, 0f),
                size = Size(tabW, tabH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
            drawRoundRect(
                color = accentColor,
                topLeft = Offset((w - tabW) * 0.5f, h - tabH),
                size = Size(tabW, tabH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DockSlot(
                label = "MIC / KB",
                active = micActive || isTextMode,
                activeColor = accentColor,
                modifier = Modifier.weight(1f),
                onClick = onMicKbClick
            ) { c ->
                if (isTextMode) KeyboardVectorIcon(c) else MicVectorIcon(c)
            }
            DockDivider(palette.divider)

            DockSlot(
                label = "LIVE VISION",
                active = liveVisionActive,
                activeColor = accentColor,
                modifier = Modifier.weight(1f),
                onClick = onLiveVisionClick
            ) { c ->
                TargetedEyeIcon(c, active = liveVisionActive)
            }
            DockDivider(palette.divider)

            DockSlot(
                label = "MUTE",
                active = muted,
                activeColor = palette.accentAlert,
                modifier = Modifier.weight(1f),
                onClick = onMuteClick
            ) { c ->
                SpeakerVectorIcon(c, muted = muted)
            }
            DockDivider(palette.divider)

            DockSlot(
                label = "COUNCIL",
                active = councilActive,
                activeColor = palette.accentGold,
                modifier = Modifier.weight(1f),
                onClick = onCouncilClick
            ) { c ->
                CouncilVectorIcon(c, active = councilActive)
            }
            DockDivider(palette.divider)

            DockSlot(
                label = "SETTINGS",
                active = false,
                activeColor = accentColor,
                modifier = Modifier.weight(1f),
                onClick = onSettingsClick
            ) { c ->
                GearVectorIcon(c)
            }
        }
    }
}

@Composable
private fun DockDivider(color: Color) {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(34.dp)
            .background(color)
    )
}

@Composable
private fun DockSlot(
    label: String,
    active: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalJarvisPalette.current
    val tint = if (active) activeColor else palette.primary.copy(alpha = 0.50f)
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(
                    if (active) activeColor.copy(alpha = 0.14f) else Color.Transparent,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            icon(tint)
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = JarvisTypography.hudTelemetry.copy(
                fontSize = 7.5.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = 0.6.sp
            ),
            color = if (active) activeColor else palette.primary.copy(alpha = 0.60f),
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
private fun SystemRpgStrip(
    stats: SystemStats,
    expanded: Boolean,
    accentColor: Color,
    onToggleExpand: () -> Unit,
    onCompleteQuest: (String) -> Unit
) {
    val palette = LocalJarvisPalette.current
    val shape = CutCornerShape(6.dp)
    val progress = (stats.xpIntoLevel.toFloat() / stats.xpForNextLevel.coerceAtLeast(1).toFloat())
        .coerceIn(0f, 1f)
    val openCount = stats.quests.count { !it.completed }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface.copy(alpha = 0.66f))
            .border(1.dp, palette.gridBorder, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleExpand
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LVL ${stats.level} • ${stats.rank}",
                style = JarvisTypography.hudTelemetry.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accentColor
            )
            Text(
                text = "${stats.xpIntoLevel}/${stats.xpForNextLevel} XP • ${stats.streakDays}D • Q:$openCount",
                style = JarvisTypography.hudTelemetry.copy(fontSize = 8.5.sp),
                color = palette.secondary
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .background(palette.divider)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(accentColor)
            )
        }

        if (expanded && stats.quests.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                stats.quests.take(6).forEach { quest ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = !quest.completed,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onCompleteQuest(quest.id) }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (quest.completed) "■ ${quest.title}" else "□ ${quest.title}",
                            style = JarvisTypography.hudTelemetry.copy(fontSize = 9.sp),
                            color = if (quest.completed) palette.secondary.copy(alpha = 0.6f) else palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (quest.completed) "DONE" else "+${quest.xpReward}XP",
                            style = JarvisTypography.hudTelemetry.copy(
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (quest.completed) palette.secondary.copy(alpha = 0.5f) else palette.accentGold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CouncilInAppBanner(
    state: CouncilUiState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val accent = state.activeMember?.let { Color(it.colorInt) } ?: palette.highlight
    val shape = CutCornerShape(8.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface.copy(alpha = 0.92f))
            .border(1.dp, accent.copy(alpha = 0.75f), shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "THE COUNCIL // ${state.speakerLabel.ifBlank { state.phase.name }}",
                style = JarvisTypography.hudTelemetry.copy(fontWeight = FontWeight.Bold),
                color = accent
            )
            Text(
                text = "TAP ×",
                style = JarvisTypography.hudTelemetry,
                color = palette.secondary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            CouncilMember.entries.forEach { member ->
                val isSpeaking = state.activeMember == member && state.phase == CouncilPhase.DEBATING
                val memberColor = Color(member.colorInt)
                Box(
                    modifier = Modifier
                        .size(if (isSpeaking) 22.dp else 16.dp)
                        .clip(CircleShape)
                        .background(memberColor.copy(alpha = if (isSpeaking) 0.92f else 0.35f))
                        .border(1.5.dp, memberColor, CircleShape)
                )
            }
        }
        if (state.caption.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = state.caption,
                style = JarvisTypography.hudTelemetry.copy(fontSize = 10.sp, letterSpacing = 0.5.sp),
                color = palette.primary,
                maxLines = 3
            )
        }
    }
}

@Composable
private fun BatteryMiniIcon(percent: Int, color: Color) {
    Canvas(modifier = Modifier.size(width = 18.dp, height = 10.dp)) {
        val stroke = 1.2.dp.toPx()
        val bodyW = size.width - 2.5.dp.toPx()
        drawRect(
            color = color,
            topLeft = Offset(0f, stroke * 0.5f),
            size = Size(bodyW, size.height - stroke),
            style = Stroke(width = stroke)
        )
        drawRect(
            color = color,
            topLeft = Offset(bodyW + 0.5.dp.toPx(), size.height * 0.28f),
            size = Size(2.dp.toPx(), size.height * 0.44f)
        )
        val frac = (percent.coerceIn(0, 100) / 100f)
        val fillPad = 2.dp.toPx()
        val maxFillW = (bodyW - fillPad * 2f).coerceAtLeast(1f)
        drawRect(
            color = color,
            topLeft = Offset(fillPad, fillPad),
            size = Size(maxFillW * frac, (size.height - fillPad * 2f).coerceAtLeast(1f))
        )
    }
}

@Composable
private fun WifiMiniIcon(connected: Boolean, color: Color) {
    Canvas(modifier = Modifier.size(14.dp)) {
        val stroke = 1.4.dp.toPx()
        val cx = size.width * 0.5f
        val cy = size.height * 0.80f
        drawCircle(color = color, radius = 1.3.dp.toPx(), center = Offset(cx, cy))
        if (connected) {
            for (i in 1..2) {
                val r = i * 4.2.dp.toPx()
                drawArc(
                    color = color,
                    startAngle = -140f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
    }
}

@Composable
private fun TargetedEyeIcon(color: Color, active: Boolean) {
    val path = remember { Path() }
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val stroke = 1.4.dp.toPx()
        val arm = 4.dp.toPx()
        // 4 targeting corner brackets
        drawLine(color, Offset(0f, arm), Offset(0f, 0f), stroke)
        drawLine(color, Offset(0f, 0f), Offset(arm, 0f), stroke)
        drawLine(color, Offset(w - arm, 0f), Offset(w, 0f), stroke)
        drawLine(color, Offset(w, 0f), Offset(w, arm), stroke)
        drawLine(color, Offset(0f, h - arm), Offset(0f, h), stroke)
        drawLine(color, Offset(0f, h), Offset(arm, h), stroke)
        drawLine(color, Offset(w - arm, h), Offset(w, h), stroke)
        drawLine(color, Offset(w, h - arm), Offset(w, h), stroke)

        path.rewind()
        path.moveTo(w * 0.16f, cy)
        path.cubicTo(w * 0.34f, h * 0.24f, w * 0.66f, h * 0.24f, w * 0.84f, cy)
        path.cubicTo(w * 0.66f, h * 0.76f, w * 0.34f, h * 0.76f, w * 0.16f, cy)
        path.close()
        drawPath(path = path, color = color, style = Stroke(width = stroke))
        if (active) {
            drawCircle(color = color, radius = 3.2.dp.toPx(), center = Offset(cx, cy))
        } else {
            drawCircle(color = color, radius = 2.8.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = stroke))
        }
    }
}

@Composable
private fun MicVectorIcon(color: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val cx = size.width * 0.5f
        val w = size.width
        val h = size.height
        val stroke = 1.6.dp.toPx()
        drawLine(color, Offset(cx, h * 0.16f), Offset(cx, h * 0.50f), stroke * 2.1f, StrokeCap.Round)
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.24f, h * 0.28f),
            size = Size(w * 0.52f, h * 0.42f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(cx, h * 0.70f), Offset(cx, h * 0.88f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.34f, h * 0.88f), Offset(w * 0.66f, h * 0.88f), stroke, StrokeCap.Round)
    }
}

@Composable
private fun KeyboardVectorIcon(color: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.5.dp.toPx()
        drawRect(
            color = color,
            topLeft = Offset(w * 0.08f, h * 0.24f),
            size = Size(w * 0.84f, h * 0.52f),
            style = Stroke(width = stroke)
        )
        drawLine(color, Offset(w * 0.24f, h * 0.44f), Offset(w * 0.42f, h * 0.44f), stroke)
        drawLine(color, Offset(w * 0.54f, h * 0.44f), Offset(w * 0.76f, h * 0.44f), stroke)
        drawLine(color, Offset(w * 0.28f, h * 0.62f), Offset(w * 0.72f, h * 0.62f), stroke)
    }
}

@Composable
private fun SpeakerVectorIcon(color: Color, muted: Boolean) {
    val path = remember { Path() }
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.5.dp.toPx()
        path.rewind()
        path.moveTo(w * 0.12f, h * 0.38f)
        path.lineTo(w * 0.32f, h * 0.38f)
        path.lineTo(w * 0.56f, h * 0.18f)
        path.lineTo(w * 0.56f, h * 0.82f)
        path.lineTo(w * 0.32f, h * 0.62f)
        path.lineTo(w * 0.12f, h * 0.62f)
        path.close()
        drawPath(path = path, color = color, style = Stroke(width = stroke))
        if (muted) {
            drawLine(color, Offset(w * 0.68f, h * 0.34f), Offset(w * 0.92f, h * 0.66f), stroke, StrokeCap.Round)
            drawLine(color, Offset(w * 0.92f, h * 0.34f), Offset(w * 0.68f, h * 0.66f), stroke, StrokeCap.Round)
        } else {
            drawArc(
                color = color,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(w * 0.50f, h * 0.26f),
                size = Size(w * 0.38f, h * 0.48f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun CouncilVectorIcon(color: Color, active: Boolean) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val r = if (active) 3.4.dp.toPx() else 2.8.dp.toPx()
        val top = Offset(w * 0.5f, h * 0.22f)
        val left = Offset(w * 0.22f, h * 0.78f)
        val right = Offset(w * 0.78f, h * 0.78f)
        val stroke = 1.4.dp.toPx()
        drawLine(color.copy(alpha = 0.75f), top, left, stroke)
        drawLine(color.copy(alpha = 0.75f), top, right, stroke)
        drawLine(color.copy(alpha = 0.75f), left, right, stroke)
        drawCircle(color, r, top)
        drawCircle(color, r, left)
        drawCircle(color, r, right)
    }
}

@Composable
private fun GearVectorIcon(color: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val rInner = size.minDimension * 0.20f
        val rMid = size.minDimension * 0.32f
        val rOuter = size.minDimension * 0.46f
        val stroke = 1.6.dp.toPx()
        drawCircle(color = color, radius = rInner, center = Offset(cx, cy), style = Stroke(width = stroke))
        drawCircle(color = color, radius = rMid, center = Offset(cx, cy), style = Stroke(width = stroke * 0.85f))
        for (i in 0 until 8) {
            val rad = (i * 45.0 * kotlin.math.PI / 180.0).toFloat()
            val c = kotlin.math.cos(rad)
            val s = kotlin.math.sin(rad)
            drawLine(
                color = color,
                start = Offset(cx + c * rMid, cy + s * rMid),
                end = Offset(cx + c * rOuter, cy + s * rOuter),
                strokeWidth = stroke * 1.3f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun DebugControlsPanel(
    effectiveState: OrbState,
    debugAudio: Float,
    pulseEnabled: Boolean,
    onSelectState: (OrbState) -> Unit,
    onAudioChange: (Float) -> Unit,
    onTogglePulse: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.gridBorder, CutCornerShape(6.dp))
            .background(palette.surface, CutCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OrbState.entries.forEach { stateOption ->
                val selected = effectiveState == stateOption
                Text(
                    text = stateOption.statusLabel(),
                    style = JarvisTypography.hudTelemetry,
                    color = if (selected) palette.accentCyan else palette.secondary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectState(stateOption) }
                        .padding(vertical = 4.dp)
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Slider(
                value = debugAudio,
                onValueChange = onAudioChange,
                colors = SliderDefaults.colors(
                    thumbColor = palette.accentCyan,
                    activeTrackColor = palette.accentCyan,
                    inactiveTrackColor = palette.divider
                ),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (pulseEnabled) "pulse:on" else "pulse:off",
                style = JarvisTypography.hudTelemetry,
                color = palette.accentCyan,
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTogglePulse
                    )
                    .padding(start = 10.dp, top = 4.dp, bottom = 4.dp)
            )
        }
    }
}

private fun readBatteryPercent(context: Context): Int {
    return runCatching {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (pct in 0..100) pct else -1
    }.getOrDefault(-1)
}

private fun readIsNetworkConnected(context: Context): Boolean {
    return runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val net = cm?.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)
}
