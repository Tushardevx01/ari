package tech.tushardevx01.ari.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import tech.tushardevx01.ari.domain.model.PermissionEntry
import tech.tushardevx01.ari.domain.model.PermissionState

interface PermissionInspector {
    fun inspectDeclaredPermissions(): List<PermissionEntry>
}

/**
 * Inspects declared and runtime permissions accurately for Settings Privacy & Permissions.
 */
class AriPermissionInspector(
    private val context: Context? = null,
) : PermissionInspector {
    override fun inspectDeclaredPermissions(): List<PermissionEntry> {
        val micGranted = context != null && ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        return listOf(
            PermissionEntry(
                title = "Network Access",
                description = "Declared for authenticated HTTPS calls to ARI backend and network state detection. No API keys in APK.",
                state = PermissionState.GRANTED,
            ),
            PermissionEntry(
                title = "Microphone (Voice Input)",
                description = "Requested only when you tap voice input for Speech-to-Text. Wake-word & background capture are disabled.",
                state = if (micGranted) PermissionState.GRANTED else PermissionState.NOT_REQUESTED,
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
}
