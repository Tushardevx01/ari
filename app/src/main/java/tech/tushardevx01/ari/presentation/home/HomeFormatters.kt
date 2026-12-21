package tech.tushardevx01.ari.presentation.home

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class AriCapabilityItem(
    val title: String,
    val description: String,
    val isAvailable: Boolean,
)

object AriFeatureCatalog {
    val availableFeatures: List<AriCapabilityItem> = listOf(
        AriCapabilityItem(
            title = "Gemini & Groq Chat",
            description = "Real-time streaming responses routed securely through ARI's backend.",
            isAvailable = true,
        ),
        AriCapabilityItem(
            title = "Auto Mode & Fallback",
            description = "Automatic provider selection and pre-stream fallback between Gemini and Groq.",
            isAvailable = true,
        ),
        AriCapabilityItem(
            title = "Cloud Conversation History",
            description = "Sync, reopen, and delete saved threads stored in Neon PostgreSQL.",
            isAvailable = true,
        ),
        AriCapabilityItem(
            title = "Private File Attachments",
            description = "Presigned Cloudflare R2 uploads, downloads, and deletion per conversation.",
            isAvailable = true,
        ),
        AriCapabilityItem(
            title = "Encrypted Session Auth",
            description = "Access-code sign-in backed by Android Keystore AES-256-GCM storage.",
            isAvailable = true,
        ),
        AriCapabilityItem(
            title = "Local Offline Commands",
            description = "Deterministic on-device commands (/help, /time, /date, /status, /device, /clear) without internet.",
            isAvailable = true,
        ),
        AriCapabilityItem(
            title = "Explicit Voice Input & Speech",
            description = "Tap-to-speak Speech-to-Text with optional Text-to-Speech replies. No background capture.",
            isAvailable = true,
        ),
    )

    val plannedFeatures: List<AriCapabilityItem> = listOf(
        AriCapabilityItem(
            title = "AI Document Understanding",
            description = "Analyze uploaded documents and images inside AI conversations.",
            isAvailable = false,
        ),
        AriCapabilityItem(
            title = "Wake-Word & Memory",
            description = "Hands-free activation (intentionally disabled) and long-term cross-session memory.",
            isAvailable = false,
        ),
    )
}

fun resolveTimeOfDayGreeting(
    epochMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val hour = Instant.ofEpochMilli(epochMillis).atZone(zoneId).hour
    return when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
}

fun formatConversationTimestamp(
    updatedAtIso: String,
    nowEpochMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String? {
    if (updatedAtIso.isBlank()) return null
    return runCatching {
        val target = Instant.parse(updatedAtIso.trim()).atZone(zoneId)
        val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()
        val targetDate = target.toLocalDate()
        val timeText = target.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
        when (targetDate) {
            today -> "Today · $timeText"
            today.minusDays(1) -> "Yesterday · $timeText"
            else -> "${target.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))} · $timeText"
        }
    }.getOrNull()
}
