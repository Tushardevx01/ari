package tech.tushardevx01.ari.domain.model

enum class MessageAuthor {
    USER,
    ASSISTANT,
    SYSTEM,
}

enum class MessageDeliveryState {
    LOCAL_ONLY,
    SENDING,
    STREAMING,
    SENT,
    FAILED,
    NOTICE,
}

data class ConversationMessage(
    val id: String,
    val author: MessageAuthor,
    val content: String,
    val timestampEpochMillis: Long,
    val deliveryState: MessageDeliveryState = MessageDeliveryState.LOCAL_ONLY,
    val providerId: String? = null,
    val model: String? = null,
    val errorCode: String? = null,
    val retryPrompt: String? = null,
)
