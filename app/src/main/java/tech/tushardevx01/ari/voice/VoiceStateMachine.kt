package tech.tushardevx01.ari.voice

import tech.tushardevx01.ari.domain.model.AssistantState

/**
 * Pure state machine governing ARI's assistant interaction states.
 * In Phase 2, transitions drive the UI state preview without microphone capture.
 */
class VoiceStateMachine {
    fun nextPreviewState(current: AssistantState): AssistantState = when (current) {
        AssistantState.IDLE -> AssistantState.LISTENING
        AssistantState.LISTENING -> AssistantState.THINKING
        AssistantState.THINKING -> AssistantState.SPEAKING
        AssistantState.SPEAKING -> AssistantState.IDLE
    }

    fun reset(): AssistantState = AssistantState.IDLE
}
