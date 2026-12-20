package tech.tushardevx01.ari.permissions

import tech.tushardevx01.ari.domain.model.PermissionEntry
import tech.tushardevx01.ari.domain.model.PermissionState

interface PermissionInspector {
    fun inspectDeclaredPermissions(): List<PermissionEntry>
}

/**
 * Read-only inspector for Phase 2.
 * No dangerous permissions are declared in AndroidManifest.xml yet.
 */
class Phase2PermissionInspector : PermissionInspector {
    override fun inspectDeclaredPermissions(): List<PermissionEntry> = listOf(
        PermissionEntry(
            title = "Microphone",
            description = "Not declared in manifest. Will be requested only when voice input is implemented.",
            state = PermissionState.NOT_REQUESTED,
        ),
        PermissionEntry(
            title = "Network Access",
            description = "Not declared in manifest. No external AI provider calls are made in this build.",
            state = PermissionState.DISABLED,
        ),
        PermissionEntry(
            title = "Local Preferences",
            description = "Stores theme, accent, and voice tuning on this device only.",
            state = PermissionState.GRANTED,
        ),
        PermissionEntry(
            title = "Conversation History",
            description = "Held in memory for the current session only. Cleared when the app closes.",
            state = PermissionState.GRANTED,
        ),
    )
}
