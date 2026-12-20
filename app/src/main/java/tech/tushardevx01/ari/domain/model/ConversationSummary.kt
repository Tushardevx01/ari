package tech.tushardevx01.ari.domain.model

data class ConversationSummary(
    val id: String,
    val title: String,
    val updatedAtIso: String,
    val messageCount: Int,
    val lastMessagePreview: String?,
)
