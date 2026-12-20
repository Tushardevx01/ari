package tech.tushardevx01.ari.presentation.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.presentation.settings.components.InfoKeyValueRow
import tech.tushardevx01.ari.presentation.settings.components.PermissionStatusRow
import tech.tushardevx01.ari.presentation.settings.components.ProviderOptionRow
import tech.tushardevx01.ari.presentation.settings.components.SegmentedOptionRow
import tech.tushardevx01.ari.presentation.settings.components.SettingsRowDivider
import tech.tushardevx01.ari.presentation.settings.components.SettingsSection
import tech.tushardevx01.ari.presentation.settings.components.SettingsSliderRow
import tech.tushardevx01.ari.presentation.settings.components.SettingsToggleRow
import java.util.Locale

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onBack: () -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onAccentSelected: (AccentOption) -> Unit,
    onProviderSelected: (AiProviderOption) -> Unit,
    onSpeechRateChanged: (Float) -> Unit,
    onSpeechPitchChanged: (Float) -> Unit,
    onSpokenRepliesChanged: (Boolean) -> Unit,
    onHapticsChanged: (Boolean) -> Unit,
    onClearConversation: () -> Unit,
) {
    val colors = AriTheme.colors
    var showClearDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(width = 1.dp, color = colors.border, shape = CircleShape)
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = "Navigate back" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AriIcons.ArrowBack,
                    contentDescription = null,
                    tint = colors.textPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = "Configure ARI preferences",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textTertiary,
                )
            }
        }

        HorizontalDivider(color = colors.border.copy(alpha = 0.65f), thickness = 1.dp)

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item(key = "provider") {
                SettingsSection(title = "AI Provider") {
                    uiState.providerOptions.forEachIndexed { index, config ->
                        val option = config.option
                        ProviderOptionRow(
                            title = option.label,
                            subtitle = option.subtitle,
                            selected = uiState.preferences.selectedProvider == option,
                            enabled = option.isAvailable,
                            badge = if (option.isAvailable) null else "Planned",
                            onClick = { onProviderSelected(option) },
                        )
                        if (index < uiState.providerOptions.lastIndex) {
                            SettingsRowDivider()
                        }
                    }
                }
            }

            item(key = "voice") {
                SettingsSection(title = "Voice Preferences") {
                    SettingsSliderRow(
                        title = "Speech Rate",
                        valueLabel = String.format(Locale.US, "%.2fx", uiState.preferences.voicePreferences.speechRate),
                        value = uiState.preferences.voicePreferences.speechRate,
                        valueRange = 0.6f..1.6f,
                        onValueChange = onSpeechRateChanged,
                    )
                    SettingsRowDivider()
                    SettingsSliderRow(
                        title = "Voice Pitch",
                        valueLabel = String.format(Locale.US, "%.2f", uiState.preferences.voicePreferences.speechPitch),
                        value = uiState.preferences.voicePreferences.speechPitch,
                        valueRange = 0.7f..1.4f,
                        onValueChange = onSpeechPitchChanged,
                    )
                    SettingsRowDivider()
                    SettingsToggleRow(
                        title = "Spoken Replies",
                        subtitle = "Reserved for when voice output is connected",
                        checked = uiState.preferences.voicePreferences.spokenRepliesEnabled,
                        onCheckedChange = onSpokenRepliesChanged,
                    )
                    SettingsRowDivider()
                    SettingsToggleRow(
                        title = "Haptic Feedback",
                        subtitle = "Subtle tactile confirmation on voice button taps",
                        checked = uiState.preferences.voicePreferences.hapticsEnabled,
                        onCheckedChange = onHapticsChanged,
                    )
                }
            }

            item(key = "appearance") {
                SettingsSection(title = "Appearance") {
                    SegmentedOptionRow(
                        title = "Theme",
                        options = ThemeMode.entries,
                        selected = uiState.preferences.themeMode,
                        labelProvider = { it.label },
                        onSelected = onThemeModeSelected,
                    )
                    SettingsRowDivider()
                    SegmentedOptionRow(
                        title = "Accent",
                        options = AccentOption.entries,
                        selected = uiState.preferences.accentOption,
                        labelProvider = { it.label },
                        onSelected = onAccentSelected,
                    )
                }
            }

            item(key = "privacy") {
                SettingsSection(title = "Privacy & Permissions") {
                    uiState.permissions.forEachIndexed { index, entry ->
                        PermissionStatusRow(
                            title = entry.title,
                            description = entry.description,
                            state = entry.state,
                        )
                        SettingsRowDivider()
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = uiState.messageCount > 0) {
                                showClearDialog = true
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Clear Session Messages",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (uiState.messageCount > 0) colors.danger else colors.textTertiary,
                            )
                            Text(
                                text = if (uiState.messageCount > 0) {
                                    "${uiState.messageCount} item(s) in current local session"
                                } else {
                                    "No messages in current session"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textTertiary,
                            )
                        }
                        Icon(
                            imageVector = AriIcons.Trash,
                            contentDescription = null,
                            tint = if (uiState.messageCount > 0) colors.danger else colors.textTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            item(key = "about") {
                val meta = uiState.deviceMetadata
                SettingsSection(title = "About ARI") {
                    InfoKeyValueRow(label = "Application", value = meta?.appName ?: "ARI")
                    SettingsRowDivider()
                    InfoKeyValueRow(
                        label = "Version",
                        value = meta?.let { "${it.versionName} (${it.versionCode})" } ?: "0.1.0",
                    )
                    SettingsRowDivider()
                    InfoKeyValueRow(
                        label = "Package",
                        value = meta?.packageName ?: "tech.tushardevx01.ari",
                    )
                    SettingsRowDivider()
                    InfoKeyValueRow(
                        label = "Device",
                        value = meta?.deviceModel ?: "Android",
                    )
                    SettingsRowDivider()
                    InfoKeyValueRow(
                        label = "Android OS",
                        value = meta?.let { "${it.androidVersion} (API ${it.apiLevel})" } ?: "Unknown",
                    )
                    SettingsRowDivider()
                    InfoKeyValueRow(label = "Architecture", value = "MVVM · Clean")
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Clear session messages?") },
            text = {
                Text("This removes all locally stored messages from the current session. No data leaves this device.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearConversation()
                    },
                ) {
                    Text("Clear", color = colors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
        )
    }
}
