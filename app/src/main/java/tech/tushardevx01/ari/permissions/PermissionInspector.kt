package tech.tushardevx01.ari.permissions

import tech.tushardevx01.ari.domain.model.PermissionEntry
import tech.tushardevx01.ari.domain.model.PermissionState

interface PermissionInspector {
    fun inspectDeclaredPermissions(): List<PermissionEntry>
}

/**
 * Read-only inspector for Phase 3.
 * Only INTERNET is declared so ARI can talk to its authenticated HTTPS backend.
 */
class AriPermissionInspector : PermissionInspector {
    override fun inspectDeclaredPermissions(): List<PermissionEntry> = listOf(
        PermissionEntry(
            title = "Network Access",
            description = "Declared for authenticated HTTPS calls to your ARI backend only. No provider API keys live in this app.",
            state = PermissionState.GRANTED,
        ),
        PermissionEntry(
            title = "Microphone",
            description = "Not declared in manifest. Will be requested only when voice input is implemented.",
            state = PermissionState.NOT_REQUESTED,
        ),
        PermissionEntry(
            title = "Secure Session Storage",
            description = "Session token is encrypted with Android Keystore (AES-256-GCM) and cleared on sign-out or expiration.",
            state = PermissionState.GRANTED,
        ),
        PermissionEntry(
            title = "Cloud Conversation Sync",
            description = "Conversations persist on your Neon PostgreSQL backend when signed in, with a bounded local cache.",
            state = PermissionState.GRANTED,
        ),
    )
}
