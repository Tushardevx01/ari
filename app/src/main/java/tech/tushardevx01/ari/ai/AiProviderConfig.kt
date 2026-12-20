package tech.tushardevx01.ari.ai

import tech.tushardevx01.ari.domain.model.AiProviderOption

data class AiProviderConfig(
    val option: AiProviderOption,
    val requiresNetwork: Boolean,
    val requiresApiKey: Boolean,
) {
    companion object {
        val availablePlaceholders: List<AiProviderConfig> = listOf(
            AiProviderConfig(
                option = AiProviderOption.NONE,
                requiresNetwork = false,
                requiresApiKey = false,
            ),
            AiProviderConfig(
                option = AiProviderOption.CLOUD_PLACEHOLDER,
                requiresNetwork = true,
                requiresApiKey = true,
            ),
            AiProviderConfig(
                option = AiProviderOption.LOCAL_PLACEHOLDER,
                requiresNetwork = false,
                requiresApiKey = false,
            ),
        )
    }
}
