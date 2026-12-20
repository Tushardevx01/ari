package tech.tushardevx01.ari.domain.model

enum class AssistantState(val displayLabel: String, val statusDetail: String) {
    IDLE(
        displayLabel = "Standby",
        statusDetail = "Ready for input · Voice capture not enabled yet",
    ),
    LISTENING(
        displayLabel = "Listening",
        statusDetail = "State preview · Microphone permission not requested",
    ),
    THINKING(
        displayLabel = "Thinking",
        statusDetail = "State preview · No AI provider configured",
    ),
    SPEAKING(
        displayLabel = "Speaking",
        statusDetail = "State preview · Audio output not connected",
    ),
}
