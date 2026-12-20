package tech.tushardevx01.ari.presentation.assistant

import androidx.compose.runtime.Immutable
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary

@Immutable
data class AssistantUiState(
    val assistantState: AssistantState = AssistantState.IDLE,
    val messages: List<ConversationMessage> = emptyList(),
    val conversations: List<ConversationSummary> = emptyList(),
    val activeConversationId: String? = null,
    val inputText: String = "",
    val isMicrophoneActive: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val selectedProvider: AiProviderOption = AiProviderOption.AUTO,
    val isGenerating: Boolean = false,
    val activeProviderLabel: String? = null,
    val isSignedIn: Boolean = false,
    val isHistoryLoading: Boolean = false,
    val historyError: String? = null,
) {
    val canSendMessage: Boolean get() = inputText.isNotBlank() && !isGenerating
    val hasMessages: Boolean get() = messages.isNotEmpty()
    val statusBadgeLabel: String
        get() = when {
            isGenerating && activeProviderLabel != null -> activeProviderLabel
            selectedProvider == AiProviderOption.NONE -> "Local"
            !isSignedIn -> "Sign in"
            else -> selectedProvider.label.substringBefore(" ")
        }
}
