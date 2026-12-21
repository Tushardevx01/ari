package tech.tushardevx01.ari.domain.model

enum class AssistantState(val displayLabel: String, val statusDetail: String) {
    IDLE(
        displayLabel = "Standby",
        statusDetail = "Ready for input · Tap mic to speak",
    ),
    LISTENING(
        displayLabel = "Listening",
        statusDetail = "Listening for voice input…",
    ),
    THINKING(
        displayLabel = "Thinking",
        statusDetail = "Generating response…",
    ),
    SPEAKING(
        displayLabel = "Speaking",
        statusDetail = "Reading reply aloud",
    ),
}
