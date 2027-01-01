package com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.AppUpdater
import com.jarvis.assistant.data.HudColorScheme
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.PersonalityVibe
import com.jarvis.assistant.data.UpdateState
import com.jarvis.assistant.data.VoiceAccent
import com.jarvis.assistant.service.JarvisController
import com.jarvis.assistant.service.JarvisTileService
import com.jarvis.assistant.ui.home.HomeScreen
import com.jarvis.assistant.ui.settings.AccessibilityExplainerView
import com.jarvis.assistant.ui.settings.ApiKeyEntryView
import com.jarvis.assistant.ui.settings.SettingsScreen
import com.jarvis.assistant.ui.settings.VoicePickerScreen
import com.jarvis.assistant.ui.theme.JarvisTheme
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

class MainActivity : ComponentActivity() {

    private enum class Route {
        HOME,
        SETTINGS,
        API_KEY,
        VOICE_PICKER,
        ACCESSIBILITY_EXPLAINER
    }

    private lateinit var controller: JarvisController
    private var showBatteryPrompt by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        controller.syncWakeWordServiceState()
        maybeShowBatteryPrompt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = JarvisController.getInstance(applicationContext)
        requestStartupPermissions()
        handleTileIntent(intent)

        setContent {
            val isDark by controller.prefs.isDarkThemeFlow.collectAsState()
            val hudScheme by controller.prefs.hudThemeFlow.collectAsState()
            val activePersona by controller.prefs.activePersonaFlow.collectAsState()
            val orbState by controller.orbState.collectAsState()
            val audioLevel by controller.audioLevel.collectAsState()
            val hasApiKey by controller.prefs.hasApiKeyFlow.collectAsState()
            val apiKeys by controller.prefs.apiKeysFlow.collectAsState()
            val activeKeyIndex by controller.prefs.activeKeyIndexFlow.collectAsState()
            val maskedKey by controller.prefs.maskedApiKeyFlow.collectAsState()
            val updateState by AppUpdater.stateFlow.collectAsState()
            val updateScope = rememberCoroutineScope()
            LaunchedEffect(Unit) {
                AppUpdater.checkForUpdate(silent = true)
            }
            val selectedModel by controller.prefs.modelFlow.collectAsState()
            val selectedVoice by controller.prefs.voiceFlow.collectAsState()
            val voiceAccent by controller.prefs.voiceAccentFlow.collectAsState()
            val personalityVibe by controller.prefs.personalityVibeFlow.collectAsState()
            val hdAudioEnabled by controller.prefs.hdAudioEnabledFlow.collectAsState()
            val affectiveDialogEnabled by controller.prefs.affectiveDialogEnabledFlow.collectAsState()
            val userName by controller.prefs.userNameFlow.collectAsState()
            val language by controller.prefs.languageFlow.collectAsState()
            val wakeWordEnabled by controller.prefs.wakeWordEnabledFlow.collectAsState()
            val webSearchEnabled by controller.prefs.webSearchEnabledFlow.collectAsState()
            val floatingOrbEnabled by controller.prefs.floatingOrbEnabledFlow.collectAsState()
            val memories by controller.memoryRepository.allMemoriesFlow.collectAsState()
            val inputMode by controller.inputMode.collectAsState()
            val silentOutput by controller.silentOutput.collectAsState()
            val liveScreenWatch by controller.liveScreenWatch.collectAsState()
            val phoneTaskRunning by controller.phoneTaskRunning.collectAsState()
            val councilState by controller.councilState.collectAsState()
            val systemStats by controller.systemRpg.statsFlow.collectAsState()
            val transcript by controller.transcript.collectAsState()
            val transientError by controller.transientError.collectAsState()
            val hudToolStatus by controller.hudToolStatus.collectAsState()

            var route by remember { mutableStateOf(Route.HOME) }

            BackHandler(enabled = route != Route.HOME) {
                route = when (route) {
                    Route.API_KEY, Route.VOICE_PICKER, Route.ACCESSIBILITY_EXPLAINER -> Route.SETTINGS
                    Route.SETTINGS -> Route.HOME
                    Route.HOME -> Route.HOME
                }
            }

            JarvisTheme(hudScheme = hudScheme, isDark = isDark) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AnimatedContent(
                        targetState = route,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(220)) togetherWith
                                fadeOut(animationSpec = tween(180))
                        },
                        label = "jarvis_nav"
                    ) { currentRoute ->
                        when (currentRoute) {
                            Route.HOME -> HomeScreen(
                                orbState = orbState,
                                audioLevel = audioLevel,
                                hasApiKey = hasApiKey,
                                selectedModel = selectedModel,
                                wakeWordEnabled = wakeWordEnabled,
                                hudScheme = hudScheme,
                                activePersona = activePersona,
                                transientError = transientError,
                                toolStatus = hudToolStatus,
                                inputMode = inputMode,
                                silentOutput = silentOutput,
                                liveScreenWatch = liveScreenWatch,
                                phoneTaskRunning = phoneTaskRunning,
                                councilState = councilState,
                                systemStats = systemStats,
                                transcript = transcript,
                                onOrbTap = { controller.toggleManualSession() },
                                onTogglePersona = { controller.togglePersona() },
                                onToggleHudTheme = {
                                    val all = HudColorScheme.entries
                                    val nextIdx = (all.indexOf(hudScheme) + 1) % all.size
                                    controller.prefs.setHudTheme(all[nextIdx])
                                },
                                onToggleInputMode = { controller.toggleInputMode() },
                                onToggleSilentOutput = { controller.toggleSilentOutput() },
                                onToggleLiveScreenWatch = { controller.toggleLiveScreenWatch() },
                                onInterruptAutomation = { controller.interruptAndStopAutomation() },
                                onToggleCouncil = {
                                    if (councilState.phase != com.jarvis.assistant.service.CouncilPhase.IDLE) {
                                        controller.stopCouncil()
                                    } else {
                                        controller.startCouncil()
                                    }
                                },
                                onCompleteQuest = { questId ->
                                    controller.systemRpg.completeQuest(questId)
                                },
                                onSendTextCommand = { text -> controller.sendTypedCommand(text) },
                                onClearTranscript = { controller.clearTranscript() },
                                onOpenSettings = { route = Route.SETTINGS }
                            )

                            Route.SETTINGS -> SettingsScreen(
                                maskedApiKey = maskedKey,
                                activePersona = activePersona,
                                selectedModel = selectedModel,
                                selectedVoice = selectedVoice,
                                voiceAccent = voiceAccent,
                                personalityVibe = personalityVibe,
                                hdAudioEnabled = hdAudioEnabled,
                                affectiveDialogEnabled = affectiveDialogEnabled,
                                hudScheme = hudScheme,
                                userName = userName,
                                language = language,
                                wakeWordEnabled = wakeWordEnabled,
                                webSearchEnabled = webSearchEnabled,
                                floatingOrbEnabled = floatingOrbEnabled,
                                memories = memories,
                                isDarkTheme = isDark,
                                onBack = { route = Route.HOME },
                                onOpenApiKey = { route = Route.API_KEY },
                                onTogglePersona = { controller.togglePersona() },
                                onCycleModel = {
                                    val models = JarvisConstants.LIVE_MODELS
                                    val nextIdx = (models.indexOf(selectedModel) + 1) % models.size
                                    controller.prefs.setModel(models[nextIdx])
                                },
                                onOpenVoicePicker = { route = Route.VOICE_PICKER },
                                onCycleAccent = {
                                    val all = VoiceAccent.entries
                                    val nextIdx = (all.indexOf(voiceAccent) + 1) % all.size
                                    controller.prefs.setVoiceAccent(all[nextIdx])
                                },
                                onCyclePersonalityVibe = {
                                    val all = PersonalityVibe.entries
                                    val nextIdx = (all.indexOf(personalityVibe) + 1) % all.size
                                    controller.prefs.setPersonalityVibe(all[nextIdx])
                                },
                                onToggleHdAudio = { enabled ->
                                    controller.prefs.setHdAudioEnabled(enabled)
                                },
                                onToggleAffectiveDialog = { enabled ->
                                    controller.prefs.setAffectiveDialogEnabled(enabled)
                                },
                                onToggleHudTheme = {
                                    val all = HudColorScheme.entries
                                    val nextIdx = (all.indexOf(hudScheme) + 1) % all.size
                                    controller.prefs.setHudTheme(all[nextIdx])
                                },
                                onSaveUserName = { name -> controller.prefs.setUserName(name) },
                                onCycleLanguage = {
                                    val langs = listOf("auto", "english", "hinglish", "hindi")
                                    val nextIdx = (langs.indexOf(language.lowercase()) + 1) % langs.size
                                    controller.prefs.setLanguage(langs[nextIdx])
                                },
                                onToggleWakeWord = { enabled ->
                                    controller.prefs.setWakeWordEnabled(enabled)
                                    controller.syncWakeWordServiceState()
                                },
                                onToggleWebSearch = { enabled ->
                                    controller.prefs.setWebSearchEnabled(enabled)
                                },
                                onToggleFloatingOrb = { enabled ->
                                    controller.prefs.setFloatingOrbEnabled(enabled)
                                    controller.syncOverlayState()
                                },
                                onDeleteMemory = { key ->
                                    controller.memoryRepository.deleteMemoryAsync(key)
                                },
                                onClearAllMemories = {
                                    controller.memoryRepository.clearAllMemoriesAsync()
                                },
                                onToggleTheme = { dark ->
                                    controller.prefs.setDarkTheme(dark)
                                },
                                onOpenPhoneControlExplainer = {
                                    route = Route.ACCESSIBILITY_EXPLAINER
                                }
                            )

                            Route.API_KEY -> ApiKeyEntryView(
                                initialKey = controller.prefs.getApiKey().orEmpty(),
                                apiKeys = apiKeys,
                                activeKeyIndex = activeKeyIndex,
                                selectedModel = selectedModel,
                                onSave = { key ->
                                    controller.prefs.setApiKey(key)
                                    route = Route.SETTINGS
                                },
                                onAddBackupKey = { key ->
                                    controller.prefs.addApiKey(key)
                                },
                                onSelectKeyIndex = { idx ->
                                    controller.prefs.setActiveKeyIndex(idx)
                                },
                                onRemoveKeyIndex = { idx ->
                                    controller.prefs.removeApiKey(idx)
                                },
                                onClear = {
                                    controller.prefs.clearApiKey()
                                },
                                onCancel = { route = Route.SETTINGS }
                            )

                            Route.VOICE_PICKER -> VoicePickerScreen(
                                prefs = controller.prefs,
                                selectedVoice = selectedVoice,
                                onSelectVoice = { voice -> controller.prefs.setVoice(voice) },
                                onBack = { route = Route.SETTINGS }
                            )

                            Route.ACCESSIBILITY_EXPLAINER -> AccessibilityExplainerView(
                                onBack = { route = Route.SETTINGS }
                            )
                        }
                    }

                    val activeUpdate = updateState
                    if (activeUpdate is UpdateState.Available ||
                        activeUpdate is UpdateState.Downloading ||
                        activeUpdate is UpdateState.ReadyToInstall
                    ) {
                        UpdateBanner(
                            state = activeUpdate,
                            onAction = {
                                when (activeUpdate) {
                                    is UpdateState.Available -> {
                                        updateScope.launch {
                                            AppUpdater.downloadAndInstall(applicationContext, activeUpdate.apkUrl)
                                        }
                                    }
                                    is UpdateState.ReadyToInstall -> {
                                        AppUpdater.launchInstaller(applicationContext, activeUpdate.apkFile)
                                    }
                                    else -> Unit
                                }
                            },
                            onDismiss = { AppUpdater.dismiss() },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 56.dp, start = 16.dp, end = 16.dp)
                        )
                    }

                    if (showBatteryPrompt) {
                        BatteryExemptionOverlay(
                            onAllow = {
                                controller.prefs.markBatteryPromptShown()
                                showBatteryPrompt = false
                                openBatteryExemptionSettings()
                            },
                            onDismiss = {
                                controller.prefs.markBatteryPromptShown()
                                showBatteryPrompt = false
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleTileIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        controller.setAppInForeground(true)
        controller.syncWakeWordServiceState()
    }

    override fun onStop() {
        super.onStop()
        controller.setAppInForeground(false)
    }

    private fun handleTileIntent(intent: Intent?) {
        if (intent?.action == JarvisTileService.ACTION_QUICK_ENGAGE) {
            intent.action = null
            if (!controller.isSessionActive()) {
                controller.toggleManualSession()
            }
        }
    }

    private fun requestStartupPermissions() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            controller.syncWakeWordServiceState()
            maybeShowBatteryPrompt()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun maybeShowBatteryPrompt() {
        if (!controller.prefs.isWakeWordEnabled() || controller.prefs.hasShownBatteryPrompt()) {
            return
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            showBatteryPrompt = true
        } else {
            controller.prefs.markBatteryPromptShown()
        }
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryExemptionSettings() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }
}

@Composable
private fun BatteryExemptionOverlay(
    onAllow: () -> Unit,
    onDismiss: () -> Unit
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
                .border(onePx, palette.divider)
                .padding(22.dp)
        ) {
            Text(
                text = "background wake word",
                style = JarvisTypography.statusMono,
                color = palette.primary
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Allow unrestricted battery use so Jarvis can keep listening for \"Wake up Jarvis\" when the screen is off.",
                style = JarvisTypography.bodyLight,
                color = palette.secondary
            )
            Spacer(modifier = Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "later",
                    style = JarvisTypography.statusMono,
                    color = palette.secondary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Text(
                    text = "allow",
                    style = JarvisTypography.statusMono,
                    color = palette.primary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onAllow
                        )
                        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun UpdateBanner(
    state: UpdateState,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    val label = when (state) {
        is UpdateState.Available -> "UPDATE v${state.versionName} READY"
        is UpdateState.Downloading -> "DOWNLOADING ${state.percent}%"
        is UpdateState.ReadyToInstall -> "TAP TO INSTALL UPDATE"
        else -> return
    }
    val actionLabel = when (state) {
        is UpdateState.Available -> "update"
        is UpdateState.Downloading -> "..."
        is UpdateState.ReadyToInstall -> "install"
        else -> ""
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.surface)
            .border(onePx, palette.accentCyan)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = JarvisTypography.hudTelemetry,
            color = palette.primary
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state !is UpdateState.Downloading) {
                Text(
                    text = actionLabel,
                    style = JarvisTypography.statusMono,
                    color = palette.accentCyan,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAction
                    )
                )
                Text(
                    text = "×",
                    style = JarvisTypography.titleLight,
                    color = palette.secondary,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
                )
            }
        }
    }
}
