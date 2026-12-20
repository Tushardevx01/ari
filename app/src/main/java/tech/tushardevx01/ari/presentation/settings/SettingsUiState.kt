package tech.tushardevx01.ari.presentation.settings

import androidx.compose.runtime.Immutable
import tech.tushardevx01.ari.ai.AiProviderConfig
import tech.tushardevx01.ari.device.DeviceMetadata
import tech.tushardevx01.ari.domain.model.PermissionEntry
import tech.tushardevx01.ari.domain.model.UserPreferences

@Immutable
data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val providerOptions: List<AiProviderConfig> = AiProviderConfig.availablePlaceholders,
    val permissions: List<PermissionEntry> = emptyList(),
    val deviceMetadata: DeviceMetadata? = null,
    val messageCount: Int = 0,
)
