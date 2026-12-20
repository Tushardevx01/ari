package tech.tushardevx01.ari.presentation.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
import tech.tushardevx01.ari.voice.VoiceController

class AssistantViewModel(
    observeConversationUseCase: ObserveConversationUseCase,
    observePreferencesUseCase: ObservePreferencesUseCase,
    private val sendUserMessageUseCase: SendUserMessageUseCase,
    private val clearConversationUseCase: ClearConversationUseCase,
    private val voiceController: VoiceController,
) : ViewModel() {

    private val inputText = MutableStateFlow("")

    val uiState: StateFlow<AssistantUiState> = combine(
        voiceController.assistantState,
        observeConversationUseCase(),
        inputText,
        observePreferencesUseCase(),
    ) { state, messages, draft, prefs ->
        AssistantUiState(
            assistantState = state,
            messages = messages,
            inputText = draft,
            isMicrophoneActive = voiceController.isMicrophoneActive,
            hapticsEnabled = prefs.voicePreferences.hapticsEnabled,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AssistantUiState(
            assistantState = voiceController.assistantState.value,
            isMicrophoneActive = voiceController.isMicrophoneActive,
        ),
    )

    fun onInputTextChanged(text: String) {
        inputText.value = text
    }

    fun onSendMessage() {
        val textToSend = inputText.value.trim()
        if (textToSend.isEmpty()) return

        inputText.value = ""
        viewModelScope.launch {
            sendUserMessageUseCase(textToSend)
        }
    }

    fun onVoiceButtonTapped() {
        voiceController.onPrimaryButtonTap()
    }

    fun onStateSelected(state: AssistantState) {
        voiceController.setState(state)
    }

    fun onClearConversation() {
        viewModelScope.launch {
            clearConversationUseCase()
            voiceController.reset()
        }
    }
}
