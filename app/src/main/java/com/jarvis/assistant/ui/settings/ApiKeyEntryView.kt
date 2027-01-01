package com.jarvis.assistant.ui.settings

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.live.GeminiLiveClient
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlinx.coroutines.launch

/**
 * Monochrome Gemini API key entry view with paste, clear, live WebSocket test, save, and cancel.
 */
@Composable
fun ApiKeyEntryView(
    initialKey: String,
    apiKeys: List<String> = if (initialKey.isNotBlank()) listOf(initialKey) else emptyList(),
    activeKeyIndex: Int = 0,
    selectedModel: String,
    onSave: (String) -> Unit,
    onAddBackupKey: (String) -> Unit = { onSave(it) },
    onSelectKeyIndex: (Int) -> Unit = {},
    onRemoveKeyIndex: (Int) -> Unit = {},
    onClear: () -> Unit,
    onCancel: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val onePx = with(LocalDensity.current) { 1.toDp() }

    var draft by remember { mutableStateOf("") }
    var testOk by remember { mutableStateOf<Boolean?>(null) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState())
    ) {
        SettingsTopBar(title = "api keys", backLabel = "done", onBack = onCancel)

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "add multiple free gemini keys — auto-switches when quota (ws 1011) hits.",
            style = JarvisTypography.bodyLight,
            color = palette.secondary
        )

        Spacer(modifier = Modifier.height(16.dp))

        if (apiKeys.isNotEmpty()) {
            Text(
                text = "saved keys [${apiKeys.size}]",
                style = JarvisTypography.hudTelemetry,
                color = palette.accentCyan
            )
            Spacer(modifier = Modifier.height(8.dp))
            apiKeys.forEachIndexed { idx, key ->
                val isActive = idx == activeKeyIndex
                val masked = if (key.length <= 4) "••••" else "••••••${key.takeLast(4)}"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(onePx, if (isActive) palette.accentCyan else palette.divider)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "key ${idx + 1}  $masked",
                        style = JarvisTypography.statusMono,
                        color = if (isActive) palette.primary else palette.secondary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isActive) "active" else "use",
                            style = JarvisTypography.hudTelemetry,
                            color = if (isActive) palette.accentCyan else palette.secondary,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelectKeyIndex(idx) }
                        )
                        Text(
                            text = "×",
                            style = JarvisTypography.titleLight,
                            color = palette.accentAlert,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onRemoveKeyIndex(idx) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .border(onePx, palette.divider)
                .padding(horizontal = 14.dp, vertical = 16.dp)
        ) {
            if (draft.isEmpty()) {
                Text(
                    text = if (apiKeys.isEmpty()) "paste gemini api key" else "paste backup api key",
                    style = JarvisTypography.bodyLight,
                    color = palette.secondary
                )
            }
            BasicTextField(
                value = draft,
                onValueChange = {
                    draft = it.filterNot { ch -> ch.isWhitespace() }
                    testOk = null
                    testStatus = null
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                textStyle = JarvisTypography.bodyLight.copy(color = palette.primary),
                cursorBrush = SolidColor(palette.primary),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MonoTextAction("paste") {
                val clipText = clipboard.getText()?.text?.filterNot { it.isWhitespace() }
                if (!clipText.isNullOrEmpty()) {
                    draft = clipText
                    testOk = null
                    testStatus = null
                }
            }

            MonoTextAction("add key", color = palette.accentCyan) {
                if (draft.isNotBlank()) {
                    onAddBackupKey(draft)
                    draft = ""
                    testOk = true
                    testStatus = "saved to pool"
                } else {
                    testOk = false
                    testStatus = "paste a key first"
                }
            }

            MonoTextAction(if (testing) "testing..." else "test") {
                val target = draft.ifBlank { apiKeys.getOrNull(activeKeyIndex).orEmpty() }
                if (testing || target.isBlank()) {
                    if (target.isBlank()) {
                        testOk = false
                        testStatus = "failed: empty api key"
                    }
                    return@MonoTextAction
                }
                testing = true
                testOk = null
                testStatus = null
                scope.launch {
                    val res = GeminiLiveClient.testConnectionDetailed(target, selectedModel)
                    testOk = res.ok
                    testStatus = if (res.ok) {
                        "ok [${JarvisConstants.modelShortTag(selectedModel)}]"
                    } else {
                        "failed [${JarvisConstants.modelShortTag(selectedModel)}]: ${res.detail}"
                    }
                    testing = false
                }
            }
        }

        testStatus?.let { status ->
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = status,
                style = JarvisTypography.statusMono,
                color = if (testOk == true) palette.accentCyan else palette.accentAlert
            )
        }

        Spacer(modifier = Modifier.weight(1f, fill = true))

        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MonoTextAction("clear all", color = palette.accentAlert) {
                draft = ""
                testStatus = null
                onClear()
            }
            MonoTextAction("done", color = palette.primary) {
                if (draft.isNotBlank()) {
                    onSave(draft)
                } else {
                    onCancel()
                }
            }
        }
    }
}

@Composable
private fun MonoTextAction(
    label: String,
    color: androidx.compose.ui.graphics.Color = LocalJarvisPalette.current.primary,
    onClick: () -> Unit
) {
    Text(
        text = label,
        style = JarvisTypography.statusMono,
        color = color,
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 6.dp)
    )
}
