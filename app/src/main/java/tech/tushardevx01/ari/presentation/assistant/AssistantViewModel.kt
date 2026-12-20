package tech.tushardevx01.ari.presentation.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.security.SessionStore
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.repository.ConversationRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendMessageStatus
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.voice.VoiceController

class AssistantViewModel(
    observeConversationUseCase: ObserveConversationUseCase,
    observePreferencesUseCase: ObservePreferencesUseCase,
    private val conversationRepository: ConversationRepository,
    private val sendUserMessageUseCase: SendUserMessageUseCase,
    private val clearConversationUseCase: ClearConversationUseCase,
    private val syncCloudConversationsUseCase: SyncCloudConversationsUseCase,
    private val sessionStore: SessionStore,
    private val voiceController: VoiceController,
) : ViewModel() {

    private val inputText = MutableStateFlow("")
    private val isGenerating = MutableStateFlow(false)
    private val activeProviderLabel = MutableStateFlow<String?>(null)
    private val isHistoryLoading = MutableStateFlow(false)
    private val historyError = MutableStateFlow<String?>(null)
    private var activeGenerationJob: Job? = null

    private data class TransientState(
        val isGenerating: Boolean,
        val activeProviderLabel: String?,
        val isHistoryLoading: Boolean,
        val historyError: String?,
    )

    private val transientFlow = combine(
        isGenerating,
        activeProviderLabel,
        isHistoryLoading,
        historyError,
    ) { generating, provider, loading, error ->
        TransientState(generating, provider, loading, error)
    }

    val uiState: StateFlow<AssistantUiState> = combine(
        voiceController.assistantState,
        observeConversationUseCase(),
        conversationRepository.conversations,
        conversationRepository.activeConversationId,
        combine(inputText, observePreferencesUseCase(), sessionStore.sessionFlow, transientFlow) { draft, prefs, session, transient ->
            listOf(draft, prefs, session, transient)
        },
    ) { state, messages, conversations, activeId, packed ->
        val draft = packed[0] as String
        @Suppress("UNCHECKED_CAST")
        val prefs = packed[1] as tech.tushardevx01.ari.domain.model.UserPreferences
        val session = packed[2] as tech.tushardevx01.ari.data.security.StoredSession?
        val transient = packed[3] as TransientState

        AssistantUiState(
            assistantState = state,
            messages = messages,
            conversations = conversations,
            activeConversationId = activeId,
            inputText = draft,
            isMicrophoneActive = voiceController.isMicrophoneActive,
            hapticsEnabled = prefs.voicePreferences.hapticsEnabled,
            selectedProvider = prefs.selectedProvider,
            isGenerating = transient.isGenerating,
            activeProviderLabel = transient.activeProviderLabel,
            isSignedIn = session != null && !session.isExpired(),
            isHistoryLoading = transient.isHistoryLoading,
            historyError = transient.historyError,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AssistantUiState(
            assistantState = voiceController.assistantState.value,
            isMicrophoneActive = voiceController.isMicrophoneActive,
        ),
    )

    init {
        refreshCloudConversations()
    }

    fun onInputTextChanged(text: String) {
        inputText.value = text
    }

    fun onSendMessage() {
        val textToSend = inputText.value.trim()
        if (textToSend.isEmpty() || isGenerating.value) return
        inputText.value = ""
        launchGeneration(textToSend, isRetry = false)
    }

    fun onRetryMessage(prompt: String, failedMessageId: String) {
        if (isGenerating.value) return
        viewModelScope.launch {
            conversationRepository.removeMessage(failedMessageId)
            launchGeneration(prompt, isRetry = true)
        }
    }

    fun onStopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        isGenerating.value = false
        activeProviderLabel.value = null
        voiceController.reset()
    }

    private fun launchGeneration(prompt: String, isRetry: Boolean) {
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            isGenerating.value = true
            activeProviderLabel.value = null
            voiceController.setState(AssistantState.THINKING)
            try {
                sendUserMessageUseCase(prompt, isRetry = isRetry).collect { status ->
                    when (status) {
                        SendMessageStatus.Thinking -> {
                            voiceController.setState(AssistantState.THINKING)
                        }
                        is SendMessageStatus.Streaming -> {
                            activeProviderLabel.value = status.providerId?.replaceFirstChar { it.uppercase() }
                            voiceController.setState(AssistantState.SPEAKING)
                        }
                        SendMessageStatus.Completed -> {
                            voiceController.reset()
                            refreshCloudConversations()
                        }
                        is SendMessageStatus.Notice -> {
                            voiceController.reset()
                        }
                        is SendMessageStatus.Failed -> {
                            voiceController.reset()
                        }
                        SendMessageStatus.Idle -> Unit
                    }
                }
            } catch (_: CancellationException) {
                voiceController.reset()
            } finally {
                isGenerating.value = false
                activeProviderLabel.value = null
            }
        }
    }

    fun refreshCloudConversations() {
        if (sessionStore.getValidSession() == null) {
            historyError.value = null
            return
        }
        viewModelScope.launch {
            isHistoryLoading.value = true
            historyError.value = null
            when (val result = syncCloudConversationsUseCase.refreshList()) {
                is AriResult.Success -> {
                    // Hydrate the most recent cloud conversation when local cache is empty on startup.
                    if (conversationRepository.messages.value.isEmpty() && result.data.isNotEmpty()) {
                        syncCloudConversationsUseCase.openConversation(result.data.first().id)
                    }
                }
                is AriResult.Failure -> {
                    historyError.value = result.reason
                }
            }
            isHistoryLoading.value = false
        }
    }

    fun onOpenConversation(conversationId: String) {
        onStopGeneration()
        viewModelScope.launch {
            isHistoryLoading.value = true
            historyError.value = null
            when (val result = syncCloudConversationsUseCase.openConversation(conversationId)) {
                is AriResult.Success -> Unit
                is AriResult.Failure -> historyError.value = result.reason
            }
            isHistoryLoading.value = false
        }
    }

    fun onDeleteCloudConversation(conversationId: String) {
        viewModelScope.launch {
            historyError.value = null
            when (val result = syncCloudConversationsUseCase.deleteConversation(conversationId)) {
                is AriResult.Success -> Unit
                is AriResult.Failure -> historyError.value = result.reason
            }
        }
    }

    fun onStartNewConversation() {
        onStopGeneration()
        viewModelScope.launch {
            clearConversationUseCase()
            voiceController.reset()
        }
    }

    fun onVoiceButtonTapped() {
        if (!isGenerating.value) {
            voiceController.onPrimaryButtonTap()
        }
    }

    fun onStateSelected(state: AssistantState) {
        if (!isGenerating.value) {
            voiceController.setState(state)
        }
    }

    fun onClearLocalSession() {
        onStopGeneration()
        viewModelScope.launch {
            clearConversationUseCase()
            voiceController.reset()
        }
    }
}
