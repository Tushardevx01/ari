package tech.tushardevx01.ari

import org.junit.Assert.assertEquals
import org.junit.Test
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.voice.VoiceStateMachine

class VoiceStateMachineTest {

    private val machine = VoiceStateMachine()

    @Test
    fun cyclesThroughAllAssistantStatesAndWrapsToIdle() {
        var state = AssistantState.IDLE
        state = machine.nextPreviewState(state)
        assertEquals(AssistantState.LISTENING, state)

        state = machine.nextPreviewState(state)
        assertEquals(AssistantState.THINKING, state)

        state = machine.nextPreviewState(state)
        assertEquals(AssistantState.SPEAKING, state)

        state = machine.nextPreviewState(state)
        assertEquals(AssistantState.IDLE, state)
    }

    @Test
    fun resetReturnsIdle() {
        assertEquals(AssistantState.IDLE, machine.reset())
    }
}
