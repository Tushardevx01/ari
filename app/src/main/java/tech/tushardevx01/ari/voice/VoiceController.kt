package tech.tushardevx01.ari.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tech.tushardevx01.ari.domain.model.AssistantState

interface VoiceController {
    val assistantState: StateFlow<AssistantState>
    val isMicrophoneActive: Boolean
    fun onPrimaryButtonTap()
    fun setState(state: AssistantState)
    fun reset()
}

/**
 * Phase 2 preview controller: exercises the visual states cleanly
 * without requesting RECORD_AUDIO or simulating fake voice transcriptions.
 */
class PreviewVoiceController(
    private val stateMachine: VoiceStateMachine = VoiceStateMachine(),
) : VoiceController {
    private val _assistantState = MutableStateFlow(AssistantState.IDLE)
    override val assistantState: StateFlow<AssistantState> = _assistantState.asStateFlow()

    override val isMicrophoneActive: Boolean = false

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
