package tech.tushardevx01.ari.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.model.MessageDeliveryState
import tech.tushardevx01.ari.domain.repository.ConversationRepository

/**
 * Bounded local cache for responsive UI startup.
 * Neon PostgreSQL on the ARI backend remains the persistent source of truth.
 */
interface LocalConversationCache {
    fun loadActiveConversationId(): String?
    fun loadMessages(): List<ConversationMessage>
    fun loadSummaries(): List<ConversationSummary>
    fun saveActive(conversationId: String?, messages: List<ConversationMessage>)
    fun saveSummaries(summaries: List<ConversationSummary>)
    fun clear()
}

class SharedPrefsConversationCache(
    context: Context,
    private val maxMessages: Int = DEFAULT_MAX_MESSAGES,
    private val maxSummaries: Int = DEFAULT_MAX_SUMMARIES,
) : LocalConversationCache {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun loadActiveConversationId(): String? =
        prefs.getString(KEY_ACTIVE_ID, null)?.takeIf { it.isNotBlank() }

    override fun loadMessages(): List<ConversationMessage> {
        val raw = prefs.getString(KEY_MESSAGES_JSON, null) ?: return emptyList()
        return runCatching {
            val array = json.parseToJsonElement(raw).jsonArray
            array.mapNotNull { item ->
                val obj = item.jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val authorName = obj["author"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val author = MessageAuthor.entries.firstOrNull { it.name == authorName }
                    ?: return@mapNotNull null
                val content = obj["content"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val ts = obj["ts"]?.jsonPrimitive?.longOrNull ?: 0L
                val stateName = obj["state"]?.jsonPrimitive?.contentOrNull
                val state = MessageDeliveryState.entries.firstOrNull { it.name == stateName }
                    ?: MessageDeliveryState.LOCAL_ONLY
                ConversationMessage(
                    id = id,
                    author = author,
                    content = content,
                    timestampEpochMillis = ts,
                    deliveryState = state,
                    providerId = obj["providerId"]?.jsonPrimitive?.contentOrNull,
                    model = obj["model"]?.jsonPrimitive?.contentOrNull,
                    errorCode = obj["errorCode"]?.jsonPrimitive?.contentOrNull,
                )
            }
        }.getOrDefault(emptyList())
    }

    override fun loadSummaries(): List<ConversationSummary> {
        val raw = prefs.getString(KEY_SUMMARIES_JSON, null) ?: return emptyList()
        return runCatching {
            json.parseToJsonElement(raw).jsonArray.mapNotNull { item ->
                val obj = item.jsonObject
                ConversationSummary(
                    id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Conversation",
                    updatedAtIso = obj["updatedAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    messageCount = obj["count"]?.jsonPrimitive?.intOrNull ?: 0,
                    lastMessagePreview = obj["preview"]?.jsonPrimitive?.contentOrNull,
                )
            }
        }.getOrDefault(emptyList())
    }

    override fun saveActive(conversationId: String?, messages: List<ConversationMessage>) {
        val bounded = messages.takeLast(maxMessages)
        val encoded: JsonArray = buildJsonArray {
            bounded.forEach { msg ->
                val obj: JsonObject = buildJsonObject {
                    put("id", JsonPrimitive(msg.id))
                    put("author", JsonPrimitive(msg.author.name))
                    put("content", JsonPrimitive(msg.content))
                    put("ts", JsonPrimitive(msg.timestampEpochMillis))
                    put("state", JsonPrimitive(msg.deliveryState.name))
                    msg.providerId?.let { put("providerId", JsonPrimitive(it)) }
                    msg.model?.let { put("model", JsonPrimitive(it)) }
                    msg.errorCode?.let { put("errorCode", JsonPrimitive(it)) }
                }
                add(obj)
            }
        }
        prefs.edit()
            .putString(KEY_ACTIVE_ID, conversationId)
            .putString(KEY_MESSAGES_JSON, encoded.toString())
            .apply()
    }

    override fun saveSummaries(summaries: List<ConversationSummary>) {
        val bounded = summaries.take(maxSummaries)
        val encoded = buildJsonArray {
            bounded.forEach { summary ->
                add(
                    buildJsonObject {
                        put("id", JsonPrimitive(summary.id))
                        put("title", JsonPrimitive(summary.title))
                        put("updatedAt", JsonPrimitive(summary.updatedAtIso))
                        put("count", JsonPrimitive(summary.messageCount))
                        summary.lastMessagePreview?.let { put("preview", JsonPrimitive(it)) }
                    },
                )
            }
        }
        prefs.edit().putString(KEY_SUMMARIES_JSON, encoded.toString()).apply()
    }

    override fun clear() {
        prefs.edit()
            .remove(KEY_ACTIVE_ID)
            .remove(KEY_MESSAGES_JSON)
            .remove(KEY_SUMMARIES_JSON)
            .apply()
    }

    companion object {
        const val DEFAULT_MAX_MESSAGES = 200
        const val DEFAULT_MAX_SUMMARIES = 50
        private const val PREFS_NAME = "ari_conversation_cache"
        private const val KEY_ACTIVE_ID = "active_conversation_id"
        private const val KEY_MESSAGES_JSON = "active_messages_json"
        private const val KEY_SUMMARIES_JSON = "conversation_summaries_json"
    }
}

class InMemoryConversationRepository(
    private val cache: LocalConversationCache? = null,
    private val maxCachedMessages: Int = SharedPrefsConversationCache.DEFAULT_MAX_MESSAGES,
) : ConversationRepository {

    private val _activeConversationId = MutableStateFlow(cache?.loadActiveConversationId())
    override val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _messages = MutableStateFlow(cache?.loadMessages().orEmpty())
    override val messages: StateFlow<List<ConversationMessage>> = _messages.asStateFlow()

    private val _conversations = MutableStateFlow(cache?.loadSummaries().orEmpty())
    override val conversations: StateFlow<List<ConversationSummary>> = _conversations.asStateFlow()

    override suspend fun setActiveConversationId(id: String?) {
        _activeConversationId.value = id
        cache?.saveActive(id, _messages.value)
    }

    override suspend fun replaceActiveConversation(
        id: String?,
        messages: List<ConversationMessage>,
    ) {
        val bounded = messages.takeLast(maxCachedMessages)
        _activeConversationId.value = id
        _messages.value = bounded
        cache?.saveActive(id, bounded)
    }

    override suspend fun addMessage(message: ConversationMessage) {
        _messages.update { current -> (current + message).takeLast(maxCachedMessages) }
        cache?.saveActive(_activeConversationId.value, _messages.value)
    }

    override suspend fun updateMessage(
        id: String,
        transform: (ConversationMessage) -> ConversationMessage,
    ) {
        _messages.update { current ->
            current.map { msg -> if (msg.id == id) transform(msg) else msg }
        }
        cache?.saveActive(_activeConversationId.value, _messages.value)
    }

    override suspend fun removeMessage(id: String) {
        _messages.update { current -> current.filterNot { it.id == id } }
        cache?.saveActive(_activeConversationId.value, _messages.value)
    }

    override suspend fun setConversations(items: List<ConversationSummary>) {
        val bounded = items.take(SharedPrefsConversationCache.DEFAULT_MAX_SUMMARIES)
        _conversations.value = bounded
        cache?.saveSummaries(bounded)
    }

    override suspend fun clear() {
        _activeConversationId.value = null
        _messages.value = emptyList()
        cache?.saveActive(null, emptyList())
    }
}
