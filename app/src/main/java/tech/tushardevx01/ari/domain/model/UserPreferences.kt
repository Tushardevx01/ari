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
    NONE(
        id = "none",
        label = "Not Configured",
        subtitle = "Local interface only — no external requests",
        isAvailable = true,
    ),
    CLOUD_PLACEHOLDER(
        id = "cloud_planned",
        label = "Cloud Provider",
        subtitle = "Planned for a future phase (bring your own key)",
        isAvailable = false,
    ),
    LOCAL_PLACEHOLDER(
        id = "local_planned",
        label = "On-Device Runtime",
        subtitle = "Planned for a future phase (offline inference)",
        isAvailable = false,
    ),
}

data class VoicePreferences(
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val spokenRepliesEnabled: Boolean = false,
    val hapticsEnabled: Boolean = true,
)

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentOption: AccentOption = AccentOption.CYAN,
    val selectedProvider: AiProviderOption = AiProviderOption.NONE,
    val voicePreferences: VoicePreferences = VoicePreferences(),
)
