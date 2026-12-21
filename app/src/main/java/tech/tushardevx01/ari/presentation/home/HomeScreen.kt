package tech.tushardevx01.ari.presentation.home

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.tushardevx01.ari.core.ui.components.AriBrandMark
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.FileValidationRules
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.presentation.assistant.AssistantUiState
import tech.tushardevx01.ari.presentation.assistant.components.ConversationAttachmentsSheet
import tech.tushardevx01.ari.presentation.assistant.components.ConversationHistorySheet
import tech.tushardevx01.ari.presentation.assistant.components.DeleteAttachmentDialog
import tech.tushardevx01.ari.presentation.assistant.components.rememberVoiceActionHandler
import tech.tushardevx01.ari.presentation.home.components.AriCapabilitiesSheet
import tech.tushardevx01.ari.presentation.home.components.MeetAriBanner
import tech.tushardevx01.ari.presentation.home.components.QuickAccessCard
import tech.tushardevx01.ari.presentation.home.components.RecentConversationCard
import tech.tushardevx01.ari.presentation.home.components.RecentConversationsEmptyCard
import tech.tushardevx01.ari.presentation.home.components.StartNewChatBar
import tech.tushardevx01.ari.presentation.home.components.VoicePreviewSheet

@Composable
fun HomeScreen(
    uiState: AssistantUiState,
    onOpenChat: () -> Unit,
    onStartNewChat: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onDeleteCloudConversation: (String) -> Unit,
    onRefreshHistory: () -> Unit,
    onVoiceButtonTapped: () -> Unit,
    onStopVoiceInput: () -> Unit = {},
    onStopVoiceSpeaking: () -> Unit = {},
    onVoicePermissionDenied: (Boolean) -> Unit = {},
    onDismissVoiceError: () -> Unit = {},
    onStateSelected: (AssistantState) -> Unit,
    onRefreshAttachments: () -> Unit,
    onAttachmentsSelected: (List<String>) -> Unit,
    onRemovePendingAttachment: (String) -> Unit,
    onClearCompletedAttachments: () -> Unit,
    onUploadPendingAttachments: () -> Unit,
    onRetryAttachmentUpload: (String) -> Unit,
    onCancelAttachmentUpload: (String) -> Unit,
    onDismissAttachmentBannerError: () -> Unit,
    onDownloadAttachment: (String) -> Unit,
    onDownloadedFileOpened: () -> Unit,
    onViewerUnavailable: (String, String) -> Unit,
    onRequestDeleteAttachment: (StoredFile) -> Unit,
    onDismissDeleteAttachment: () -> Unit,
    onConfirmDeleteAttachment: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = AriTheme.colors
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    var visible by remember { mutableStateOf(false) }

    var showCapabilitiesSheet by remember { mutableStateOf(false) }
    var showVoiceSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showAttachmentsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visible = true
    }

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
            .background(backgroundBrush),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            HomeTopBar(
                statusLabel = uiState.statusBadgeLabel,
                onOpenSettings = onOpenSettings,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {

            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 12 },
            ) {
                GreetingSection()
            }

            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 10 },
            ) {
                MeetAriBanner(
                    onExploreClick = { showCapabilitiesSheet = true },
                )
            }

            QuickAccessGridSection(
                attachmentCount = uiState.attachmentCount,
                onSeeAll = { showCapabilitiesSheet = true },
                onVoiceClick = { showVoiceSheet = true },
                onChatClick = onOpenChat,
                onFilesClick = {
                    onRefreshAttachments()
                    showAttachmentsSheet = true
                },
                onFeaturesClick = { showCapabilitiesSheet = true },
            )

            RecentConversationsSection(
                uiState = uiState,
                onSeeAll = {
                    onRefreshHistory()
                    showHistorySheet = true
                },
                onOpenConversation = { id ->
                    onOpenConversation(id)
                },
                onOpenSettings = onOpenSettings,
            )
        }

        StartNewChatBar(
            onStartNewChat = onStartNewChat,
        )
    }

    if (showCapabilitiesSheet) {
        AriCapabilitiesSheet(
            onDismiss = { showCapabilitiesSheet = false },
            onOpenChat = onOpenChat,
            onOpenFiles = {
                onRefreshAttachments()
                showAttachmentsSheet = true
            },
            onOpenVoice = { showVoiceSheet = true },
        )
    }

    if (showVoiceSheet) {
        VoicePreviewSheet(
            assistantState = uiState.assistantState,
            hapticsEnabled = uiState.hapticsEnabled,
            partialTranscript = uiState.voicePartialTranscript,
            voiceError = uiState.voiceErrorMessage,
            isPermissionPermanentlyDenied = uiState.isVoicePermissionPermanentlyDenied,
            onVoiceButtonTapped = handleVoiceTap,
            onDismissVoiceError = onDismissVoiceError,
            onStateSelected = onStateSelected,
            onOpenChat = onOpenChat,
            onDismiss = {
                onStopVoiceInput()
                showVoiceSheet = false
            },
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
            onNewConversation = onStartNewChat,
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
            pendingAttachments = uiState.pendingAttachments,
            attachmentBannerError = uiState.attachmentBannerError,
            uploadableCount = uiState.uploadablePendingCount,
            onUploadAllPending = onUploadPendingAttachments,
            onClearCompletedPending = onClearCompletedAttachments,
            onRemovePending = onRemovePendingAttachment,
            onRetryPending = onRetryAttachmentUpload,
            onCancelPending = onCancelAttachmentUpload,
            onDismissAttachmentBannerError = onDismissAttachmentBannerError,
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
private fun HomeTopBar(
    statusLabel: String,
    onOpenSettings: () -> Unit,
) {
    val colors = AriTheme.colors

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(colors.surface.copy(alpha = 0.9f))
                .border(1.dp, colors.border, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AriBrandMark(modifier = Modifier.size(22.dp))
            Text(
                text = "ARI",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                ),
                color = colors.textPrimary,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(colors.accentMuted)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accentPrimary,
                )
            }
        }

        Box(
            modifier = Modifier
                .size(44.dp)
                .shadow(elevation = 3.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(colors.surface)
                .border(width = 1.dp, color = colors.border, shape = CircleShape)
                .clickable(role = Role.Button, onClick = onOpenSettings)
                .semantics { contentDescription = "Open settings" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AriIcons.Settings,
                contentDescription = null,
                tint = colors.textPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun GreetingSection() {
    val colors = AriTheme.colors
    val greeting = remember { resolveTimeOfDayGreeting() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = greeting,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = colors.textSecondary,
        )
        Text(
            text = "Your AI companion.",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = colors.textPrimary,
        )
        Text(
            text = "Ready when you are.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.accentPrimary,
        )
    }
}

@Composable
private fun QuickAccessGridSection(
    attachmentCount: Int,
    onSeeAll: () -> Unit,
    onVoiceClick: () -> Unit,
    onChatClick: () -> Unit,
    onFilesClick: () -> Unit,
    onFeaturesClick: () -> Unit,
) {
    val colors = AriTheme.colors

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Quick Access",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "See All",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accentPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onSeeAll)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuickAccessCard(
                title = "Voice Assistant",
                subtitle = "Talk with ARI",
                icon = AriIcons.Microphone,
                featuredGradient = false,
                iconTintBg = colors.cardTintCyan,
                iconTintColor = colors.accentPrimary,
                onClick = onVoiceClick,
                modifier = Modifier.weight(1f),
            )
            QuickAccessCard(
                title = "Chat with ARI",
                subtitle = "Start a conversation",
                icon = AriIcons.ChatBubble,
                featuredGradient = true,
                iconTintBg = colors.cardTintBlue,
                iconTintColor = colors.accentSecondary,
                onClick = onChatClick,
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuickAccessCard(
                title = "My Files",
                subtitle = if (attachmentCount > 0) "$attachmentCount saved files" else "Manage attachments",
                icon = AriIcons.Paperclip,
                featuredGradient = false,
                iconTintBg = colors.cardTintBlue,
                iconTintColor = colors.accentSecondary,
                onClick = onFilesClick,
                modifier = Modifier.weight(1f),
            )
            QuickAccessCard(
                title = "AI Features",
                subtitle = "Explore capabilities",
                icon = AriIcons.Sparkles,
                featuredGradient = false,
                iconTintBg = colors.cardTintCyan,
                iconTintColor = colors.accentPrimary,
                onClick = onFeaturesClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RecentConversationsSection(
    uiState: AssistantUiState,
    onSeeAll: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = AriTheme.colors
    val recentItems = uiState.conversations.take(3)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Recent Conversations",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "See All",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accentPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onSeeAll)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }

        if (recentItems.isEmpty()) {
            RecentConversationsEmptyCard(
                isSignedIn = uiState.isSignedIn,
                isLoading = uiState.isHistoryLoading,
                onOpenSettings = onOpenSettings,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                recentItems.forEach { summary ->
                    RecentConversationCard(
                        summary = summary,
                        onClick = { onOpenConversation(summary.id) },
                    )
                }
            }
        }
    }
}
