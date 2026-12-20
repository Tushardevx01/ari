package tech.tushardevx01.ari.domain.usecase

import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.security.SessionStore
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.repository.ConversationRepository
import tech.tushardevx01.ari.domain.repository.PreferencesRepository

class SyncCloudConversationsUseCase(
    private val backendApi: AriBackendApi,
    private val conversationRepository: ConversationRepository,
    private val preferencesRepository: PreferencesRepository,
    private val sessionStore: SessionStore,
) {
    suspend fun refreshList(): AriResult<List<ConversationSummary>> {
        val baseUrl = preferencesRepository.preferences.value.backendUrl
        val session = sessionStore.getValidSession() ?: return AriResult.Failure("Not signed in.")
        if (baseUrl.isBlank()) return AriResult.Failure("Backend URL not configured.")

        return when (val result = backendApi.listConversations(baseUrl, session.token)) {
            is AriResult.Success -> {
                conversationRepository.setConversations(result.data)
                result
            }
            is AriResult.Failure -> result
        }
    }

    suspend fun openConversation(conversationId: String): AriResult<Unit> {
        val baseUrl = preferencesRepository.preferences.value.backendUrl
        val session = sessionStore.getValidSession() ?: return AriResult.Failure("Not signed in.")
        if (baseUrl.isBlank()) return AriResult.Failure("Backend URL not configured.")

        return when (val result = backendApi.getConversation(baseUrl, session.token, conversationId)) {
            is AriResult.Success -> {
                conversationRepository.replaceActiveConversation(
                    id = result.data.first.id,
                    messages = result.data.second,
                )
                AriResult.Success(Unit)
            }
            is AriResult.Failure -> result
        }
    }

    suspend fun deleteConversation(conversationId: String): AriResult<Boolean> {
        val baseUrl = preferencesRepository.preferences.value.backendUrl
        val session = sessionStore.getValidSession() ?: return AriResult.Failure("Not signed in.")
        if (baseUrl.isBlank()) return AriResult.Failure("Backend URL not configured.")

        return when (val result = backendApi.deleteConversation(baseUrl, session.token, conversationId)) {
            is AriResult.Success -> {
                val remaining = conversationRepository.conversations.value.filterNot {
                    it.id == conversationId
                }
                conversationRepository.setConversations(remaining)
                if (conversationRepository.activeConversationId.value == conversationId) {
                    conversationRepository.clear()
                }
                result
            }
            is AriResult.Failure -> result
        }
    }

    suspend fun deleteAllCloudHistory(): AriResult<Int> {
        val baseUrl = preferencesRepository.preferences.value.backendUrl
        val session = sessionStore.getValidSession() ?: return AriResult.Failure("Not signed in.")
        if (baseUrl.isBlank()) return AriResult.Failure("Backend URL not configured.")

        return when (val result = backendApi.deleteAllConversations(baseUrl, session.token)) {
            is AriResult.Success -> {
                conversationRepository.setConversations(emptyList())
                conversationRepository.clear()
                result
            }
            is AriResult.Failure -> result
        }
    }
}
