package tech.tushardevx01.ari.domain.usecase

import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.repository.PreferencesRepository

class UpdatePreferencesUseCase(
    private val preferencesRepository: PreferencesRepository,
) {
    suspend fun setThemeMode(mode: ThemeMode) = preferencesRepository.updateThemeMode(mode)

    suspend fun setAccentOption(option: AccentOption) =
        preferencesRepository.updateAccentOption(option)

    suspend fun setSelectedProvider(provider: AiProviderOption) {
        if (provider.isAvailable) {
            preferencesRepository.updateSelectedProvider(provider)
        }
    }

    suspend fun setFallbackEnabled(enabled: Boolean) =
        preferencesRepository.updateFallbackEnabled(enabled)

    suspend fun setBackendUrl(url: String) =
        preferencesRepository.updateBackendUrl(url)

    suspend fun setSpeechRate(rate: Float) =
        preferencesRepository.updateSpeechRate(rate.coerceIn(0.6f, 1.6f))

    suspend fun setSpeechPitch(pitch: Float) =
        preferencesRepository.updateSpeechPitch(pitch.coerceIn(0.7f, 1.4f))

    suspend fun setSpokenRepliesEnabled(enabled: Boolean) =
        preferencesRepository.updateSpokenRepliesEnabled(enabled)

    suspend fun setHapticsEnabled(enabled: Boolean) =
        preferencesRepository.updateHapticsEnabled(enabled)
}
