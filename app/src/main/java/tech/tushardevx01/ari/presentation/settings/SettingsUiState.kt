package tech.tushardevx01.ari.presentation.settings

import androidx.compose.runtime.Immutable
import tech.tushardevx01.ari.ai.AiProviderConfig
import tech.tushardevx01.ari.ai.BackendCapabilities
import tech.tushardevx01.ari.device.DeviceMetadata
import tech.tushardevx01.ari.domain.model.PermissionEntry
import tech.tushardevx01.ari.domain.model.UserPreferences

@Immutable
data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val providerOptions: List<AiProviderConfig> = AiProviderConfig.availableProviders,
    val permissions: List<PermissionEntry> = emptyList(),
    val deviceMetadata: DeviceMetadata? = null,
    val messageCount: Int = 0,
    val cloudConversationCount: Int = 0,
    val isSignedIn: Boolean = false,
    val sessionExpiresAtEpochSeconds: Long? = null,
    val isAuthBusy: Boolean = false,
    val authFeedback: String? = null,
    val authError: String? = null,
    val isCheckingHealth: Boolean = false,
    val backendCapabilities: BackendCapabilities? = null,
)
