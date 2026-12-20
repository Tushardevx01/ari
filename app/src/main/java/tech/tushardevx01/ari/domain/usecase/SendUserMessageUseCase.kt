package tech.tushardevx01.ari.domain.usecase

import tech.tushardevx01.ari.ai.AiEngine
import tech.tushardevx01.ari.ai.AiEngineResult
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.model.MessageDeliveryState
import tech.tushardevx01.ari.domain.repository.ConversationRepository
import java.util.UUID

class SendUserMessageUseCase(
    private val conversationRepository: ConversationRepository,
    private val aiEngine: AiEngine,
    private val clock: Clock,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    suspend operator fun invoke(rawText: String): AriResult<ConversationMessage> {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return AriResult.Failure("Message cannot be empty.")
        }

        val userMessage = ConversationMessage(
            id = idGenerator(),
            author = MessageAuthor.USER,
            content = trimmed,
            timestampEpochMillis = clock.nowEpochMillis(),
            deliveryState = MessageDeliveryState.LOCAL_ONLY,
        )
        conversationRepository.addMessage(userMessage)

        val response = aiEngine.respond(trimmed)
        if (response is AiEngineResult.NotConfigured) {
            val hasNotice = conversationRepository.messages.value.any {
                it.author == MessageAuthor.SYSTEM && it.content == response.notice
            }
            if (!hasNotice) {
                conversationRepository.addMessage(
                    ConversationMessage(
                        id = idGenerator(),
                        author = MessageAuthor.SYSTEM,
                        content = response.notice,
                        timestampEpochMillis = clock.nowEpochMillis(),
                        deliveryState = MessageDeliveryState.NOTICE,
                    ),
                )
            }
        }

        return AriResult.Success(userMessage)
    }
}
