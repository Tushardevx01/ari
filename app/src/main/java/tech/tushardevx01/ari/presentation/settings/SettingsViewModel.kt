package tech.tushardevx01.ari.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tech.tushardevx01.ari.device.DeviceInfoProvider
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.UpdatePreferencesUseCase
import tech.tushardevx01.ari.permissions.PermissionInspector

class SettingsViewModel(
    observePreferencesUseCase: ObservePreferencesUseCase,
    observeConversationUseCase: ObserveConversationUseCase,
    private val updatePreferencesUseCase: UpdatePreferencesUseCase,
    private val clearConversationUseCase: ClearConversationUseCase,
    permissionInspector: PermissionInspector,
    deviceInfoProvider: DeviceInfoProvider,
) : ViewModel() {

    private val permissions = permissionInspector.inspectDeclaredPermissions()
    private val deviceMetadata = deviceInfoProvider.getMetadata()

    val uiState: StateFlow<SettingsUiState> = combine(
        observePreferencesUseCase(),
        observeConversationUseCase(),
    ) { preferences, messages ->
        SettingsUiState(
            preferences = preferences,
            permissions = permissions,
            deviceMetadata = deviceMetadata,
            messageCount = messages.size,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            preferences = observePreferencesUseCase().value,
            permissions = permissions,
            deviceMetadata = deviceMetadata,
            messageCount = observeConversationUseCase().value.size,
        ),
    )

    fun onThemeModeSelected(mode: ThemeMode) {
        viewModelScope.launch { updatePreferencesUseCase.setThemeMode(mode) }
    }

    fun onAccentSelected(option: AccentOption) {
        viewModelScope.launch { updatePreferencesUseCase.setAccentOption(option) }
    }

    fun onProviderSelected(provider: AiProviderOption) {
        viewModelScope.launch { updatePreferencesUseCase.setSelectedProvider(provider) }
    }

    fun onSpeechRateChanged(rate: Float) {
        viewModelScope.launch { updatePreferencesUseCase.setSpeechRate(rate) }
    }

    fun onSpeechPitchChanged(pitch: Float) {
        viewModelScope.launch { updatePreferencesUseCase.setSpeechPitch(pitch) }
    }

    fun onSpokenRepliesChanged(enabled: Boolean) {
        viewModelScope.launch { updatePreferencesUseCase.setSpokenRepliesEnabled(enabled) }
    }

    fun onHapticsChanged(enabled: Boolean) {
        viewModelScope.launch { updatePreferencesUseCase.setHapticsEnabled(enabled) }
    }

    fun onClearConversation() {
        viewModelScope.launch { clearConversationUseCase() }
    }
}
