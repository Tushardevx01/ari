package tech.tushardevx01.ari.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.ai.BackendCapabilities
import tech.tushardevx01.ari.ai.BackendUrlValidator
import tech.tushardevx01.ari.core.dispatchers.DefaultDispatcherProvider
import tech.tushardevx01.ari.core.dispatchers.DispatcherProvider
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.remote.AndroidAttachmentFileGateway
import tech.tushardevx01.ari.data.remote.AttachmentFileGateway
import tech.tushardevx01.ari.data.security.SessionStore
import tech.tushardevx01.ari.device.DeviceInfoProvider
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.repository.ConversationRepository
import tech.tushardevx01.ari.domain.repository.FileTransferRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.domain.usecase.UpdatePreferencesUseCase
import tech.tushardevx01.ari.permissions.PermissionInspector

class SettingsViewModel(
    private val observePreferencesUseCase: ObservePreferencesUseCase,
    observeConversationUseCase: ObserveConversationUseCase,
    private val conversationRepository: ConversationRepository,
    private val updatePreferencesUseCase: UpdatePreferencesUseCase,
    private val clearConversationUseCase: ClearConversationUseCase,
    private val syncCloudConversationsUseCase: SyncCloudConversationsUseCase,
    private val backendApi: AriBackendApi,
    private val sessionStore: SessionStore,
    private val permissionInspector: PermissionInspector,
    deviceInfoProvider: DeviceInfoProvider,
    private val fileTransferRepository: FileTransferRepository? = null,
    private val attachmentFileGateway: AttachmentFileGateway? = null,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider(),
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(permissionInspector.inspectDeclaredPermissions())
    private val deviceMetadata = deviceInfoProvider.getMetadata()

    private val isAuthBusy = MutableStateFlow(false)
    private val authFeedback = MutableStateFlow<String?>(null)
    private val authError = MutableStateFlow<String?>(null)
    private val isCheckingHealth = MutableStateFlow(false)
    private val backendCapabilities = MutableStateFlow<BackendCapabilities?>(null)

    private data class BackendState(
        val isAuthBusy: Boolean,
        val authFeedback: String?,
        val authError: String?,
        val isCheckingHealth: Boolean,
        val capabilities: BackendCapabilities?,
    )

    private val backendFlow = combine(
        isAuthBusy,
        authFeedback,
        authError,
        isCheckingHealth,
        backendCapabilities,
    ) { busy, feedback, error, checking, caps ->
        BackendState(busy, feedback, error, checking, caps)
    }

    private val baseFlow = combine(
        observePreferencesUseCase(),
        observeConversationUseCase(),
        conversationRepository.conversations,
        sessionStore.sessionFlow,
        backendFlow,
    ) { preferences, messages, cloudList, session, backend ->
        listOf(preferences, messages, cloudList, session, backend)
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        baseFlow,
        permissionsFlow,
    ) { packed, permissions ->
        @Suppress("UNCHECKED_CAST")
        val preferences = packed[0] as tech.tushardevx01.ari.domain.model.UserPreferences
        @Suppress("UNCHECKED_CAST")
        val messages = packed[1] as List<tech.tushardevx01.ari.domain.model.ConversationMessage>
        @Suppress("UNCHECKED_CAST")
        val cloudList = packed[2] as List<tech.tushardevx01.ari.domain.model.ConversationSummary>
        val session = packed[3] as tech.tushardevx01.ari.data.security.StoredSession?
        val backend = packed[4] as BackendState
        val validSession = session?.takeUnless { it.isExpired() }
        SettingsUiState(
            preferences = preferences,
            permissions = permissions,
            deviceMetadata = deviceMetadata,
            messageCount = messages.size,
            cloudConversationCount = cloudList.size,
            isSignedIn = validSession != null,
            sessionExpiresAtEpochSeconds = validSession?.expiresAtEpochSeconds,
            isAuthBusy = backend.isAuthBusy,
            authFeedback = backend.authFeedback,
            authError = backend.authError,
            isCheckingHealth = backend.isCheckingHealth,
            backendCapabilities = backend.capabilities,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            preferences = observePreferencesUseCase().value,
            permissions = permissionsFlow.value,
            deviceMetadata = deviceMetadata,
            messageCount = observeConversationUseCase().value.size,
        ),
    )

    fun refreshPermissions() {
        permissionsFlow.value = permissionInspector.inspectDeclaredPermissions()
    }

    fun onThemeModeSelected(mode: ThemeMode) {
        viewModelScope.launch { updatePreferencesUseCase.setThemeMode(mode) }
    }

    fun onAccentSelected(option: AccentOption) {
        viewModelScope.launch { updatePreferencesUseCase.setAccentOption(option) }
    }

    fun onProviderSelected(provider: AiProviderOption) {
        viewModelScope.launch { updatePreferencesUseCase.setSelectedProvider(provider) }
    }

    fun onFallbackEnabledChanged(enabled: Boolean) {
        viewModelScope.launch { updatePreferencesUseCase.setFallbackEnabled(enabled) }
    }

    fun onBackendUrlSaved(url: String) {
        authError.value = null
        authFeedback.value = null
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            backendCapabilities.value = null
            viewModelScope.launch {
                updatePreferencesUseCase.setBackendUrl("")
                val restored = observePreferencesUseCase().value.backendUrl
                authFeedback.value = if (restored.isNotBlank()) {
                    "Restored default backend URL."
                } else {
                    "Backend URL cleared."
                }
            }
            return
        }

        val validated = BackendUrlValidator.validateHttps(trimmed)
        if (validated == null) {
            authError.value = "Enter a valid HTTPS backend URL (HTTP and malformed URLs are not allowed)."
            return
        }

        backendCapabilities.value = null
        viewModelScope.launch {
            updatePreferencesUseCase.setBackendUrl(validated)
            authFeedback.value = "Backend URL saved."
        }
    }

    fun onCheckBackendHealth() {
        val url = observePreferencesUseCase().value.backendUrl
        viewModelScope.launch {
            isCheckingHealth.value = true
            authError.value = null
            authFeedback.value = null
            when (val result = backendApi.checkHealth(url)) {
                is AriResult.Success -> {
                    backendCapabilities.value = result.data
                    authFeedback.value = "Backend reachable."
                }
                is AriResult.Failure -> {
                    backendCapabilities.value = null
                    authError.value = result.reason
                }
            }
            isCheckingHealth.value = false
        }
    }

    fun onSignIn(accessCode: String) {
        val url = observePreferencesUseCase().value.backendUrl
        if (accessCode.isBlank()) {
            authError.value = "Enter your ARI access code."
            return
        }
        viewModelScope.launch {
            isAuthBusy.value = true
            authError.value = null
            authFeedback.value = null
            when (val result = backendApi.createSession(url, accessCode)) {
                is AriResult.Success -> {
                    sessionStore.save(result.data)
                    authFeedback.value = "Signed in securely via Android Keystore."
                    syncCloudConversationsUseCase.refreshList()
                }
                is AriResult.Failure -> {
                    authError.value = result.reason
                }
            }
            isAuthBusy.value = false
        }
    }

    fun onSignOut() {
        val url = observePreferencesUseCase().value.backendUrl
        val current = sessionStore.getValidSession()
        viewModelScope.launch {
            isAuthBusy.value = true
            authError.value = null
            if (current != null && url.isNotBlank()) {
                backendApi.logout(url, current.token)
            }
            sessionStore.clear()
            authFeedback.value = "Signed out. Encrypted session token removed."
            isAuthBusy.value = false
        }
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

    fun onClearLocalSession() {
        viewModelScope.launch {
            clearConversationUseCase()
            authFeedback.value = "Local session cleared. Cloud history was not deleted."
        }
    }

    fun onDeleteCloudHistory(onCompleted: () -> Unit = {}) {
        if (isAuthBusy.value) return
        viewModelScope.launch {
            isAuthBusy.value = true
            authError.value = null
            authFeedback.value = null
            try {
                val attachedFilesBeforeDelete = listAttachedCloudFilesBeforeDelete()
                when (val result = syncCloudConversationsUseCase.deleteAllCloudHistory()) {
                    is AriResult.Success -> {
                        if (attachedFilesBeforeDelete.isNotEmpty() && attachmentFileGateway != null) {
                            withContext(dispatchers.io) {
                                attachedFilesBeforeDelete.forEach { file ->
                                    if (AndroidAttachmentFileGateway.isSafeAttachmentId(file.id)) {
                                        attachmentFileGateway.deleteCachedFile(file)
                                    }
                                }
                            }
                        }
                        authFeedback.value = "Deleted ${result.data} conversation(s) from cloud history."
                        onCompleted()
                    }
                    is AriResult.Failure -> {
                        authError.value = result.reason
                    }
                }
            } finally {
                isAuthBusy.value = false
            }
        }
    }

    private suspend fun listAttachedCloudFilesBeforeDelete(): List<StoredFile> {
        val filesResult = if (fileTransferRepository != null) {
            fileTransferRepository.listFiles(conversationId = null)
        } else {
            val url = observePreferencesUseCase().value.backendUrl.trim()
            val session = sessionStore.getValidSession() ?: return emptyList()
            if (url.isEmpty()) return emptyList()
            backendApi.listFiles(url, session.token, conversationId = null)
        }
        return when (filesResult) {
            is AriResult.Success -> filesResult.data.filter {
                it.conversationId != null && AndroidAttachmentFileGateway.isSafeAttachmentId(it.id)
            }
            is AriResult.Failure -> emptyList()
        }
    }
}
