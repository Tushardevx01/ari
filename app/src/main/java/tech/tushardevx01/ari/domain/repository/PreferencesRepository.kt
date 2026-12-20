package tech.tushardevx01.ari.domain.repository

import kotlinx.coroutines.flow.StateFlow
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.model.UserPreferences

interface PreferencesRepository {
    val preferences: StateFlow<UserPreferences>
    suspend fun updateThemeMode(mode: ThemeMode)
    suspend fun updateAccentOption(option: AccentOption)
    suspend fun updateSelectedProvider(provider: AiProviderOption)
    suspend fun updateFallbackEnabled(enabled: Boolean)
    suspend fun updateBackendUrl(url: String)
    suspend fun updateSpeechRate(rate: Float)
    suspend fun updateSpeechPitch(pitch: Float)
    suspend fun updateSpokenRepliesEnabled(enabled: Boolean)
    suspend fun updateHapticsEnabled(enabled: Boolean)
}
