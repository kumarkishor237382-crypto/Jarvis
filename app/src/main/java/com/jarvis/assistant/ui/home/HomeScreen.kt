package com.jarvis.assistant.ui.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.data.HudColorScheme
import com.jarvis.assistant.data.InputMode
import com.jarvis.assistant.data.JarvisConstants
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-screen Stark J.A.R.V.I.S. tactical HUD with live telemetry, holographic core,
 * segmented audio meter, and tactical action console.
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
    var transcriptExpanded by remember { mutableStateOf(true) }
    var questsExpanded by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf("") }

    var clockText by remember { mutableStateOf(formatClockNow()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatClockNow()
            delay(1_000L)
        }
    }

    var batteryPct by remember { mutableIntStateOf(readBatteryPercent(context)) }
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

    val effectiveState = when {
        debugState != null -> debugState!!
        !transientError.isNullOrBlank() -> OrbState.ERROR
        else -> orbState
    }
    val effectiveAudio = if (debugState != null) debugAudio else audioLevel

    val stateAccent = when (effectiveState) {
        OrbState.ERROR -> palette.accentAlert
        OrbState.THINKING -> palette.highlight
        OrbState.LISTENING, OrbState.SPEAKING -> palette.accentCyan
        OrbState.STANDBY -> if (!hasApiKey) palette.accentGold else palette.accentCyan
    }

    val consoleHeaderText = when {
        !transientError.isNullOrBlank() && debugState == null ->
            "ALERT // ${transientError.uppercase()}"
        !hasApiKey && debugState == null ->
            "SETUP // ADD API KEY IN CONFIG"
        effectiveState == OrbState.THINKING && !toolStatus.isNullOrBlank() && debugState == null ->
            toolStatus
        liveScreenWatch && debugState == null && effectiveState != OrbState.ERROR ->
            "VISION.LIVE // STREAMING"
        effectiveState == OrbState.STANDBY ->
            "STANDBY // SAY \"WAKE UP JARVIS\""
        effectiveState == OrbState.LISTENING ->
            if (inputMode == InputMode.TEXT) "TEXT LINK // READY" else "AUDIO LOCK // LISTENING..."
        effectiveState == OrbState.THINKING ->
            "NEURAL CORE // PROCESSING"
        effectiveState == OrbState.SPEAKING ->
            "VOICE LINK // TRANSMITTING"
        effectiveState == OrbState.ERROR ->
            "ALERT // SYSTEM FAULT"
        else -> "STANDBY // SAY \"WAKE UP JARVIS\""
    }

    val coreCalloutLeft = when (effectiveState) {
        OrbState.STANDBY -> if (wakeWordEnabled) "WAKE.ARMED" else "WAKE.MANUAL"
        OrbState.LISTENING -> "MIC.LOCK"
        OrbState.THINKING -> "NEURAL.CORE"
        OrbState.SPEAKING -> "VOICE.TX"
        OrbState.ERROR -> "SYS.FAULT"
    }

    val coreCalloutRight = when {
        liveScreenWatch && debugState == null && effectiveState != OrbState.ERROR -> "VISION.LIVE"
        effectiveState == OrbState.STANDBY -> "AUDIO.SYNC"
        effectiveState == OrbState.LISTENING -> "PCM.16K"
        effectiveState == OrbState.THINKING -> "TOOL.EXEC"
        effectiveState == OrbState.SPEAKING -> "PCM.24K"
        effectiveState == OrbState.ERROR -> "ERR.CODE"
        else -> "AUDIO.SYNC"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Layer 1: Full-screen blueprint grid, scanlines, and radial vignette
        HudBackgroundGrid(
            accentColor = stateAccent,
            secondaryColor = palette.accentBlue,
            bgColor = palette.background
        )

        // Layer 2: Safe-area padded HUD content + 4 L-shaped corner targeting brackets
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            CornerTargetingBrackets(
                color = stateAccent,
                isActive = effectiveState == OrbState.LISTENING || effectiveState == OrbState.SPEAKING
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Telemetry Bar
                TopTelemetryBar(
                    modelShortTag = JarvisConstants.modelShortTag(selectedModel),
                    clockText = clockText,
                    batteryPct = batteryPct,
                    statusColor = stateAccent
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Compact Solo Leveling / Stark System RPG Strip (tap to toggle Quests)
                SystemRpgStrip(
                    stats = systemStats,
                    expanded = questsExpanded,
                    accentColor = stateAccent,
                    onToggleExpand = { questsExpanded = !questsExpanded },
                    onCompleteQuest = onCompleteQuest
                )

                // Center Stage: Holographic Orb + Perimeter Callout Tags
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (councilState.phase != CouncilPhase.IDLE && !Settings.canDrawOverlays(context)) {
                        CouncilInAppBanner(
                            state = councilState,
                            onDismiss = onToggleCouncil,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 4.dp)
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp, start = 4.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TelemetryTag(text = coreCalloutLeft, color = stateAccent)
                            TelemetryTag(text = coreCalloutRight, color = palette.secondary)
                        }
                    }

                    JarvisOrb(
                        state = effectiveState,
                        audioLevel = effectiveAudio,
                        pulseEnabled = pulseEnabled,
                        size = 286.dp,
                        onClick = onOrbTap
                    )
                }

                // Hidden Debug Bar (long-press status header to toggle)
                if (debugVisible) {
                    DebugControlsPanel(
                        effectiveState = effectiveState,
                        debugAudio = debugAudio,
                        pulseEnabled = pulseEnabled,
                        onSelectState = { stateOption ->
                            debugState = if (debugState == stateOption) null else stateOption
                        },
                        onAudioChange = { debugAudio = it },
                        onTogglePulse = { pulseEnabled = !pulseEnabled }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Live Translucent HUD Transcript Feed
                if (transcript.isNotEmpty()) {
                    LiveTranscriptFeed(
                        entries = transcript,
                        expanded = transcriptExpanded,
                        accentColor = stateAccent,
                        onToggleExpand = { transcriptExpanded = !transcriptExpanded },
                        onClear = onClearTranscript
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Bottom Tactical Console
                TacticalConsolePanel(
                    headerText = consoleHeaderText,
                    stateAccent = stateAccent,
                    audioLevel = effectiveAudio,
                    isSessionActive = effectiveState != OrbState.STANDBY,
                    hudScheme = hudScheme,
                    inputMode = inputMode,
                    silentOutput = silentOutput,
                    liveScreenWatch = liveScreenWatch,
                    phoneTaskRunning = phoneTaskRunning,
                    councilActive = councilState.phase != CouncilPhase.IDLE,
                    textDraft = textDraft,
                    onTextDraftChange = { textDraft = it },
                    onSendText = {
                        val trimmed = textDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            onSendTextCommand(trimmed)
                            textDraft = ""
                        }
                    },
                    onToggleInputMode = onToggleInputMode,
                    onToggleSilentOutput = onToggleSilentOutput,
                    onToggleLiveScreenWatch = onToggleLiveScreenWatch,
                    onInterruptAutomation = onInterruptAutomation,
                    onToggleCouncil = onToggleCouncil,
                    onHeaderLongPress = {
                        debugVisible = !debugVisible
                        if (!debugVisible) debugState = null
                    },
                    onToggleSession = onOrbTap,
                    onToggleTheme = onToggleHudTheme,
                    onOpenSettings = onOpenSettings
                )
            }
        }
    }
}

@Composable
private fun HudBackgroundGrid(
    accentColor: Color,
    secondaryColor: Color,
    bgColor: Color
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.46f

        // Deep-space radial glow behind orb + dark vignette at edges
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.09f),
                    secondaryColor.copy(alpha = 0.04f),
                    bgColor
                ),
                center = Offset(cx, cy),
                radius = maxOf(w, h) * 0.68f
            )
        )

        // Subtle technical blueprint grid
        val step = 36.dp.toPx()
        var x = 0f
        while (x <= w) {
            drawLine(
                color = accentColor.copy(alpha = 0.055f),
                start = Offset(x, 0f),
                end = Offset(x, h),
                strokeWidth = 1f
            )
            x += step
        }
        var y = 0f
        while (y <= h) {
            drawLine(
                color = accentColor.copy(alpha = 0.055f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
            y += step
        }

        // Faint holographic horizontal scanlines
        val scanStep = 6.dp.toPx()
        var sy = 0f
        while (sy <= h) {
            drawLine(
                color = accentColor.copy(alpha = 0.025f),
                start = Offset(0f, sy),
                end = Offset(w, sy),
                strokeWidth = 1f
            )
            sy += scanStep
        }
    }
}

@Composable
private fun CornerTargetingBrackets(
    color: Color,
    isActive: Boolean
) {
    val alpha = if (isActive) 0.85f else 0.45f
    Canvas(modifier = Modifier.fillMaxSize()) {
        val arm = 24.dp.toPx()
        val stroke = 2.dp.toPx()
        val w = size.width
        val h = size.height
        val bracketColor = color.copy(alpha = alpha)

        // Top-left
        drawLine(bracketColor, Offset(0f, 0f), Offset(arm, 0f), stroke, StrokeCap.Square)
        drawLine(bracketColor, Offset(0f, 0f), Offset(0f, arm), stroke, StrokeCap.Square)
        // Top-right
        drawLine(bracketColor, Offset(w - arm, 0f), Offset(w, 0f), stroke, StrokeCap.Square)
        drawLine(bracketColor, Offset(w, 0f), Offset(w, arm), stroke, StrokeCap.Square)
        // Bottom-left
        drawLine(bracketColor, Offset(0f, h - arm), Offset(0f, h), stroke, StrokeCap.Square)
        drawLine(bracketColor, Offset(0f, h), Offset(arm, h), stroke, StrokeCap.Square)
        // Bottom-right
        drawLine(bracketColor, Offset(w - arm, h), Offset(w, h), stroke, StrokeCap.Square)
        drawLine(bracketColor, Offset(w, h - arm), Offset(w, h), stroke, StrokeCap.Square)
    }
}

@Composable
private fun TopTelemetryBar(
    modelShortTag: String,
    clockText: String,
    batteryPct: Int,
    statusColor: Color
) {
    val palette = LocalJarvisPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "J.A.R.V.I.S // OS v2.0",
                        style = JarvisTypography.hudTelemetry.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.primary
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "MEM: ONLINE • $modelShortTag",
                    style = JarvisTypography.hudTelemetry,
                    color = palette.secondary
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = clockText,
                    style = JarvisTypography.hudTelemetry.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = palette.primary
                )
                Spacer(modifier = Modifier.height(3.dp))
                val batLabel = if (batteryPct >= 0) "BAT $batteryPct%" else "BAT --%"
                Text(
                    text = batLabel,
                    style = JarvisTypography.hudTelemetry,
                    color = statusColor
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
        ) {
            val y = size.height * 0.5f
            drawLine(
                color = palette.gridBorder,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx()
            )
            // Accent end ticks
            drawLine(
                color = statusColor.copy(alpha = 0.85f),
                start = Offset(0f, y),
                end = Offset(28.dp.toPx(), y),
                strokeWidth = 2.dp.toPx()
            )
            drawLine(
                color = statusColor.copy(alpha = 0.85f),
                start = Offset(size.width - 28.dp.toPx(), y),
                end = Offset(size.width, y),
                strokeWidth = 2.dp.toPx()
            )
        }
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
            .background(palette.surface.copy(alpha = 0.72f))
            .border(1.dp, palette.gridBorder, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleExpand
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LVL ${stats.level} • ${stats.rank}",
                style = JarvisTypography.hudTelemetry.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accentColor
            )
            Text(
                text = "${stats.xpIntoLevel}/${stats.xpForNextLevel} XP • ${stats.streakDays}D • Q:$openCount",
                style = JarvisTypography.hudTelemetry.copy(fontSize = 9.sp),
                color = palette.secondary
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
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
                            style = JarvisTypography.hudTelemetry.copy(
                                fontSize = 9.5.sp,
                                letterSpacing = 0.5.sp
                            ),
                            color = if (quest.completed) palette.secondary.copy(alpha = 0.6f) else palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (quest.completed) "DONE" else "+${quest.xpReward}XP",
                            style = JarvisTypography.hudTelemetry.copy(
                                fontSize = 9.sp,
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
private fun TelemetryTag(text: String, color: Color) {
    val palette = LocalJarvisPalette.current
    Box(
        modifier = Modifier
            .border(1.dp, color.copy(alpha = 0.35f), CutCornerShape(4.dp))
            .background(palette.surface, CutCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = JarvisTypography.hudTelemetry,
            color = color
        )
    }
}

@Composable
private fun LiveTranscriptFeed(
    entries: List<TranscriptEntry>,
    expanded: Boolean,
    accentColor: Color,
    onToggleExpand: () -> Unit,
    onClear: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val listState = rememberLazyListState()
    val shape = CutCornerShape(6.dp)

    LaunchedEffect(entries.size, entries.lastOrNull()?.text) {
        if (expanded && entries.isNotEmpty()) {
            listState.animateScrollToItem(entries.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface.copy(alpha = 0.72f))
            .border(1.dp, palette.gridBorder, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (expanded) "TRANSCRIPT [${entries.size}] • HIDE" else "TRANSCRIPT [${entries.size}] • SHOW",
                style = JarvisTypography.hudTelemetry.copy(fontSize = 9.sp),
                color = accentColor.copy(alpha = 0.85f),
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onToggleExpand
                    )
                    .padding(vertical = 2.dp)
            )
            Text(
                text = "CLEAR",
                style = JarvisTypography.hudTelemetry.copy(fontSize = 9.sp),
                color = palette.secondary,
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClear
                    )
                    .padding(vertical = 2.dp)
            )
        }

        if (expanded) {
            Spacer(modifier = Modifier.height(4.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 126.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(entries, key = { it.id }) { entry ->
                    val isUser = entry.speaker == TranscriptSpeaker.USER
                    val prefix = if (isUser) "YOU > " else "JRV > "
                    val prefixColor = if (isUser) palette.highlight else palette.accentCyan
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = prefix,
                            style = JarvisTypography.hudTelemetry.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = prefixColor
                        )
                        Text(
                            text = entry.text,
                            style = JarvisTypography.hudTelemetry.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.4.sp
                            ),
                            color = if (isUser) palette.primary else palette.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TacticalConsolePanel(
    headerText: String,
    stateAccent: Color,
    audioLevel: Float,
    isSessionActive: Boolean,
    hudScheme: HudColorScheme,
    inputMode: InputMode,
    silentOutput: Boolean,
    liveScreenWatch: Boolean,
    phoneTaskRunning: Boolean,
    councilActive: Boolean,
    textDraft: String,
    onTextDraftChange: (String) -> Unit,
    onSendText: () -> Unit,
    onToggleInputMode: () -> Unit,
    onToggleSilentOutput: () -> Unit,
    onToggleLiveScreenWatch: () -> Unit,
    onInterruptAutomation: () -> Unit,
    onToggleCouncil: () -> Unit,
    onHeaderLongPress: () -> Unit,
    onToggleSession: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val consoleShape = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(consoleShape)
            .background(palette.surface)
            .border(1.dp, stateAccent.copy(alpha = 0.38f), consoleShape)
    ) {
        // Glowing left accent bar
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(stateAccent)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Text(
                text = headerText,
                style = JarvisTypography.hudTelemetry.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.3.sp
                ),
                color = stateAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                        onLongClick = onHeaderLongPress
                    )
            )

            Spacer(modifier = Modifier.height(7.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Skydive live screen watch toggle pill
                    MiniIconPill(
                        label = if (liveScreenWatch) "LIVE" else "EYE",
                        color = if (liveScreenWatch) palette.accentCyan else palette.secondary,
                        onClick = onToggleLiveScreenWatch
                    ) { color ->
                        EyeVectorIcon(color = color, active = liveScreenWatch)
                    }

                    // The Council (3-orb multi-voice debate) toggle pill
                    MiniIconPill(
                        label = "CNL",
                        color = if (councilActive) palette.accentGold else palette.secondary,
                        onClick = onToggleCouncil
                    ) { color ->
                        CouncilVectorIcon(color = color, active = councilActive)
                    }

                    // Instant mid-task emergency stop pill when automating or streaming screen
                    if (phoneTaskRunning || liveScreenWatch) {
                        MiniIconPill(
                            label = "STOP",
                            color = palette.accentAlert,
                            onClick = onInterruptAutomation
                        ) { color ->
                            StopSquareIcon(color = color)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Voice / Text toggle pill
                    MiniIconPill(
                        label = if (inputMode == InputMode.TEXT) "TXT" else "MIC",
                        color = if (inputMode == InputMode.TEXT) palette.highlight else palette.accentCyan,
                        onClick = onToggleInputMode
                    ) { color ->
                        if (inputMode == InputMode.TEXT) {
                            KeyboardVectorIcon(color)
                        } else {
                            MicVectorIcon(color)
                        }
                    }

                    // Speaker Mute toggle pill
                    MiniIconPill(
                        label = if (silentOutput) "MUTE" else "SPK",
                        color = if (silentOutput) palette.accentAlert else palette.secondary,
                        onClick = onToggleSilentOutput
                    ) { color ->
                        SpeakerVectorIcon(color = color, muted = silentOutput)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (inputMode == InputMode.TEXT) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, palette.gridBorder, CutCornerShape(6.dp))
                        .background(palette.background.copy(alpha = 0.65f), CutCornerShape(6.dp))
                        .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (textDraft.isEmpty()) {
                            Text(
                                text = "ENTER COMMAND...",
                                style = JarvisTypography.hudTelemetry.copy(
                                    fontSize = 11.sp,
                                    letterSpacing = 1.0.sp
                                ),
                                color = palette.secondary.copy(alpha = 0.7f)
                            )
                        }
                        BasicTextField(
                            value = textDraft,
                            onValueChange = onTextDraftChange,
                            singleLine = true,
                            textStyle = JarvisTypography.hudTelemetry.copy(
                                fontSize = 12.sp,
                                letterSpacing = 0.5.sp,
                                color = palette.primary
                            ),
                            cursorBrush = SolidColor(palette.accentCyan),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { onSendText() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(CutCornerShape(4.dp))
                            .background(palette.accentCyan.copy(alpha = 0.18f))
                            .border(1.dp, palette.accentCyan.copy(alpha = 0.75f), CutCornerShape(4.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onSendText
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp)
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
            } else {
                // 20-bar segmented LED audio-level meter
                SegmentedAudioMeter(
                    level = audioLevel,
                    activeColor = stateAccent,
                    inactiveColor = palette.divider
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Tactical Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TacticalButton(
                    label = if (hudScheme == HudColorScheme.STARK_CYAN) "CYAN" else "GOLD",
                    accentColor = palette.accentCyan,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleTheme,
                    icon = { color -> ThemeDiamondIcon(color) }
                )

                TacticalButton(
                    label = if (isSessionActive) "ABORT" else "ENGAGE",
                    accentColor = if (isSessionActive) palette.accentAlert else stateAccent,
                    highlighted = true,
                    modifier = Modifier.weight(1.45f),
                    onClick = onToggleSession,
                    icon = { color -> MicVectorIcon(color) }
                )

                TacticalButton(
                    label = "CONFIG",
                    accentColor = palette.secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenSettings,
                    icon = { color -> GearVectorIcon(color) }
                )
            }
        }
    }
}

@Composable
private fun MiniIconPill(
    label: String,
    color: Color,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalJarvisPalette.current
    val shape = CutCornerShape(4.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(palette.background.copy(alpha = 0.6f))
            .border(1.dp, color.copy(alpha = 0.5f), shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        icon(color)
        Text(
            text = label,
            style = JarvisTypography.hudTelemetry.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            ),
            color = color
        )
    }
}

@Composable
private fun CouncilVectorIcon(color: Color, active: Boolean) {
    Canvas(modifier = Modifier.size(12.dp)) {
        val w = size.width
        val h = size.height
        val r = size.minDimension * if (active) 0.16f else 0.14f
        val top = Offset(w * 0.5f, h * 0.22f)
        val left = Offset(w * 0.20f, h * 0.78f)
        val right = Offset(w * 0.80f, h * 0.78f)
        val stroke = 1.dp.toPx()
        drawLine(color.copy(alpha = 0.55f), top, left, stroke)
        drawLine(color.copy(alpha = 0.55f), top, right, stroke)
        drawLine(color.copy(alpha = 0.55f), left, right, stroke)
        drawCircle(Color(0xFF00E5FF), r, top)
        drawCircle(Color(0xFFFF3B5C), r, left)
        drawCircle(Color(0xFFFFB300), r, right)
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
private fun EyeVectorIcon(color: Color, active: Boolean) {
    val path = remember { Path() }
    Canvas(modifier = Modifier.size(12.dp)) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val stroke = 1.2.dp.toPx()
        path.rewind()
        path.moveTo(w * 0.06f, cy)
        path.cubicTo(w * 0.28f, h * 0.12f, w * 0.72f, h * 0.12f, w * 0.94f, cy)
        path.cubicTo(w * 0.72f, h * 0.88f, w * 0.28f, h * 0.88f, w * 0.06f, cy)
        path.close()
        drawPath(path = path, color = color, style = Stroke(width = stroke))
        if (active) {
            drawCircle(color = color, radius = size.minDimension * 0.19f, center = Offset(cx, cy))
        } else {
            drawCircle(
                color = color,
                radius = size.minDimension * 0.18f,
                center = Offset(cx, cy),
                style = Stroke(width = stroke)
            )
        }
    }
}

@Composable
private fun StopSquareIcon(color: Color) {
    Canvas(modifier = Modifier.size(10.dp)) {
        val pad = size.minDimension * 0.16f
        val side = size.minDimension - pad * 2f
        drawRect(
            color = color,
            topLeft = Offset(pad, pad),
            size = androidx.compose.ui.geometry.Size(side, side)
        )
    }
}

@Composable
private fun KeyboardVectorIcon(color: Color) {
    Canvas(modifier = Modifier.size(11.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.2.dp.toPx()
        drawRect(
            color = color,
            topLeft = Offset(w * 0.08f, h * 0.22f),
            size = androidx.compose.ui.geometry.Size(w * 0.84f, h * 0.58f),
            style = Stroke(width = stroke)
        )
        drawLine(color, Offset(w * 0.24f, h * 0.44f), Offset(w * 0.40f, h * 0.44f), stroke)
        drawLine(color, Offset(w * 0.54f, h * 0.44f), Offset(w * 0.76f, h * 0.44f), stroke)
        drawLine(color, Offset(w * 0.28f, h * 0.64f), Offset(w * 0.72f, h * 0.64f), stroke)
    }
}

@Composable
private fun SpeakerVectorIcon(color: Color, muted: Boolean) {
    val path = remember { Path() }
    Canvas(modifier = Modifier.size(11.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.2.dp.toPx()
        path.rewind()
        path.moveTo(w * 0.10f, h * 0.38f)
        path.lineTo(w * 0.32f, h * 0.38f)
        path.lineTo(w * 0.56f, h * 0.16f)
        path.lineTo(w * 0.56f, h * 0.84f)
        path.lineTo(w * 0.32f, h * 0.62f)
        path.lineTo(w * 0.10f, h * 0.62f)
        path.close()
        drawPath(path = path, color = color, style = Stroke(width = stroke))
        if (muted) {
            drawLine(color, Offset(w * 0.68f, h * 0.30f), Offset(w * 0.94f, h * 0.70f), stroke, StrokeCap.Round)
            drawLine(color, Offset(w * 0.94f, h * 0.30f), Offset(w * 0.68f, h * 0.70f), stroke, StrokeCap.Round)
        } else {
            drawArc(
                color = color,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(w * 0.50f, h * 0.24f),
                size = androidx.compose.ui.geometry.Size(w * 0.40f, h * 0.52f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun SegmentedAudioMeter(
    level: Float,
    activeColor: Color,
    inactiveColor: Color
) {
    val clamped = level.coerceIn(0f, 1f)
    val totalBars = 20
    val litBars = (clamped * totalBars).toInt()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until totalBars) {
            val isLit = i < litBars || (clamped > 0.03f && i == 0)
            val barColor = if (isLit) {
                if (i >= totalBars - 3) activeColor else activeColor.copy(alpha = 0.85f)
            } else {
                inactiveColor
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun TacticalButton(
    label: String,
    accentColor: Color,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalJarvisPalette.current
    val shape = CutCornerShape(6.dp)
    val bg = if (highlighted) accentColor.copy(alpha = 0.14f) else palette.background.copy(alpha = 0.55f)
    val borderAlpha = if (highlighted) 0.78f else 0.42f

    Row(
        modifier = modifier
            .height(38.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, accentColor.copy(alpha = borderAlpha), shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon(accentColor)
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = JarvisTypography.hudTelemetry.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            ),
            color = if (highlighted) palette.primary else accentColor,
            maxLines = 1
        )
    }
}

@Composable
private fun ThemeDiamondIcon(color: Color) {
    val path = remember { Path() }
    Canvas(modifier = Modifier.size(13.dp)) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val r = size.minDimension * 0.44f
        path.rewind()
        path.moveTo(cx, cy - r)
        path.lineTo(cx + r, cy)
        path.lineTo(cx, cy + r)
        path.lineTo(cx - r, cy)
        path.close()
        drawPath(path = path, color = color, style = Stroke(width = 1.6.dp.toPx()))
        drawCircle(color = color, radius = r * 0.32f, center = Offset(cx, cy))
    }
}

@Composable
private fun MicVectorIcon(color: Color) {
    Canvas(modifier = Modifier.size(13.dp)) {
        val cx = size.width * 0.5f
        val w = size.width
        val h = size.height
        val stroke = 1.6.dp.toPx()
        // Capsule mic head
        drawLine(color, Offset(cx, h * 0.14f), Offset(cx, h * 0.52f), stroke * 1.9f, StrokeCap.Round)
        // Cradle arc
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.26f),
            size = androidx.compose.ui.geometry.Size(w * 0.56f, h * 0.44f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        // Stand
        drawLine(color, Offset(cx, h * 0.70f), Offset(cx, h * 0.88f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.32f, h * 0.88f), Offset(w * 0.68f, h * 0.88f), stroke, StrokeCap.Round)
    }
}

@Composable
private fun GearVectorIcon(color: Color) {
    Canvas(modifier = Modifier.size(13.dp)) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val rInner = size.minDimension * 0.22f
        val rMid = size.minDimension * 0.34f
        val rOuter = size.minDimension * 0.46f
        val stroke = 1.4.dp.toPx()

        drawCircle(color = color, radius = rInner, center = Offset(cx, cy), style = Stroke(width = stroke))
        for (i in 0 until 6) {
            val rad = (i * 60.0 * PI / 180.0).toFloat()
            val cosA = cos(rad)
            val sinA = sin(rad)
            drawLine(
                color = color,
                start = Offset(cx + cosA * rMid, cy + sinA * rMid),
                end = Offset(cx + cosA * rOuter, cy + sinA * rOuter),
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

private fun formatClockNow(): String {
    return SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
}

private fun readBatteryPercent(context: Context): Int {
    return runCatching {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (pct in 0..100) pct else -1
    }.getOrDefault(-1)
}
