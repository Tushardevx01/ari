package tech.tushardevx01.ari.ai

import tech.tushardevx01.ari.domain.model.AiProviderOption

data class AiProviderConfig(
    val option: AiProviderOption,
    val requiresNetwork: Boolean,
    val requiresBackendAuth: Boolean,
) {
    companion object {
        val availableProviders: List<AiProviderConfig> = listOf(
            AiProviderConfig(
                option = AiProviderOption.AUTO,
                requiresNetwork = true,
                requiresBackendAuth = true,
            ),
            AiProviderConfig(
                option = AiProviderOption.GEMINI,
                requiresNetwork = true,
                requiresBackendAuth = true,
            ),
            AiProviderConfig(
                option = AiProviderOption.GROQ,
                requiresNetwork = true,
                requiresBackendAuth = true,
            ),
            AiProviderConfig(
                option = AiProviderOption.NONE,
                requiresNetwork = false,
                requiresBackendAuth = false,
            ),
        )
    }
}
