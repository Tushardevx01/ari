package tech.tushardevx01.ari.ai

import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.StoredFile

enum class AiFailureCode {
    NOT_CONFIGURED,
    UNAUTHORIZED,
    TOKEN_EXPIRED,
    RATE_LIMITED,
    TIMEOUT,
    NETWORK,
    SERVER,
    INVALID_REQUEST,
    CANCELLED,
    UNKNOWN,
}

data class AiFailure(
    val code: AiFailureCode,
    val message: String,
    val providerId: String? = null,
    val retryable: Boolean = false,
    val retryAfterMs: Long? = null,
)

data class AiChatRequest(
    val conversationId: String?,
    val message: String,
    val requestedProvider: AiProviderOption,
    val fallbackEnabled: Boolean,
    val retry: Boolean = false,
)

sealed interface AiStreamEvent {
    data class Started(
        val conversationId: String?,
        val userMessageId: String?,
        val requestedProvider: String,
    ) : AiStreamEvent

    data class Fallback(
        val fromProvider: String,
        val toProvider: String,
        val reason: String,
        val message: String,
    ) : AiStreamEvent

    data class Delta(
        val text: String,
        val providerId: String?,
        val model: String?,
    ) : AiStreamEvent

    data class Completed(
        val conversationId: String?,
        val messageId: String?,
        val providerId: String?,
        val model: String?,
        val latencyMs: Long?,
    ) : AiStreamEvent

    data class Failed(
        val failure: AiFailure,
        val conversationId: String? = null,
        val messageId: String? = null,
    ) : AiStreamEvent

    data class NotConfigured(val notice: String) : AiStreamEvent
}

data class BackendCapabilities(
    val status: String,
    val geminiAvailable: Boolean,
    val groqAvailable: Boolean,
    val r2Available: Boolean = false,
    val databaseAvailable: Boolean,
    val authConfigured: Boolean,
    val geminiModel: String,
    val groqModel: String,
)

data class PresignUploadRequest(
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Base64: String? = null,
    val conversationId: String? = null,
)

data class PresignedUploadInstruction(
    val url: String,
    val method: String,
    val expiresAtIso: String,
    val expiresInSeconds: Int,
    val requiredHeaders: Map<String, String>,
)

data class PresignUploadResponse(
    val file: StoredFile,
    val upload: PresignedUploadInstruction,
)

data class PresignedDownloadResponse(
    val fileId: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val expiresAtIso: String,
    val expiresInSeconds: Int,
)
