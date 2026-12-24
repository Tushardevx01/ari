package tech.tushardevx01.ari.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import tech.tushardevx01.ari.BuildConfig
import tech.tushardevx01.ari.ai.BackendUrlValidator
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.model.VoicePreferences
import tech.tushardevx01.ari.domain.repository.PreferencesRepository

class SharedPreferencesRepository(
    context: Context,
    defaultBackendUrl: String = BuildConfig.ARI_BACKEND_URL,
) : PreferencesRepository {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val normalizedDefaultBackendUrl: String =
        BackendUrlValidator.validateHttps(defaultBackendUrl).orEmpty()

    private val _preferences = MutableStateFlow(loadPreferences())
    override val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

    override suspend fun updateThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _preferences.update { it.copy(themeMode = mode) }
    }

    override suspend fun updateAccentOption(option: AccentOption) {
        prefs.edit().putString(KEY_ACCENT_OPTION, option.name).apply()
        _preferences.update { it.copy(accentOption = option) }
    }

    override suspend fun updateSelectedProvider(provider: AiProviderOption) {
        prefs.edit().putString(KEY_PROVIDER_ID, provider.id).apply()
        _preferences.update { it.copy(selectedProvider = provider) }
    }

    override suspend fun updateFallbackEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FALLBACK_ENABLED, enabled).apply()
        _preferences.update { it.copy(fallbackEnabled = enabled) }
    }

    override suspend fun updateBackendUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_BACKEND_URL).apply()
            _preferences.update { it.copy(backendUrl = normalizedDefaultBackendUrl) }
            return
        }
        val validated = BackendUrlValidator.validateHttps(trimmed) ?: return
        prefs.edit().putString(KEY_BACKEND_URL, validated).apply()
        _preferences.update { it.copy(backendUrl = validated) }
    }

    override suspend fun updateSpeechRate(rate: Float) {
        prefs.edit().putFloat(KEY_SPEECH_RATE, rate).apply()
        _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(speechRate = rate)) }
    }

    override suspend fun updateSpeechPitch(pitch: Float) {
        prefs.edit().putFloat(KEY_SPEECH_PITCH, pitch).apply()
        _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(speechPitch = pitch)) }
    }

    override suspend fun updateSpokenRepliesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPOKEN_REPLIES, enabled).apply()
        _preferences.update {
            it.copy(voicePreferences = it.voicePreferences.copy(spokenRepliesEnabled = enabled))
        }
    }

    override suspend fun updateHapticsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTICS, enabled).apply()
        _preferences.update {
            it.copy(voicePreferences = it.voicePreferences.copy(hapticsEnabled = enabled))
        }
    }

    private fun loadPreferences(): UserPreferences {
        val themeName = prefs.getString(KEY_THEME_MODE, ThemeMode.LIGHT.name)
        val themeMode = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.LIGHT

        val accentName = prefs.getString(KEY_ACCENT_OPTION, AccentOption.ELECTRIC_BLUE.name)
        val accentOption =
            AccentOption.entries.firstOrNull { it.name == accentName } ?: AccentOption.ELECTRIC_BLUE

        val providerId = prefs.getString(KEY_PROVIDER_ID, AiProviderOption.AUTO.id)
        val provider = AiProviderOption.entries.firstOrNull {
            it.id == providerId && it.isAvailable
        } ?: AiProviderOption.AUTO

        val storedRaw = prefs.getString(KEY_BACKEND_URL, null)
        val overrideUrl = storedRaw?.let(BackendUrlValidator::validateHttps)
        if (storedRaw != null && overrideUrl == null) {
            prefs.edit().remove(KEY_BACKEND_URL).apply()
        }
        val backendUrl = overrideUrl ?: normalizedDefaultBackendUrl

        return UserPreferences(
            themeMode = themeMode,
            accentOption = accentOption,
            selectedProvider = provider,
            fallbackEnabled = prefs.getBoolean(KEY_FALLBACK_ENABLED, true),
            backendUrl = backendUrl,
            voicePreferences = VoicePreferences(
                speechRate = prefs.getFloat(KEY_SPEECH_RATE, 1.0f),
                speechPitch = prefs.getFloat(KEY_SPEECH_PITCH, 1.0f),
                spokenRepliesEnabled = prefs.getBoolean(KEY_SPOKEN_REPLIES, false),
                hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            ),
        )
    }

    private companion object {
        const val PREFS_NAME = "ari_preferences"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_ACCENT_OPTION = "accent_option"
        const val KEY_PROVIDER_ID = "ai_provider_id"
        const val KEY_FALLBACK_ENABLED = "ai_fallback_enabled"
        const val KEY_BACKEND_URL = "ai_backend_url"
        const val KEY_SPEECH_RATE = "voice_speech_rate"
        const val KEY_SPEECH_PITCH = "voice_speech_pitch"
        const val KEY_SPOKEN_REPLIES = "voice_spoken_replies"
        const val KEY_HAPTICS = "voice_haptics"
    }
}
