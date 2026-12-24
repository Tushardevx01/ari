package tech.tushardevx01.ari.presentation.assistant

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.tushardevx01.ari.core.ui.components.AriBrandMark
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.FileValidationRules
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.presentation.assistant.components.AttachmentPreviewStrip
import tech.tushardevx01.ari.presentation.assistant.components.ConversationAttachmentsSheet
import tech.tushardevx01.ari.presentation.assistant.components.ConversationHistorySheet
import tech.tushardevx01.ari.presentation.assistant.components.DeleteAttachmentDialog
import tech.tushardevx01.ari.presentation.assistant.components.MessageInputBar
import tech.tushardevx01.ari.presentation.assistant.components.MessageList
import tech.tushardevx01.ari.presentation.assistant.components.StateIndicatorRow
import tech.tushardevx01.ari.presentation.assistant.components.VoiceOrbButton
import tech.tushardevx01.ari.presentation.assistant.components.openAppSettingsScreen
import tech.tushardevx01.ari.presentation.assistant.components.rememberVoiceActionHandler

@Composable
fun AssistantScreen(
    uiState: AssistantUiState,
    onInputTextChanged: (String) -> Unit,
    onSendMessage: () -> Unit,
    onStopGeneration: () -> Unit,
    onRetryMessage: (prompt: String, failedMessageId: String) -> Unit,
    onVoiceButtonTapped: () -> Unit,
    onStopVoiceInput: () -> Unit = {},
    onStopVoiceSpeaking: () -> Unit = {},
    onVoicePermissionDenied: (Boolean) -> Unit = {},
    onDismissVoiceError: () -> Unit = {},
    onStateSelected: (AssistantState) -> Unit,
    onClearLocalSession: () -> Unit,
    onRefreshHistory: () -> Unit,
    onNewConversation: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onDeleteCloudConversation: (String) -> Unit,
    onAttachmentsSelected: (List<String>) -> Unit = {},
    onRemovePendingAttachment: (String) -> Unit = {},
    onClearCompletedAttachments: () -> Unit = {},
    onUploadPendingAttachments: () -> Unit = {},
    onRetryAttachmentUpload: (String) -> Unit = {},
    onCancelAttachmentUpload: (String) -> Unit = {},
    onDismissAttachmentBannerError: () -> Unit = {},
    onRefreshAttachments: () -> Unit = {},
    onDownloadAttachment: (String) -> Unit = {},
    onDownloadedFileOpened: () -> Unit = {},
    onViewerUnavailable: (filename: String, mimeType: String) -> Unit = { _, _ -> },
    onRequestDeleteAttachment: (StoredFile) -> Unit = {},
    onDismissDeleteAttachment: () -> Unit = {},
    onConfirmDeleteAttachment: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    onOpenSettings: () -> Unit,
) {
    val colors = AriTheme.colors
    val context = LocalContext.current
    var showHistorySheet by remember { mutableStateOf(false) }
    var showAttachmentsSheet by remember { mutableStateOf(false) }

    val openDocumentsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            onAttachmentsSelected(uris.map { it.toString() })
        }
    }

    val launchDocumentPicker: () -> Unit = {
        openDocumentsLauncher.launch(FileValidationRules.DEFAULT_ALLOWED_MIME_TYPES.toTypedArray())
    }

    val handleVoiceTap = rememberVoiceActionHandler(
        assistantState = uiState.assistantState,
        isMicrophoneActive = uiState.isMicrophoneActive,
        onStartListening = onVoiceButtonTapped,
        onStopListening = onStopVoiceInput,
        onStopSpeaking = onStopVoiceSpeaking,
        onPermissionDenied = onVoicePermissionDenied,
    )

    LaunchedEffect(uiState.downloadedOpenEvent) {
        val event = uiState.downloadedOpenEvent ?: return@LaunchedEffect
        val viewIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(event.contentUri), event.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(viewIntent)
            onDownloadedFileOpened()
        } catch (_: ActivityNotFoundException) {
            onViewerUnavailable(event.filename, event.mimeType)
        } catch (_: Exception) {
            onDownloadedFileOpened()
        }
    }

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
            .navigationBarsPadding()
            .imePadding(),
    ) {
        AssistantTopBar(
            assistantState = uiState.assistantState,
            modeLabel = uiState.statusBadgeLabel,
            showClear = uiState.hasMessages,
            hasAttachmentsBadge = uiState.attachmentCount > 0,
            onBack = onBack,
            onOpenAttachments = {
                onRefreshAttachments()
                showAttachmentsSheet = true
            },
            onOpenHistory = {
                onRefreshHistory()
                showHistorySheet = true
            },
            onClear = onClearLocalSession,
            onOpenSettings = onOpenSettings,
        )

        HorizontalDivider(color = colors.border.copy(alpha = 0.35f), thickness = 1.dp)

        if (!uiState.isOnline) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceElevated)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = AriIcons.Info,
                    contentDescription = null,
                    tint = colors.accentPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Offline mode · Local commands (/help, /time, /date, /status) work without internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }

        if (uiState.voicePartialTranscript != null || uiState.voiceErrorMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (uiState.voiceErrorMessage != null) {
                            colors.danger.copy(alpha = 0.12f)
                        } else {
                            colors.accentMuted
                        },
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = uiState.voiceErrorMessage
                        ?: "Listening: \"${uiState.voicePartialTranscript}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (uiState.voiceErrorMessage != null) colors.danger else colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (uiState.voiceErrorMessage != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (uiState.isVoicePermissionPermanentlyDenied) {
                            Text(
                                text = "Settings",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accentPrimary,
                                modifier = Modifier.clickable { openAppSettingsScreen(context) },
                            )
                        }
                        Text(
                            text = "Dismiss",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                            modifier = Modifier.clickable(onClick = onDismissVoiceError),
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = uiState.hasMessages,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "assistantBody",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { hasMessages ->
            if (hasMessages) {
                ActiveConversationContent(
                    uiState = uiState,
                    onRetryMessage = onRetryMessage,
                    onStopGeneration = onStopGeneration,
                    onVoiceButtonTapped = handleVoiceTap,
                    onStateSelected = onStateSelected,
                )
            } else {
                EmptyAssistantStage(
                    uiState = uiState,
                    onVoiceButtonTapped = handleVoiceTap,
                    onStateSelected = onStateSelected,
                )
            }
        }

        AttachmentPreviewStrip(
            items = uiState.pendingAttachments,
            bannerError = uiState.attachmentBannerError,
            uploadableCount = uiState.uploadablePendingCount,
            onUploadAll = onUploadPendingAttachments,
            onClearCompleted = onClearCompletedAttachments,
            onRemove = onRemovePendingAttachment,
            onRetry = onRetryAttachmentUpload,
            onCancelUpload = onCancelAttachmentUpload,
            onDismissBannerError = onDismissAttachmentBannerError,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )

        MessageInputBar(
            text = uiState.inputText,
            canSend = uiState.canSendMessage,
            isListening = uiState.isMicrophoneActive,
            onTextChanged = onInputTextChanged,
            onSend = onSendMessage,
            onAttachFiles = launchDocumentPicker,
            onVoiceTap = handleVoiceTap,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }

    if (showHistorySheet) {
        ConversationHistorySheet(
            conversations = uiState.conversations,
            activeConversationId = uiState.activeConversationId,
            isSignedIn = uiState.isSignedIn,
            isLoading = uiState.isHistoryLoading,
            errorMessage = uiState.historyError,
            onDismiss = { showHistorySheet = false },
            onNewConversation = onNewConversation,
            onRefresh = onRefreshHistory,
            onOpenConversation = onOpenConversation,
            onDeleteConversation = onDeleteCloudConversation,
        )
    }

    if (showAttachmentsSheet) {
        ConversationAttachmentsSheet(
            attachments = uiState.conversationAttachments,
            activeConversationId = uiState.activeConversationId,
            isSignedIn = uiState.isSignedIn,
            isLoading = uiState.isAttachmentsLoading,
            errorMessage = uiState.attachmentsError,
            onDismiss = { showAttachmentsSheet = false },
            onAddAttachments = launchDocumentPicker,
            onRefresh = onRefreshAttachments,
            onDownload = onDownloadAttachment,
            onRequestDelete = onRequestDeleteAttachment,
        )
    }

    val pendingDelete = uiState.pendingDeleteAttachment
    if (pendingDelete != null) {
        DeleteAttachmentDialog(
            file = pendingDelete,
            onConfirm = onConfirmDeleteAttachment,
            onDismiss = onDismissDeleteAttachment,
        )
    }
}

@Composable
private fun AssistantTopBar(
    assistantState: AssistantState,
    modeLabel: String,
    showClear: Boolean,
    hasAttachmentsBadge: Boolean,
    onBack: (() -> Unit)?,
    onOpenAttachments: () -> Unit,
    onOpenHistory: () -> Unit,
    onClear: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = AriTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onBack != null) {
                TopBarIconButton(
                    icon = AriIcons.ArrowBack,
                    contentDescription = "Back to home",
                    onClick = onBack,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .shadow(elevation = 4.dp, shape = CircleShape, clip = false)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(width = 1.dp, color = colors.border, shape = CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    AriBrandMark(modifier = Modifier.size(22.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "ARI",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.textPrimary,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(colors.surface.copy(alpha = 0.9f))
                        .border(1.dp, colors.border, RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = "${assistantState.displayLabel} · $modeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentPrimary,
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                TopBarIconButton(
                    icon = AriIcons.Paperclip,
                    contentDescription = "Conversation attachments",
                    onClick = onOpenAttachments,
                )
                if (hasAttachmentsBadge) {
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp, end = 6.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.accentPrimary),
                    )
                }
            }
            TopBarIconButton(
                icon = AriIcons.History,
                contentDescription = "Conversation history",
                onClick = onOpenHistory,
            )
            if (showClear) {
                TopBarIconButton(
                    icon = AriIcons.Trash,
                    contentDescription = "Clear local session",
                    onClick = onClear,
                )
            }
            TopBarIconButton(
                icon = AriIcons.Settings,
                contentDescription = "Open settings",
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun TopBarIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = AriTheme.colors
    Box(
        modifier = Modifier
            .size(40.dp)
            .shadow(elevation = 4.dp, shape = CircleShape, clip = false)
            .clip(CircleShape)
            .background(colors.surface)
            .border(width = 1.dp, color = colors.border, shape = CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.textPrimary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun EmptyAssistantStage(
    uiState: AssistantUiState,
    onVoiceButtonTapped: () -> Unit,
    onStateSelected: (AssistantState) -> Unit,
) {
    val colors = AriTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        VoiceOrbButton(
            state = uiState.assistantState,
            hapticsEnabled = uiState.hapticsEnabled,
            onClick = onVoiceButtonTapped,
            size = 186.dp,
        )

        Spacer(modifier = Modifier.height(28.dp))

        Text(
            text = when (uiState.assistantState) {
                AssistantState.IDLE -> "What can I do\nfor you now?"
                AssistantState.LISTENING -> "Listening…"
                AssistantState.THINKING -> "Thinking…"
                AssistantState.SPEAKING -> "Speaking"
            },
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 27.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = if (uiState.assistantState == AssistantState.IDLE && uiState.isSpeechInputAvailable) {
                "Tap the sphere to speak · Type below anytime"
            } else {
                uiState.assistantState.statusDetail
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(24.dp))

        StateIndicatorRow(
            selectedState = uiState.assistantState,
            onStateSelected = onStateSelected,
        )
    }
}

@Composable
private fun ActiveConversationContent(
    uiState: AssistantUiState,
    onRetryMessage: (prompt: String, failedMessageId: String) -> Unit,
    onStopGeneration: () -> Unit,
    onVoiceButtonTapped: () -> Unit,
    onStateSelected: (AssistantState) -> Unit,
) {
    val colors = AriTheme.colors
    val dockShape = RoundedCornerShape(22.dp)

    Column(modifier = Modifier.fillMaxSize()) {
        MessageList(
            messages = uiState.messages,
            onRetry = onRetryMessage,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .shadow(elevation = 5.dp, shape = dockShape, clip = false)
                .clip(dockShape)
                .background(colors.surface)
                .border(1.dp, colors.border, dockShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                VoiceOrbButton(
                    state = uiState.assistantState,
                    hapticsEnabled = uiState.hapticsEnabled,
                    onClick = onVoiceButtonTapped,
                    size = 52.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (uiState.isGenerating) {
                            "${uiState.assistantState.displayLabel} · ${uiState.statusBadgeLabel}"
                        } else {
                            uiState.assistantState.displayLabel
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                    )
                    Text(
                        text = if (uiState.isGenerating) {
                            "Streaming response from ARI backend…"
                        } else {
                            uiState.assistantState.statusDetail
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }

                if (uiState.isGenerating) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(colors.cardTintBlue)
                            .border(1.dp, colors.accentPrimary.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .clickable(onClick = onStopGeneration)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = AriIcons.Stop,
                            contentDescription = null,
                            tint = colors.accentPrimary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Stop",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accentPrimary,
                        )
                    }
                }
            }

            StateIndicatorRow(
                selectedState = uiState.assistantState,
                onStateSelected = onStateSelected,
            )
        }
    }
}
