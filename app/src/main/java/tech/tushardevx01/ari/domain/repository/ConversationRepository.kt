package tech.tushardevx01.ari.domain.repository

import kotlinx.coroutines.flow.StateFlow
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary

interface ConversationRepository {
    val activeConversationId: StateFlow<String?>
    val messages: StateFlow<List<ConversationMessage>>
    val conversations: StateFlow<List<ConversationSummary>>

    suspend fun setActiveConversationId(id: String?)
    suspend fun replaceActiveConversation(id: String?, messages: List<ConversationMessage>)
    suspend fun addMessage(message: ConversationMessage)
    suspend fun updateMessage(id: String, transform: (ConversationMessage) -> ConversationMessage)
    suspend fun removeMessage(id: String)
    suspend fun setConversations(items: List<ConversationSummary>)
    suspend fun clear()
}
