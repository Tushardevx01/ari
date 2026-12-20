package tech.tushardevx01.ari.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import tech.tushardevx01.ari.data.security.SessionStore
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.repository.PreferencesRepository

/**
 * Unified Android-side AI router implementing [AiEngine].
 * All provider API keys remain strictly on the backend; Android authenticates with a
 * short-lived Keystore-encrypted session token.
 */
class AiProviderRouter(
    private val backendApi: AriBackendApi,
    private val geminiProvider: AiChatProvider,
    private val groqProvider: AiChatProvider,
    private val preferencesRepository: PreferencesRepository,
    private val sessionStore: SessionStore,
    private val offlineEngine: AiEngine = UnconfiguredAiEngine(),
) : AiEngine {

    override val providerId: String
        get() = preferencesRepository.preferences.value.selectedProvider.id

    override fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent> {
        val prefs = preferencesRepository.preferences.value
        val selected = request.requestedProvider

        if (selected == AiProviderOption.NONE) {
            return offlineEngine.streamResponse(request)
        }

        val baseUrl = prefs.backendUrl.trim().removeSuffix("/")
        if (baseUrl.isEmpty()) {
            return flowOf(
                AiStreamEvent.NotConfigured(
                    "Backend URL not configured yet. Set your ARI backend URL in Settings or switch to Local Only mode.",
                ),
            )
        }

        val session = sessionStore.getValidSession()
        if (session == null) {
            return flowOf(
                AiStreamEvent.Failed(
                    AiFailure(
                        code = AiFailureCode.UNAUTHORIZED,
                        message = "Sign in with your ARI access code in Settings to enable AI responses.",
                        retryable = false,
                    ),
                ),
            )
        }

        return flow {
            val stream = when (selected) {
                AiProviderOption.AUTO -> backendApi.streamChat(
                    baseUrl = baseUrl,
                    token = session.token,
                    request = request.copy(
                        requestedProvider = AiProviderOption.AUTO,
                        fallbackEnabled = prefs.fallbackEnabled,
                    ),
                )

                AiProviderOption.GEMINI -> geminiProvider.stream(
                    baseUrl = baseUrl,
                    token = session.token,
                    request = request.copy(fallbackEnabled = prefs.fallbackEnabled),
                )

                AiProviderOption.GROQ -> groqProvider.stream(
                    baseUrl = baseUrl,
                    token = session.token,
                    request = request.copy(fallbackEnabled = prefs.fallbackEnabled),
                )

                AiProviderOption.NONE -> offlineEngine.streamResponse(request)
            }

            var receivedTerminal = false
            stream.collect { event ->
                if (event is AiStreamEvent.Failed &&
                    (event.failure.code == AiFailureCode.TOKEN_EXPIRED ||
                        event.failure.code == AiFailureCode.UNAUTHORIZED)
                ) {
                    sessionStore.clear()
                }
                if (event is AiStreamEvent.Completed || event is AiStreamEvent.Failed) {
                    receivedTerminal = true
                }
                emit(event)
            }

            if (!receivedTerminal) {
                emit(
                    AiStreamEvent.Failed(
                        AiFailure(
                            code = AiFailureCode.NETWORK,
                            message = "Response stream ended unexpectedly before completion.",
                            retryable = true,
                        ),
                    ),
                )
            }
        }
    }
}
