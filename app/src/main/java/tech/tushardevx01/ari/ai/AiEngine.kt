package tech.tushardevx01.ari.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface AiEngine {
    val providerId: String
    fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent>
}

class UnconfiguredAiEngine : AiEngine {
    override val providerId: String = "none"

    override fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent> {
        return flowOf(
            AiStreamEvent.NotConfigured(
                notice = "Local Only mode is active. Switch provider to Auto, Gemini, or Groq in Settings to connect to your backend.",
            ),
        )
    }
}
