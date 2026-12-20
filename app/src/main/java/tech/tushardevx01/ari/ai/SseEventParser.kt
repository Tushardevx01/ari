package tech.tushardevx01.ari.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class RawSseFrame(
    val event: String?,
    val data: String,
)

/**
 * Pure incremental SSE line parser and backend event decoder.
 */
class SseEventParser {
    private val json = Json { ignoreUnknownKeys = true }
    private var currentEvent: String? = null
    private val dataLines = mutableListOf<String>()

    fun feedLine(rawLine: String): RawSseFrame? {
        val line = rawLine.removeSuffix("\r")
        return when {
            line.isEmpty() -> {
                if (dataLines.isEmpty()) {
                    currentEvent = null
                    null
                } else {
                    val frame = RawSseFrame(
                        event = currentEvent,
                        data = dataLines.joinToString("\n"),
                    )
                    currentEvent = null
                    dataLines.clear()
                    frame
                }
            }
            line.startsWith(":") -> null
            line.startsWith("event:") -> {
                currentEvent = line.removePrefix("event:").trim()
                null
            }
            line.startsWith("data:") -> {
                dataLines.add(line.removePrefix("data:").trimStart())
                null
            }
            else -> null
        }
    }

    fun flush(): RawSseFrame? {
        if (dataLines.isEmpty()) return null
        val frame = RawSseFrame(event = currentEvent, data = dataLines.joinToString("\n"))
        currentEvent = null
        dataLines.clear()
        return frame
    }

    fun decodeBackendEvent(frame: RawSseFrame): AiStreamEvent? {
        return runCatching {
            val obj = json.parseToJsonElement(frame.data).jsonObject
            when (frame.event) {
                "meta" -> AiStreamEvent.Started(
                    conversationId = obj["conversationId"]?.jsonPrimitive?.contentOrNull,
                    userMessageId = obj["userMessageId"]?.jsonPrimitive?.contentOrNull,
                    requestedProvider = obj["requestedProvider"]?.jsonPrimitive?.contentOrNull ?: "auto",
                )

                "fallback" -> AiStreamEvent.Fallback(
                    fromProvider = obj["fromProvider"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    toProvider = obj["toProvider"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    reason = obj["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    message = obj["message"]?.jsonPrimitive?.contentOrNull
                        ?: "Switched AI provider.",
                )

                "delta" -> {
                    val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (text.isEmpty()) null
                    else AiStreamEvent.Delta(
                        text = text,
                        providerId = obj["provider"]?.jsonPrimitive?.contentOrNull,
                        model = obj["model"]?.jsonPrimitive?.contentOrNull,
                    )
                }

                "done" -> AiStreamEvent.Completed(
                    conversationId = obj["conversationId"]?.jsonPrimitive?.contentOrNull,
                    messageId = obj["messageId"]?.jsonPrimitive?.contentOrNull,
                    providerId = obj["provider"]?.jsonPrimitive?.contentOrNull,
                    model = obj["model"]?.jsonPrimitive?.contentOrNull,
                    latencyMs = obj["latencyMs"]?.jsonPrimitive?.longOrNull,
                )

                "error" -> {
                    val codeRaw = obj["code"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val code = when (codeRaw) {
                        "RATE_LIMITED" -> AiFailureCode.RATE_LIMITED
                        "TIMEOUT" -> AiFailureCode.TIMEOUT
                        "AUTH", "UNAUTHORIZED" -> AiFailureCode.UNAUTHORIZED
                        "TOKEN_EXPIRED", "TOKEN_REVOKED" -> AiFailureCode.TOKEN_EXPIRED
                        "UPSTREAM_UNAVAILABLE" -> AiFailureCode.SERVER
                        "NETWORK" -> AiFailureCode.NETWORK
                        "INVALID_REQUEST" -> AiFailureCode.INVALID_REQUEST
                        "NOT_CONFIGURED" -> AiFailureCode.NOT_CONFIGURED
                        "CANCELLED" -> AiFailureCode.CANCELLED
                        else -> AiFailureCode.UNKNOWN
                    }
                    AiStreamEvent.Failed(
                        failure = AiFailure(
                            code = code,
                            message = obj["message"]?.jsonPrimitive?.contentOrNull
                                ?: "Failed to generate a response.",
                            providerId = obj["provider"]?.jsonPrimitive?.contentOrNull,
                            retryable = obj["retryable"]?.jsonPrimitive?.booleanOrNull ?: false,
                            retryAfterMs = obj["retryAfterMs"]?.jsonPrimitive?.longOrNull,
                        ),
                        conversationId = obj["conversationId"]?.jsonPrimitive?.contentOrNull,
                        messageId = obj["messageId"]?.jsonPrimitive?.contentOrNull,
                    )
                }

                else -> null
            }
        }.getOrNull()
    }
}
