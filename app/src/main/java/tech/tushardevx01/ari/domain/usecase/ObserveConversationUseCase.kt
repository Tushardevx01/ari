package tech.tushardevx01.ari.domain.usecase

import kotlinx.coroutines.flow.StateFlow
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.repository.ConversationRepository

class ObserveConversationUseCase(
    private val conversationRepository: ConversationRepository,
) {
    operator fun invoke(): StateFlow<List<ConversationMessage>> = conversationRepository.messages
}
