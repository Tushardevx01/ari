package tech.tushardevx01.ari.domain.repository

import kotlinx.coroutines.flow.StateFlow
import tech.tushardevx01.ari.domain.model.ConversationMessage

interface ConversationRepository {
    val messages: StateFlow<List<ConversationMessage>>
    suspend fun addMessage(message: ConversationMessage)
    suspend fun clear()
}
