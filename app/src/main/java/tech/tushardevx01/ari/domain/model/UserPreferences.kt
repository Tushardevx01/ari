package tech.tushardevx01.ari.domain.model

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System"),
}

enum class AccentOption(val label: String) {
    CYAN("Cyan"),
    ELECTRIC_BLUE("Electric Blue"),
}

enum class AiProviderOption(
    val id: String,
    val label: String,
    val subtitle: String,
    val isAvailable: Boolean,
) {
    AUTO(
        id = "auto",
        label = "Auto (Recommended)",
        subtitle = "Intelligent routing between Gemini and Groq with fallback",
        isAvailable = true,
    ),
    GEMINI(
        id = "gemini",
        label = "Google Gemini",
        subtitle = "Fast multimodal reasoning routed via ARI backend",
        isAvailable = true,
    ),
    GROQ(
        id = "groq",
        label = "Groq",
        subtitle = "Ultra-low-latency inference routed via ARI backend",
        isAvailable = true,
    ),
    NONE(
        id = "none",
        label = "Local Only (Offline)",
        subtitle = "No network requests — messages stay on this device",
        isAvailable = true,
    ),
}

data class VoicePreferences(
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val spokenRepliesEnabled: Boolean = false,
    val hapticsEnabled: Boolean = true,
)

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val accentOption: AccentOption = AccentOption.ELECTRIC_BLUE,
    val selectedProvider: AiProviderOption = AiProviderOption.AUTO,
    val fallbackEnabled: Boolean = true,
    val backendUrl: String = "",
    val voicePreferences: VoicePreferences = VoicePreferences(),
)
