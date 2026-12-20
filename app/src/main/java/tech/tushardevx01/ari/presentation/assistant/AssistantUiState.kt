package tech.tushardevx01.ari.presentation.assistant

import androidx.compose.runtime.Immutable
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.ConversationMessage

@Immutable
data class AssistantUiState(
    val assistantState: AssistantState = AssistantState.IDLE,
    val messages: List<ConversationMessage> = emptyList(),
    val inputText: String = "",
    val isMicrophoneActive: Boolean = false,
    val hapticsEnabled: Boolean = true,
) {
    val canSendMessage: Boolean get() = inputText.isNotBlank()
    val hasMessages: Boolean get() = messages.isNotEmpty()
}
