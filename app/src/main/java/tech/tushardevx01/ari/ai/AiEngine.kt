package tech.tushardevx01.ari.ai

sealed interface AiEngineResult {
    data class NotConfigured(val notice: String) : AiEngineResult
    data class Reply(val text: String) : AiEngineResult
    data class Error(val message: String) : AiEngineResult
}

interface AiEngine {
    val providerId: String
    suspend fun respond(prompt: String): AiEngineResult
}

class UnconfiguredAiEngine : AiEngine {
    override val providerId: String = "none"

    override suspend fun respond(prompt: String): AiEngineResult {
        return AiEngineResult.NotConfigured(
            notice = "No AI provider is connected yet. Your message is stored in this local session only.",
        )
    }
}
