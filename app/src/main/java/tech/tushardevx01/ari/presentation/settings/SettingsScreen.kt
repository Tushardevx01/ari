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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.tushardevx01.ari.core.ui.components.AriBrandMark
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
import tech.tushardevx01.ari.presentation.settings.components.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onBack: () -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onAccentSelected: (AccentOption) -> Unit,
    onProviderSelected: (AiProviderOption) -> Unit,
    onFallbackEnabledChanged: (Boolean) -> Unit,
    onBackendUrlSaved: (String) -> Unit,
    onCheckBackendHealth: () -> Unit,
    onSignIn: (String) -> Unit,
    onSignOut: () -> Unit,
    onSpeechRateChanged: (Float) -> Unit,
    onSpeechPitchChanged: (Float) -> Unit,
    onSpokenRepliesChanged: (Boolean) -> Unit,
    onHapticsChanged: (Boolean) -> Unit,
    onClearLocalSession: () -> Unit,
    onDeleteCloudHistory: () -> Unit,
) {
    val colors = AriTheme.colors
    var showClearLocalDialog by remember { mutableStateOf(false) }
    var showDeleteCloudDialog by remember { mutableStateOf(false) }
    var showBackendUrlDialog by remember { mutableStateOf(false) }
    var showSignInDialog by remember { mutableStateOf(false) }

    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(
            colors.backgroundGlowTop,
            colors.background,
            colors.background,
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .shadow(elevation = 4.dp, shape = CircleShape, clip = false)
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

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                )
                Text(
                    text = "Configure ARI providers and preferences",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .shadow(elevation = 4.dp, shape = CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(width = 1.dp, color = colors.border, shape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AriBrandMark(modifier = Modifier.size(22.dp))
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "hero_status") {
                val heroShape = RoundedCornerShape(24.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(elevation = 10.dp, shape = heroShape, clip = false)
                        .clip(heroShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(colors.gradientStart, colors.gradientEnd),
                            ),
                        )
                        .padding(20.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (uiState.isSignedIn) "ARI Session Active" else "Connect to ARI Cloud",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = Color.White,
                        )
                        Text(
                            text = if (uiState.isSignedIn) {
                                "${uiState.preferences.selectedProvider.label} · ${uiState.cloudConversationCount} synced conversation(s)"
                            } else {
                                "Sign in with your private access code to sync chats and attachments."
                            },
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                            color = Color.White.copy(alpha = 0.90f),
                        )
                        Row(
                            modifier = Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .shadow(elevation = 3.dp, shape = RoundedCornerShape(50), clip = false)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White)
                                    .clickable(enabled = !uiState.isAuthBusy) {
                                        if (uiState.isSignedIn) onSignOut() else showSignInDialog = true
                                    }
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    text = if (uiState.isSignedIn) "Sign Out" else "Sign In",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = colors.gradientStart,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.20f))
                                    .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .clickable(
                                        enabled = uiState.preferences.backendUrl.isNotBlank() && !uiState.isCheckingHealth,
                                        onClick = onCheckBackendHealth,
                                    )
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    text = if (uiState.isCheckingHealth) "Checking…" else "Check Health",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }
            item(key = "provider") {
                SettingsSection(title = "AI Provider") {
                    uiState.providerOptions.forEachIndexed { index, config ->
                        val option = config.option
                        ProviderOptionRow(
                            title = option.label,
                            subtitle = option.subtitle,
                            selected = uiState.preferences.selectedProvider == option,
                            enabled = option.isAvailable,
                            badge = if (option == AiProviderOption.NONE) "Offline" else null,
                            onClick = { onProviderSelected(option) },
                        )
                        SettingsRowDivider()
                    }
                    SettingsToggleRow(
                        title = "Automatic Fallback",
                        subtitle = "Switch between Gemini and Groq if a provider fails before responding",
                        checked = uiState.preferences.fallbackEnabled,
                        onCheckedChange = onFallbackEnabledChanged,
                    )
                }
            }

            item(key = "backend") {
                val expiryFormatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
                val expiryLabel = uiState.sessionExpiresAtEpochSeconds?.let {
                    expiryFormatter.format(Date(it * 1_000L))
                }
                SettingsSection(title = "Backend Connection") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showBackendUrlDialog = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Backend URL",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = uiState.preferences.backendUrl.ifBlank {
                                    "Not configured — tap to enter your HTTPS endpoint"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                        StatusPill(
                            text = if (uiState.preferences.backendUrl.isBlank()) "Unset" else "Set",
                            tint = if (uiState.preferences.backendUrl.isBlank()) colors.textTertiary else colors.accentPrimary,
                        )
                    }

                    SettingsRowDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !uiState.isAuthBusy) {
                                if (uiState.isSignedIn) onSignOut() else showSignInDialog = true
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (uiState.isSignedIn) "Session Active (Sign Out)" else "Sign In with Access Code",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = if (uiState.isSignedIn) {
                                    "Encrypted via Keystore · Expires ${expiryLabel ?: "soon"}"
                                } else {
                                    "Exchanges your private access code for a short-lived token"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                        StatusPill(
                            text = if (uiState.isSignedIn) "Signed in" else "Signed out",
                            tint = if (uiState.isSignedIn) colors.success else colors.textTertiary,
                        )
                    }

                    SettingsRowDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = uiState.preferences.backendUrl.isNotBlank() && !uiState.isCheckingHealth,
                                onClick = onCheckBackendHealth,
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (uiState.isCheckingHealth) "Checking Backend…" else "Check Backend Health",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )
                            val caps = uiState.backendCapabilities
                            Text(
                                text = if (caps != null) {
                                    "Gemini: ${if (caps.geminiAvailable) caps.geminiModel else "off"} · Groq: ${if (caps.groqAvailable) caps.groqModel else "off"} · DB: ${if (caps.databaseAvailable) "ready" else "off"}"
                                } else {
                                    "Calls GET /api/health (never returns secrets)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                    }

                    if (uiState.authFeedback != null || uiState.authError != null) {
                        SettingsRowDivider()
                        Text(
                            text = uiState.authError ?: uiState.authFeedback.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.authError != null) colors.danger else colors.success,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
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
                        subtitle = "Read completed assistant replies aloud using device Text-to-Speech",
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
                    uiState.permissions.forEach { entry ->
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
                                showClearLocalDialog = true
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Clear Local Session",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (uiState.messageCount > 0) colors.textPrimary else colors.textTertiary,
                            )
                            Text(
                                text = if (uiState.messageCount > 0) {
                                    "Clears ${uiState.messageCount} cached message(s) on this device only. Cloud history stays intact."
                                } else {
                                    "No cached messages in current local session"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textTertiary,
                            )
                        }
                        Icon(
                            imageVector = AriIcons.Trash,
                            contentDescription = null,
                            tint = if (uiState.messageCount > 0) colors.textSecondary else colors.textTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    SettingsRowDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = !uiState.isAuthBusy && uiState.isSignedIn && uiState.cloudConversationCount > 0,
                            ) {
                                showDeleteCloudDialog = true
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Delete All Cloud History",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (uiState.isSignedIn && uiState.cloudConversationCount > 0) {
                                    colors.danger
                                } else {
                                    colors.textTertiary
                                },
                            )
                            Text(
                                text = if (uiState.isSignedIn) {
                                    "Permanently deletes ${uiState.cloudConversationCount} conversation(s) from Neon PostgreSQL."
                                } else {
                                    "Sign in to manage cloud conversation history."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textTertiary,
                            )
                        }
                        Icon(
                            imageVector = AriIcons.Trash,
                            contentDescription = null,
                            tint = if (uiState.isSignedIn && uiState.cloudConversationCount > 0) {
                                colors.danger
                            } else {
                                colors.textTertiary
                            },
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

    if (showBackendUrlDialog) {
        var draftUrl by remember(uiState.preferences.backendUrl) {
            mutableStateOf(uiState.preferences.backendUrl)
        }
        AlertDialog(
            onDismissRequest = { showBackendUrlDialog = false },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("ARI Backend URL") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter an HTTPS Vercel URL, or clear the field and tap Save to restore the default backend URL.")
                    OutlinedTextField(
                        value = draftUrl,
                        onValueChange = { draftUrl = it },
                        placeholder = { Text("https://your-ari-backend.vercel.app") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBackendUrlDialog = false
                        onBackendUrlSaved(draftUrl)
                    },
                ) {
                    Text("Save", color = colors.accentPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackendUrlDialog = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
        )
    }

    if (showSignInDialog) {
        var draftCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSignInDialog = false },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Sign In to ARI") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your access code is exchanged once for a short-lived signed token stored with Android Keystore.")
                    OutlinedTextField(
                        value = draftCode,
                        onValueChange = { draftCode = it },
                        placeholder = { Text("Private access code") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignInDialog = false
                        onSignIn(draftCode)
                    },
                ) {
                    Text("Sign In", color = colors.accentPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignInDialog = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
        )
    }

    if (showClearLocalDialog) {
        AlertDialog(
            onDismissRequest = { showClearLocalDialog = false },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Clear local session?") },
            text = {
                Text("This only clears messages cached on this device and starts a fresh thread. Your saved cloud history in Neon PostgreSQL will not be deleted.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearLocalDialog = false
                        onClearLocalSession()
                    },
                ) {
                    Text("Clear Local", color = colors.accentPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearLocalDialog = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
        )
    }

    if (showDeleteCloudDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteCloudDialog = false },
            containerColor = colors.surfaceElevated,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Delete all cloud history?") },
            text = {
                Text("This permanently deletes all saved conversations and messages from your Neon PostgreSQL backend. This action cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteCloudDialog = false
                        onDeleteCloudHistory()
                    },
                ) {
                    Text("Delete Forever", color = colors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCloudDialog = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
        )
    }
}
