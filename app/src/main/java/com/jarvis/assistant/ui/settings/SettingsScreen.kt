package com.jarvis.assistant.ui.settings

import android.content.Intent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.assistant.data.HudColorScheme
import com.jarvis.assistant.data.JarvisConstants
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
    selectedModel: String,
    selectedVoice: String,
    hudScheme: HudColorScheme,
    userName: String,
    language: String,
    wakeWordEnabled: Boolean,
    webSearchEnabled: Boolean,
    isDarkTheme: Boolean,
    onBack: () -> Unit,
    onOpenApiKey: () -> Unit,
    onCycleModel: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onToggleHudTheme: () -> Unit,
    onSaveUserName: (String) -> Unit,
    onCycleLanguage: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleWebSearch: (Boolean) -> Unit,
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
    var editingName by remember { mutableStateOf(false) }
    var draftName by remember(userName) { mutableStateOf(userName) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityOn = JarvisAccessibilityService.isEnabled(context)
                notificationAccessOn = JarvisNotificationListener.isEnabled(context)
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
