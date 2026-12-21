package tech.tushardevx01.ari.domain.local

import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.device.DeviceInfoProvider
import tech.tushardevx01.ari.domain.model.UserPreferences
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface LocalCommandResult {
    data object NotACommand : LocalCommandResult
    data class Handled(
        val responseText: String,
        val clearConversation: Boolean = false,
    ) : LocalCommandResult
}

/**
 * Deterministic on-device command engine that executes without network connectivity
 * and never masquerades as cloud Gemini or Groq responses.
 */
class LocalCommandEngine(
    private val clock: Clock,
    private val deviceInfoProvider: DeviceInfoProvider,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    fun evaluate(
        input: String,
        preferences: UserPreferences,
        isOnline: Boolean,
        isSignedIn: Boolean,
    ): LocalCommandResult {
        val normalized = input
            .trim()
            .lowercase(Locale.US)
            .trimEnd('?', '!', '.')

        return when (normalized) {
            "/help", "local help" -> LocalCommandResult.Handled(
                buildString {
                    appendLine("ARI Local Commands (works offline):")
                    appendLine("• /time — Current device time")
                    appendLine("• /date — Today's local date")
                    appendLine("• /status — Connectivity, provider & session status")
                    appendLine("• /device — App & device metadata")
                    appendLine("• /clear — Clear current local conversation")
                    append("Conversational AI responses require internet connectivity.")
                },
            )

            "/time", "what time is it", "current time" -> {
                val now = Instant.ofEpochMilli(clock.nowEpochMillis()).atZone(zoneId)
                val formatted = now.format(DateTimeFormatter.ofPattern("HH:mm:ss z", Locale.US))
                LocalCommandResult.Handled("Local device time: $formatted")
            }

            "/date", "what is today's date", "what date is it", "today's date" -> {
                val now = Instant.ofEpochMilli(clock.nowEpochMillis()).atZone(zoneId)
                val formatted = now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US))
                LocalCommandResult.Handled("Local date: $formatted")
            }

            "/status" -> {
                val conn = if (isOnline) "Online" else "Offline (local commands active)"
                val backendState = if (preferences.backendUrl.isBlank()) "Unset" else "Configured"
                val sessionState = if (isSignedIn) "Signed in" else "Signed out"
                LocalCommandResult.Handled(
                    buildString {
                        appendLine("ARI System Status:")
                        appendLine("• Connectivity: $conn")
                        appendLine("• AI Mode: ${preferences.selectedProvider.label}")
                        appendLine("• Fallback: ${if (preferences.fallbackEnabled) "Enabled" else "Disabled"}")
                        appendLine("• Backend URL: $backendState")
                        append("• Session: $sessionState")
                    },
                )
            }

            "/device" -> {
                val meta = deviceInfoProvider.getMetadata()
                LocalCommandResult.Handled(
                    "ARI ${meta.versionName} (${meta.packageName}) running on ${meta.deviceModel} · Android ${meta.androidVersion} (API ${meta.apiLevel}).",
                )
            }

            "/clear" -> LocalCommandResult.Handled(
                responseText = "Cleared local conversation buffer. Cloud history remains untouched.",
                clearConversation = true,
            )

            else -> LocalCommandResult.NotACommand
        }
    }
}
