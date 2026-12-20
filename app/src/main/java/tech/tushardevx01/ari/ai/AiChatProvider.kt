package tech.tushardevx01.ari.ai

import kotlinx.coroutines.flow.Flow
import tech.tushardevx01.ari.domain.model.AiProviderOption

interface AiChatProvider {
    val providerId: String
    val option: AiProviderOption
    fun stream(
        baseUrl: String,
        token: String,
        request: AiChatRequest,
    ): Flow<AiStreamEvent>
}

class GeminiProvider(
    private val backendApi: AriBackendApi,
) : AiChatProvider {
    override val providerId: String = "gemini"
    override val option: AiProviderOption = AiProviderOption.GEMINI

    override fun stream(
        baseUrl: String,
        token: String,
        request: AiChatRequest,
    ): Flow<AiStreamEvent> = backendApi.streamChat(
        baseUrl = baseUrl,
        token = token,
        request = request.copy(requestedProvider = AiProviderOption.GEMINI),
    )
}

class GroqProvider(
    private val backendApi: AriBackendApi,
) : AiChatProvider {
    override val providerId: String = "groq"
    override val option: AiProviderOption = AiProviderOption.GROQ

    override fun stream(
        baseUrl: String,
        token: String,
        request: AiChatRequest,
    ): Flow<AiStreamEvent> = backendApi.streamChat(
        baseUrl = baseUrl,
        token = token,
        request = request.copy(requestedProvider = AiProviderOption.GROQ),
    )
}
