package tech.tushardevx01.ari.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import tech.tushardevx01.ari.ai.AiChatRequest
import tech.tushardevx01.ari.ai.AiEngine
import tech.tushardevx01.ari.ai.AiFailureCode
import tech.tushardevx01.ari.ai.AiStreamEvent
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.device.ConnectivityMonitor
import tech.tushardevx01.ari.domain.local.LocalCommandEngine
import tech.tushardevx01.ari.domain.local.LocalCommandResult
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.model.MessageDeliveryState
import tech.tushardevx01.ari.domain.repository.ConversationRepository
import tech.tushardevx01.ari.domain.repository.PreferencesRepository
import java.util.UUID

sealed interface SendMessageStatus {
    data object Idle : SendMessageStatus
    data object Thinking : SendMessageStatus
    data class Streaming(val providerId: String?) : SendMessageStatus
    data class Notice(val message: String) : SendMessageStatus
    data class Failed(val message: String, val code: AiFailureCode) : SendMessageStatus
    data object Completed : SendMessageStatus
}

class SendUserMessageUseCase(
    private val conversationRepository: ConversationRepository,
    private val preferencesRepository: PreferencesRepository,
    private val aiEngine: AiEngine,
    private val clock: Clock,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val localCommandEngine: LocalCommandEngine? = null,
    private val connectivityMonitor: ConnectivityMonitor? = null,
    private val hasValidSession: () -> Boolean = { true },
) {
    operator fun invoke(
        rawText: String,
        isRetry: Boolean = false,
    ): Flow<SendMessageStatus> = flow {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            emit(SendMessageStatus.Failed("Message cannot be empty.", AiFailureCode.INVALID_REQUEST))
            return@flow
        }

        val prefs = preferencesRepository.preferences.value
        val online = connectivityMonitor?.isCurrentlyOnline() ?: true
        val localResult = localCommandEngine?.evaluate(
            input = trimmed,
            preferences = prefs,
            isOnline = online,
            isSignedIn = hasValidSession(),
        ) ?: LocalCommandResult.NotACommand

        val userMessageId = idGenerator()

        if (localResult is LocalCommandResult.Handled) {
            if (localResult.clearConversation) {
                conversationRepository.clear()
                conversationRepository.addMessage(
                    ConversationMessage(
                        id = idGenerator(),
                        author = MessageAuthor.SYSTEM,
                        content = localResult.responseText,
                        timestampEpochMillis = clock.nowEpochMillis(),
                        deliveryState = MessageDeliveryState.NOTICE,
                    ),
                )
                emit(SendMessageStatus.Notice(localResult.responseText))
                return@flow
            }
            if (!isRetry) {
                conversationRepository.addMessage(
                    ConversationMessage(
                        id = userMessageId,
                        author = MessageAuthor.USER,
                        content = trimmed,
                        timestampEpochMillis = clock.nowEpochMillis(),
                        deliveryState = MessageDeliveryState.LOCAL_ONLY,
                    ),
                )
            }
            conversationRepository.addMessage(
                ConversationMessage(
                    id = idGenerator(),
                    author = MessageAuthor.ASSISTANT,
                    content = localResult.responseText,
                    timestampEpochMillis = clock.nowEpochMillis(),
                    deliveryState = MessageDeliveryState.LOCAL_ONLY,
                    providerId = "local",
                    model = "offline-command",
                ),
            )
            emit(SendMessageStatus.Completed)
            return@flow
        }

        if (!isRetry) {
            conversationRepository.addMessage(
                ConversationMessage(
                    id = userMessageId,
                    author = MessageAuthor.USER,
                    content = trimmed,
                    timestampEpochMillis = clock.nowEpochMillis(),
                    deliveryState = if (prefs.selectedProvider == AiProviderOption.NONE || !online) {
                        MessageDeliveryState.LOCAL_ONLY
                    } else {
                        MessageDeliveryState.SENT
                    },
                ),
            )
        }

        if (prefs.selectedProvider != AiProviderOption.NONE && !online) {
            val offlineMsg = "You appear to be offline. Cloud AI requires internet connectivity, but local commands (/help, /time, /date, /status, /device, /clear) still work."
            conversationRepository.addMessage(
                ConversationMessage(
                    id = idGenerator(),
                    author = MessageAuthor.ASSISTANT,
                    content = offlineMsg,
                    timestampEpochMillis = clock.nowEpochMillis(),
                    deliveryState = MessageDeliveryState.FAILED,
                    errorCode = AiFailureCode.NETWORK.name,
                    retryPrompt = trimmed,
                ),
            )
            emit(SendMessageStatus.Failed(offlineMsg, AiFailureCode.NETWORK))
            return@flow
        }

        val assistantPlaceholderId = idGenerator()
        var placeholderCreated = false
        var streamCompleted = false
        var accumulated = ""
        var activeProviderId: String? = null
        var activeModel: String? = null

        emit(SendMessageStatus.Thinking)

        val request = AiChatRequest(
            conversationId = conversationRepository.activeConversationId.value,
            message = trimmed,
            requestedProvider = prefs.selectedProvider,
            fallbackEnabled = prefs.fallbackEnabled,
            retry = isRetry,
        )

        try {
            aiEngine.streamResponse(request).collect { event ->
                when (event) {
                is AiStreamEvent.Started -> {
                    if (!event.conversationId.isNullOrBlank()) {
                        conversationRepository.setActiveConversationId(event.conversationId)
                    }
                    if (!isRetry && !event.userMessageId.isNullOrBlank()) {
                        conversationRepository.updateMessage(userMessageId) {
                            it.copy(id = event.userMessageId, deliveryState = MessageDeliveryState.SENT)
                        }
                    }
                }

                is AiStreamEvent.Fallback -> {
                    activeProviderId = event.toProvider
                    val hasNotice = conversationRepository.messages.value.any {
                        it.author == MessageAuthor.SYSTEM && it.content == event.message
                    }
                    if (!hasNotice) {
                        conversationRepository.addMessage(
                            ConversationMessage(
                                id = idGenerator(),
                                author = MessageAuthor.SYSTEM,
                                content = event.message,
                                timestampEpochMillis = clock.nowEpochMillis(),
                                deliveryState = MessageDeliveryState.NOTICE,
                            ),
                        )
                    }
                    emit(SendMessageStatus.Thinking)
                }

                is AiStreamEvent.Delta -> {
                    accumulated += event.text
                    activeProviderId = event.providerId ?: activeProviderId
                    activeModel = event.model ?: activeModel

                    if (!placeholderCreated) {
                        placeholderCreated = true
                        conversationRepository.addMessage(
                            ConversationMessage(
                                id = assistantPlaceholderId,
                                author = MessageAuthor.ASSISTANT,
                                content = accumulated,
                                timestampEpochMillis = clock.nowEpochMillis(),
                                deliveryState = MessageDeliveryState.STREAMING,
                                providerId = activeProviderId,
                                model = activeModel,
                            ),
                        )
                    } else {
                        conversationRepository.updateMessage(assistantPlaceholderId) { msg ->
                            msg.copy(
                                content = accumulated,
                                deliveryState = MessageDeliveryState.STREAMING,
                                providerId = activeProviderId,
                                model = activeModel,
                            )
                        }
                    }
                    emit(SendMessageStatus.Streaming(activeProviderId))
                }

                is AiStreamEvent.Completed -> {
                    streamCompleted = true
                    if (!event.conversationId.isNullOrBlank()) {
                        conversationRepository.setActiveConversationId(event.conversationId)
                    }
                    if (placeholderCreated) {
                        conversationRepository.updateMessage(assistantPlaceholderId) { msg ->
                            msg.copy(
                                id = event.messageId ?: msg.id,
                                content = accumulated,
                                deliveryState = MessageDeliveryState.SENT,
                                providerId = event.providerId ?: msg.providerId,
                                model = event.model ?: msg.model,
                            )
                        }
                    }
                    emit(SendMessageStatus.Completed)
                }

                is AiStreamEvent.NotConfigured -> {
                    if (!isRetry) {
                        conversationRepository.updateMessage(userMessageId) {
                            it.copy(deliveryState = MessageDeliveryState.LOCAL_ONLY)
                        }
                    }
                    val hasNotice = conversationRepository.messages.value.any {
                        it.author == MessageAuthor.SYSTEM && it.content == event.notice
                    }
                    if (!hasNotice) {
                        conversationRepository.addMessage(
                            ConversationMessage(
                                id = idGenerator(),
                                author = MessageAuthor.SYSTEM,
                                content = event.notice,
                                timestampEpochMillis = clock.nowEpochMillis(),
                                deliveryState = MessageDeliveryState.NOTICE,
                            ),
                        )
                    }
                    emit(SendMessageStatus.Notice(event.notice))
                }

                is AiStreamEvent.Failed -> {
                    if (!event.conversationId.isNullOrBlank()) {
                        conversationRepository.setActiveConversationId(event.conversationId)
                    }
                    val content = if (accumulated.isNotEmpty()) {
                        accumulated
                    } else {
                        event.failure.message
                    }
                    if (placeholderCreated) {
                        conversationRepository.updateMessage(assistantPlaceholderId) { msg ->
                            msg.copy(
                                id = event.messageId ?: msg.id,
                                content = content,
                                deliveryState = MessageDeliveryState.FAILED,
                                providerId = event.failure.providerId ?: msg.providerId,
                                errorCode = event.failure.code.name,
                                retryPrompt = if (event.failure.retryable) trimmed else null,
                            )
                        }
                    } else if (event.failure.code != AiFailureCode.CANCELLED) {
                        conversationRepository.addMessage(
                            ConversationMessage(
                                id = event.messageId ?: assistantPlaceholderId,
                                author = MessageAuthor.ASSISTANT,
                                content = content,
                                timestampEpochMillis = clock.nowEpochMillis(),
                                deliveryState = MessageDeliveryState.FAILED,
                                providerId = event.failure.providerId,
                                errorCode = event.failure.code.name,
                                retryPrompt = if (event.failure.retryable) trimmed else null,
                            ),
                        )
                    }
                    emit(SendMessageStatus.Failed(event.failure.message, event.failure.code))
                }
            }
        }
        } catch (ce: CancellationException) {
            if (placeholderCreated && !streamCompleted) {
                withContext(NonCancellable) {
                    conversationRepository.updateMessage(assistantPlaceholderId) { msg ->
                        if (msg.deliveryState == MessageDeliveryState.STREAMING) {
                            msg.copy(
                                content = accumulated,
                                deliveryState = MessageDeliveryState.FAILED,
                                errorCode = AiFailureCode.CANCELLED.name,
                                retryPrompt = trimmed,
                            )
                        } else {
                            msg
                        }
                    }
                }
            }
            throw ce
        }
    }
}
