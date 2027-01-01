package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.assistant.data.AppUpdater
import com.jarvis.assistant.data.AssistantPersona
import com.jarvis.assistant.data.DiagnosticEntry
import com.jarvis.assistant.data.UpdateState
import com.jarvis.assistant.data.DiagnosticLog
import com.jarvis.assistant.data.HudColorScheme
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.PersonalityVibe
import com.jarvis.assistant.data.VoiceAccent
import com.jarvis.assistant.data.memory.MemoryEntity
import com.jarvis.assistant.service.JarvisAccessibilityService
import com.jarvis.assistant.service.JarvisNotificationListener
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/**
 * Full-screen high-contrast settings with hairline rows, model toggle, voice picker, and profile controls.
 */
@Composable
fun SettingsScreen(
    maskedApiKey: String,
    activePersona: AssistantPersona = AssistantPersona.JARVIS,
    selectedModel: String,
    selectedVoice: String,
    voiceAccent: VoiceAccent,
    personalityVibe: PersonalityVibe,
    hdAudioEnabled: Boolean,
    affectiveDialogEnabled: Boolean,
    hudScheme: HudColorScheme,
    userName: String,
    language: String,
    wakeWordEnabled: Boolean,
    webSearchEnabled: Boolean,
    floatingOrbEnabled: Boolean,
    memories: List<MemoryEntity>,
    isDarkTheme: Boolean,
    onBack: () -> Unit,
    onOpenApiKey: () -> Unit,
    onTogglePersona: () -> Unit = {},
    onCycleModel: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onCycleAccent: () -> Unit,
    onCyclePersonalityVibe: () -> Unit,
    onToggleHdAudio: (Boolean) -> Unit,
    onToggleAffectiveDialog: (Boolean) -> Unit,
    onToggleHudTheme: () -> Unit,
    onSaveUserName: (String) -> Unit,
    onCycleLanguage: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleWebSearch: (Boolean) -> Unit,
    onToggleFloatingOrb: (Boolean) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onClearAllMemories: () -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onOpenPhoneControlExplainer: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var accessibilityOn by remember {
        mutableStateOf(JarvisAccessibilityService.isEnabled(context))
    }
    var notificationAccessOn by remember {
        mutableStateOf(JarvisNotificationListener.isEnabled(context))
    }
    var overlayPermissionOn by remember {
        mutableStateOf(Settings.canDrawOverlays(context))
    }
    var editingName by remember { mutableStateOf(false) }
    var draftName by remember(userName) { mutableStateOf(userName) }
    var showMemoryBank by remember { mutableStateOf(false) }
    var showDiagnosticLog by remember { mutableStateOf(false) }
    val diagnosticLogs by DiagnosticLog.entriesFlow.collectAsState()
    val updateState by AppUpdater.stateFlow.collectAsState()
    val updateScope = rememberCoroutineScope()
    val hasDiagnosticError = diagnosticLogs.any {
        it.tag == "WS_ERR" || it.tag == "WS_CLOSE" || it.tag == "WS_FAIL" || it.tag == "APP"
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityOn = JarvisAccessibilityService.isEnabled(context)
                notificationAccessOn = JarvisNotificationListener.isEnabled(context)
                overlayPermissionOn = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            SettingsTopBar(title = "settings", backLabel = "done", onBack = onBack)

            Spacer(modifier = Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                HairlineDivider()

                // Row 1 - api key
                SettingsActionRow(
                    label = "api key",
                    value = maskedApiKey,
                    valueColor = if (maskedApiKey == "not set") palette.accentGold else palette.secondary,
                    onClick = onOpenApiKey
                )
                HairlineDivider()

                // Row 1b - AI persona switcher (Jarvis / Maya)
                SettingsActionRow(
                    label = "AI Persona",
                    value = activePersona.displayName,
                    valueColor = palette.accentCyan,
                    onClick = onTogglePersona
                )
                HairlineDivider()

                // Row 2 - live model
                SettingsActionRow(
                    label = "model",
                    value = JarvisConstants.modelDisplayName(selectedModel),
                    valueColor = palette.accentCyan,
                    onClick = onCycleModel
                )
                HairlineDivider()

                // Row 3 - voice
                SettingsActionRow(
                    label = "voice",
                    value = selectedVoice.lowercase(),
                    valueColor = palette.accentCyan,
                    onClick = onOpenVoicePicker
                )
                HairlineDivider()

                // Row 3b - accent / locale
                SettingsActionRow(
                    label = "Accent / Locale",
                    value = voiceAccent.label,
                    valueColor = palette.accentCyan,
                    onClick = onCycleAccent
                )
                HairlineDivider()

                // Row 3c - personality vibe
                SettingsActionRow(
                    label = "Personality Vibe",
                    value = personalityVibe.label,
                    valueColor = palette.accentCyan,
                    onClick = onCyclePersonalityVibe
                )
                HairlineDivider()

                // Row 3d - HD media audio
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onToggleHdAudio(!hdAudioEnabled) }
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "HD Media Audio",
                        style = JarvisTypography.bodyLight,
                        color = palette.primary
                    )
                    MonochromeSwitch(
                        checked = hdAudioEnabled,
                        onCheckedChange = onToggleHdAudio
                    )
                }
                HairlineDivider()

                // Row 3e - affective dialog
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onToggleAffectiveDialog(!affectiveDialogEnabled) }
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Affective Dialog",
                        style = JarvisTypography.bodyLight,
                        color = palette.primary
                    )
                    MonochromeSwitch(
                        checked = affectiveDialogEnabled,
                        onCheckedChange = onToggleAffectiveDialog
                    )
                }
                HairlineDivider()

                // Row 4 - HUD Color (Stark Cyan vs Jarvis Gold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onToggleHudTheme
                        )
                        .padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "HUD Color",
                        style = JarvisTypography.bodyLight,
                        color = palette.primary
                    )
                    Box(
                        modifier = Modifier
                            .border(1.dp, palette.accentCyan.copy(alpha = 0.65f))
                            .background(palette.surface)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = hudScheme.label,
                            style = JarvisTypography.statusMono,
                            color = palette.accentCyan
                        )
                    }
                }
                HairlineDivider()

                // Row 5 - wake word
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onToggleWakeWord(!wakeWordEnabled) }
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "wake word",
                        style = JarvisTypography.bodyLight,
                        color = palette.primary
                    )
                    MonochromeSwitch(
                        checked = wakeWordEnabled,
                        onCheckedChange = onToggleWakeWord
                    )
                }
                HairlineDivider()

                // Row 6 - live web search
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onToggleWebSearch(!webSearchEnabled) }
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Web Search",
                        style = JarvisTypography.bodyLight,
                        color = palette.primary
                    )
                    MonochromeSwitch(
                        checked = webSearchEnabled,
                        onCheckedChange = onToggleWebSearch
                    )
                }
                HairlineDivider()

                // Row 7 - user name
                SettingsActionRow(
                    label = "your name",
                    value = userName.ifBlank { "not set" },
                    onClick = {
                        draftName = userName
                        editingName = true
                    }
                )
                HairlineDivider()

                // Row 6 - language
                SettingsActionRow(
                    label = "language",
                    value = language.lowercase(),
                    onClick = onCycleLanguage
                )
                HairlineDivider()

                // Row 7 - theme
                SettingsActionRow(
                    label = "theme",
                    value = if (isDarkTheme) "dark" else "light",
                    onClick = { onToggleTheme(!isDarkTheme) }
                )
                HairlineDivider()

                // Row 9 - phone control
                SettingsActionRow(
                    label = "phone control",
                    value = if (accessibilityOn) "on" else "off",
                    valueColor = if (accessibilityOn) palette.accentCyan else palette.secondary,
                    onClick = onOpenPhoneControlExplainer
                )
                HairlineDivider()

                // Row 10 - notification access
                SettingsActionRow(
                    label = "Notification Access",
                    value = if (notificationAccessOn) "on" else "off",
                    valueColor = if (notificationAccessOn) palette.accentCyan else palette.secondary,
                    onClick = {
                        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(intent) }
                    }
                )
                HairlineDivider()

                // Row 11 - floating mini-orb
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            val next = !floatingOrbEnabled
                            if (next && !Settings.canDrawOverlays(context)) {
                                openOverlayPermissionSettings(context)
                            }
                            onToggleFloatingOrb(next)
                        }
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Floating Mini-Orb",
                        style = JarvisTypography.bodyLight,
                        color = palette.primary
                    )
                    MonochromeSwitch(
                        checked = floatingOrbEnabled,
                        onCheckedChange = { next ->
                            if (next && !Settings.canDrawOverlays(context)) {
                                openOverlayPermissionSettings(context)
                            }
                            onToggleFloatingOrb(next)
                        }
                    )
                }
                HairlineDivider()

                // Row 12 - overlay permission
                SettingsActionRow(
                    label = "Overlay Permission",
                    value = if (overlayPermissionOn) "on" else "off",
                    valueColor = if (overlayPermissionOn) palette.accentCyan else palette.secondary,
                    onClick = { openOverlayPermissionSettings(context) }
                )
                HairlineDivider()

                // Row 13 - memory bank
                SettingsActionRow(
                    label = "Memory Bank",
                    value = "${memories.size} saved",
                    valueColor = palette.accentCyan,
                    onClick = { showMemoryBank = true }
                )
                HairlineDivider()

                // Row 14 - error / debug log
                SettingsActionRow(
                    label = "Error / Debug Log",
                    value = if (diagnosticLogs.isEmpty()) "empty" else "${diagnosticLogs.size} events",
                    valueColor = if (hasDiagnosticError) palette.accentAlert else palette.secondary,
                    onClick = { showDiagnosticLog = true }
                )
                HairlineDivider()

                // Row 15 - in-app auto-updater (GitHub Releases)
                val updateLabel = when (val st = updateState) {
                    is UpdateState.Idle -> "v${AppUpdater.currentVersionName} (check)"
                    is UpdateState.Checking -> "checking..."
                    is UpdateState.UpToDate -> "v${AppUpdater.currentVersionName} (latest)"
                    is UpdateState.Available -> "update v${st.versionName}"
                    is UpdateState.Downloading -> "downloading ${st.percent}%"
                    is UpdateState.ReadyToInstall -> "tap to install"
                    is UpdateState.Error -> "error: ${st.message.take(26)}"
                }
                val updateColor = when (updateState) {
                    is UpdateState.Available, is UpdateState.ReadyToInstall -> palette.accentCyan
                    is UpdateState.Downloading -> palette.accentGold
                    is UpdateState.Error -> palette.accentAlert
                    else -> palette.secondary
                }
                SettingsActionRow(
                    label = "App Updates",
                    value = updateLabel,
                    valueColor = updateColor,
                    onClick = {
                        when (val st = updateState) {
                            is UpdateState.Available -> updateScope.launch {
                                AppUpdater.downloadAndInstall(context, st.apkUrl)
                            }
                            is UpdateState.ReadyToInstall -> AppUpdater.launchInstaller(context, st.apkFile)
                            is UpdateState.Checking, is UpdateState.Downloading -> Unit
                            else -> updateScope.launch {
                                AppUpdater.checkForUpdate(silent = false)
                            }
                        }
                    }
                )
                HairlineDivider()
            }
        }

        if (editingName) {
            NameEditOverlay(
                draft = draftName,
                onDraftChange = { draftName = it },
                onCancel = { editingName = false },
                onSave = {
                    onSaveUserName(draftName)
                    editingName = false
                }
            )
        }

        if (showMemoryBank) {
            MemoryBankOverlay(
                memories = memories,
                onDelete = onDeleteMemory,
                onClearAll = onClearAllMemories,
                onClose = { showMemoryBank = false }
            )
        }

        if (showDiagnosticLog) {
            DiagnosticLogOverlay(
                entries = diagnosticLogs,
                selectedModel = selectedModel,
                onClear = { DiagnosticLog.clear() },
                onClose = { showDiagnosticLog = false }
            )
        }
    }
}

private fun openOverlayPermissionSettings(context: android.content.Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }
}

@Composable
private fun MemoryBankOverlay(
    memories: List<MemoryEntity>,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    var confirmClear by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.92f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.background)
                .border(onePx, palette.accentCyan.copy(alpha = 0.55f))
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "memory bank [${memories.size}]",
                    style = JarvisTypography.statusMono,
                    color = palette.accentCyan
                )
                Text(
                    text = "close",
                    style = JarvisTypography.statusMono,
                    color = palette.secondary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClose
                        )
                        .padding(4.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HairlineDivider()

            if (memories.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "no saved memories yet",
                        style = JarvisTypography.hudTelemetry,
                        color = palette.secondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    items(memories, key = { it.memoryKey }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "[${item.category}] ${item.memoryKey}",
                                    style = JarvisTypography.hudTelemetry,
                                    color = palette.accentCyan
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = item.content,
                                    style = JarvisTypography.bodyLight,
                                    color = palette.primary
                                )
                            }
                            Text(
                                text = "×",
                                style = JarvisTypography.titleLight,
                                color = palette.accentAlert,
                                modifier = Modifier
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { onDelete(item.memoryKey) }
                                    .padding(start = 12.dp, top = 2.dp, bottom = 2.dp)
                            )
                        }
                        HairlineDivider()
                    }
                }
            }

            if (memories.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (confirmClear) {
                        Text(
                            text = "cancel",
                            style = JarvisTypography.statusMono,
                            color = palette.secondary,
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { confirmClear = false }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                        Text(
                            text = "confirm clear all",
                            style = JarvisTypography.statusMono,
                            color = palette.accentAlert,
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    onClearAll()
                                    confirmClear = false
                                }
                                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp)
                        )
                    } else {
                        Text(
                            text = "clear all",
                            style = JarvisTypography.statusMono,
                            color = palette.accentAlert,
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { confirmClear = true }
                                .padding(vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticLogOverlay(
    entries: List<DiagnosticEntry>,
    selectedModel: String,
    onClear: () -> Unit,
    onClose: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val clipboard = LocalClipboardManager.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    var copied by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.94f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.background)
                .border(onePx, palette.accentCyan.copy(alpha = 0.55f))
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "error / debug log [${entries.size}]",
                    style = JarvisTypography.statusMono,
                    color = palette.accentCyan
                )
                Text(
                    text = "close",
                    style = JarvisTypography.statusMono,
                    color = palette.secondary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClose
                        )
                        .padding(4.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HairlineDivider()

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "no errors or events yet",
                        style = JarvisTypography.hudTelemetry,
                        color = palette.secondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    items(entries, key = { it.id }) { item ->
                        val tagColor = when (item.tag) {
                            "WS_OK" -> palette.accentCyan
                            "WS_RETRY" -> palette.accentGold
                            else -> palette.accentAlert
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                text = "[${item.timestamp}] [${item.tag}]",
                                style = JarvisTypography.hudTelemetry,
                                color = tagColor
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = item.message,
                                style = JarvisTypography.bodyLight,
                                color = palette.primary
                            )
                        }
                        HairlineDivider()
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "clear",
                    style = JarvisTypography.statusMono,
                    color = if (entries.isNotEmpty()) palette.accentAlert else palette.secondary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            onClear()
                            copied = false
                        }
                        .padding(vertical = 6.dp)
                )
                Text(
                    text = if (copied) "copied!" else "copy all",
                    style = JarvisTypography.statusMono,
                    color = palette.accentCyan,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            clipboard.setText(
                                AnnotatedString(DiagnosticLog.formatForCopy(selectedModel))
                            )
                            copied = true
                        }
                        .padding(vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsActionRow(
    label: String,
    value: String,
    valueColor: Color = LocalJarvisPalette.current.secondary,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = JarvisTypography.bodyLight,
            color = palette.primary
        )
        Text(
            text = value,
            style = JarvisTypography.statusMono,
            color = valueColor
        )
    }
}

@Composable
private fun NameEditOverlay(
    draft: String,
    onDraftChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.88f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.background)
                .border(onePx, palette.accentCyan.copy(alpha = 0.55f))
                .padding(22.dp)
        ) {
            Text(
                text = "your name",
                style = JarvisTypography.statusMono,
                color = palette.accentCyan
            )
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(onePx, palette.divider)
                    .padding(horizontal = 12.dp, vertical = 14.dp)
            ) {
                if (draft.isEmpty()) {
                    Text(
                        text = "enter name",
                        style = JarvisTypography.bodyLight,
                        color = palette.secondary
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { onDraftChange(it.take(48)) },
                    singleLine = true,
                    textStyle = JarvisTypography.bodyLight.copy(color = palette.primary),
                    cursorBrush = SolidColor(palette.accentCyan),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "cancel",
                    style = JarvisTypography.statusMono,
                    color = palette.secondary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onCancel
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Text(
                    text = "save",
                    style = JarvisTypography.statusMono,
                    color = palette.accentCyan,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onSave
                        )
                        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp)
                )
            }
        }
    }
}
