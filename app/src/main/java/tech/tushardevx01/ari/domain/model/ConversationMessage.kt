package tech.tushardevx01.ari.domain.model

enum class MessageAuthor {
    USER,
    SYSTEM,
}

enum class MessageDeliveryState {
    LOCAL_ONLY,
    NOTICE,
}

data class ConversationMessage(
    val id: String,
    val author: MessageAuthor,
    val content: String,
    val timestampEpochMillis: Long,
    val deliveryState: MessageDeliveryState = MessageDeliveryState.LOCAL_ONLY,
)
