package tech.tushardevx01.ari.data.local

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.repository.ConversationRepository

class InMemoryConversationRepository : ConversationRepository {
    private val _messages = MutableStateFlow<List<ConversationMessage>>(emptyList())
    override val messages: StateFlow<List<ConversationMessage>> = _messages.asStateFlow()

    override suspend fun addMessage(message: ConversationMessage) {
        _messages.update { current -> current + message }
    }

    override suspend fun clear() {
        _messages.value = emptyList()
    }
}
