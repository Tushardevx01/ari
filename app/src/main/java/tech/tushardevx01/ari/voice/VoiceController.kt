package tech.tushardevx01.ari.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tech.tushardevx01.ari.domain.model.AssistantState

interface VoiceController {
    val assistantState: StateFlow<AssistantState>
    val isMicrophoneActive: Boolean
    val partialTranscript: StateFlow<String?> get() = MutableStateFlow(null)
    val voiceError: StateFlow<String?> get() = MutableStateFlow(null)
    val isSpeechRecognitionAvailable: Boolean get() = false

    fun onPrimaryButtonTap()
    fun setState(state: AssistantState)
    fun reset()

    fun startListening(onTranscriptReady: (String) -> Unit) {
        onPrimaryButtonTap()
    }

    fun stopListening() {
        reset()
    }

    fun speak(text: String, speechRate: Float = 1.0f, speechPitch: Float = 1.0f) {}
    fun stopSpeaking() {}
    fun clearVoiceError() {}
    fun release() {}
}

/**
 * Deterministic preview state controller for unit tests and unconfigured harnesses.
 */
class PreviewVoiceController(
    private val stateMachine: VoiceStateMachine = VoiceStateMachine(),
) : VoiceController {

    private val _assistantState = MutableStateFlow(AssistantState.IDLE)
    override val assistantState: StateFlow<AssistantState> = _assistantState.asStateFlow()

    override val isMicrophoneActive: Boolean
        get() = _assistantState.value == AssistantState.LISTENING

    override fun onPrimaryButtonTap() {
        _assistantState.value = stateMachine.nextPreviewState(_assistantState.value)
    }

    override fun setState(state: AssistantState) {
        _assistantState.value = state
    }

    override fun reset() {
        _assistantState.value = stateMachine.reset()
    }
}
