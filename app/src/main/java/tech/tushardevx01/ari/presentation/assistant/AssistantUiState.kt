package tech.tushardevx01.ari.presentation.assistant

import androidx.compose.runtime.Immutable
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.StoredFile

enum class AttachmentUploadStage {
    PENDING,
    UPLOADING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Immutable
data class PendingAttachmentUiState(
    val localId: String,
    val uri: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val status: AttachmentUploadStage,
    val progressFraction: Float = 0f,
    val bytesTransferred: Long = 0L,
    val errorMessage: String? = null,
    val canRetry: Boolean = false,
    val remoteFile: StoredFile? = null,
)

enum class RemoteFileDownloadStage {
    IDLE,
    DOWNLOADING,
    DOWNLOADED,
    FAILED,
}

@Immutable
data class ConversationAttachmentUiState(
    val file: StoredFile,
    val downloadStage: RemoteFileDownloadStage = RemoteFileDownloadStage.IDLE,
    val downloadProgress: Float = 0f,
    val isDeleting: Boolean = false,
    val downloadedContentUri: String? = null,
    val errorMessage: String? = null,
)

@Immutable
data class DownloadedFileOpenEvent(
    val contentUri: String,
    val mimeType: String,
    val filename: String,
)

@Immutable
data class AssistantUiState(
    val assistantState: AssistantState = AssistantState.IDLE,
    val messages: List<ConversationMessage> = emptyList(),
    val conversations: List<ConversationSummary> = emptyList(),
    val activeConversationId: String? = null,
    val inputText: String = "",
    val isMicrophoneActive: Boolean = false,
    val isOnline: Boolean = true,
    val voicePartialTranscript: String? = null,
    val voiceErrorMessage: String? = null,
    val isVoicePermissionPermanentlyDenied: Boolean = false,
    val isSpeechInputAvailable: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val selectedProvider: AiProviderOption = AiProviderOption.AUTO,
    val isGenerating: Boolean = false,
    val activeProviderLabel: String? = null,
    val isSignedIn: Boolean = false,
    val isHistoryLoading: Boolean = false,
    val historyError: String? = null,
    val pendingAttachments: List<PendingAttachmentUiState> = emptyList(),
    val attachmentBannerError: String? = null,
    val conversationAttachments: List<ConversationAttachmentUiState> = emptyList(),
    val isAttachmentsLoading: Boolean = false,
    val attachmentsError: String? = null,
    val pendingDeleteAttachment: StoredFile? = null,
    val downloadedOpenEvent: DownloadedFileOpenEvent? = null,
) {
    val canSendMessage: Boolean get() = inputText.isNotBlank() && !isGenerating
    val hasMessages: Boolean get() = messages.isNotEmpty()
    val hasPendingAttachments: Boolean get() = pendingAttachments.isNotEmpty()
    val uploadablePendingCount: Int
        get() = pendingAttachments.count { it.status == AttachmentUploadStage.PENDING }
    val isUploadingAttachments: Boolean
        get() = pendingAttachments.any { it.status == AttachmentUploadStage.UPLOADING }
    val attachmentCount: Int get() = conversationAttachments.size
    val statusBadgeLabel: String
        get() = when {
            isGenerating && activeProviderLabel != null -> activeProviderLabel
            selectedProvider == AiProviderOption.NONE -> "Local"
            !isOnline -> "Offline"
            !isSignedIn -> "Sign in"
            else -> selectedProvider.label.substringBefore(" ")
        }
}
