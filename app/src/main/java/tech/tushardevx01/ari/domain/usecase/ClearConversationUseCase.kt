package tech.tushardevx01.ari.domain.usecase

import tech.tushardevx01.ari.domain.repository.ConversationRepository

class ClearConversationUseCase(
    private val conversationRepository: ConversationRepository,
) {
    suspend operator fun invoke() {
        conversationRepository.clear()
    }
}
