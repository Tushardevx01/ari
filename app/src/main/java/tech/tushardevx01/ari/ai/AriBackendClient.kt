package tech.tushardevx01.ari.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tech.tushardevx01.ari.BuildConfig
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.security.StoredSession
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.FileUploadStatus
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.model.MessageDeliveryState
import tech.tushardevx01.ari.domain.model.StoredFile
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.util.concurrent.TimeUnit

interface AriBackendApi {
    suspend fun checkHealth(baseUrl: String): AriResult<BackendCapabilities>
    suspend fun createSession(baseUrl: String, accessCode: String): AriResult<StoredSession>
    suspend fun logout(baseUrl: String, token: String): AriResult<Unit>
    fun streamChat(
        baseUrl: String,
        token: String,
        request: AiChatRequest,
    ): Flow<AiStreamEvent>
    suspend fun listConversations(baseUrl: String, token: String): AriResult<List<ConversationSummary>>
    suspend fun getConversation(
        baseUrl: String,
        token: String,
        conversationId: String,
    ): AriResult<Pair<ConversationSummary, List<ConversationMessage>>>
    suspend fun deleteConversation(baseUrl: String, token: String, conversationId: String): AriResult<Boolean>
    suspend fun deleteAllConversations(baseUrl: String, token: String): AriResult<Int>

    suspend fun presignUpload(
        baseUrl: String,
        token: String,
        request: PresignUploadRequest,
    ): AriResult<PresignUploadResponse>

    suspend fun completeUpload(
        baseUrl: String,
        token: String,
        fileId: String,
    ): AriResult<StoredFile>

    suspend fun getDownloadUrl(
        baseUrl: String,
        token: String,
        fileId: String,
    ): AriResult<PresignedDownloadResponse>

    suspend fun listFiles(
        baseUrl: String,
        token: String,
        conversationId: String? = null,
    ): AriResult<List<StoredFile>>

    suspend fun deleteFile(
        baseUrl: String,
        token: String,
        fileId: String,
    ): AriResult<Boolean>
}

class OkHttpAriBackendClient(
    private val httpClient: OkHttpClient = defaultClient(),
    private val allowDebugHttp: Boolean = BuildConfig.DEBUG,
    private val allowInsecureStorageUrlForTests: Boolean = false,
    private val onSessionUnauthorized: () -> Unit = {},
) : AriBackendApi {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun checkHealth(baseUrl: String): AriResult<BackendCapabilities> =
        withContext(Dispatchers.IO) {
            val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
                "Enter a valid HTTPS backend URL in Settings.",
            )
            val request = Request.Builder().url("$endpoint/api/health").get().build()
            runCatching {
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext AriResult.Failure("Backend health check failed (HTTP ${response.code}).")
                    }
                    val obj = json.parseToJsonElement(body).jsonObject
                    val providers = obj["providers"]?.jsonObject
                    val storage = obj["storage"]?.jsonObject
                    val defaults = obj["defaults"]?.jsonObject
                    AriResult.Success(
                        BackendCapabilities(
                            status = obj["status"]?.jsonPrimitive?.contentOrNull ?: "unknown",
                            geminiAvailable = providers?.get("gemini")?.jsonPrimitive?.booleanOrNull ?: false,
                            groqAvailable = providers?.get("groq")?.jsonPrimitive?.booleanOrNull ?: false,
                            r2Available = storage?.get("r2")?.jsonPrimitive?.booleanOrNull ?: false,
                            databaseAvailable = obj["database"]?.jsonPrimitive?.booleanOrNull ?: false,
                            authConfigured = obj["authConfigured"]?.jsonPrimitive?.booleanOrNull ?: false,
                            geminiModel = defaults?.get("geminiModel")?.jsonPrimitive?.contentOrNull.orEmpty(),
                            groqModel = defaults?.get("groqModel")?.jsonPrimitive?.contentOrNull.orEmpty(),
                        ),
                    )
                }
            }.getOrElse { err ->
                AriResult.Failure(friendlyNetworkMessage(err), err)
            }
        }

    override suspend fun createSession(baseUrl: String, accessCode: String): AriResult<StoredSession> =
        withContext(Dispatchers.IO) {
            val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
                "Enter a valid HTTPS backend URL first.",
            )
            val payload = buildJsonObject {
                put("accessCode", JsonPrimitive(accessCode))
            }.toString()
            val request = Request.Builder()
                .url("$endpoint/api/auth/session")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            runCatching {
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val message = extractErrorMessage(body)
                            ?: "Authentication failed (HTTP ${response.code})."
                        return@withContext AriResult.Failure(message)
                    }
                    val obj = json.parseToJsonElement(body).jsonObject
                    val token = obj["token"]?.jsonPrimitive?.contentOrNull
                        ?: return@withContext AriResult.Failure("Invalid session response from backend.")
                    val expiresAt = obj["expiresAtEpochSeconds"]?.jsonPrimitive?.longOrNull
                        ?: (System.currentTimeMillis() / 1_000L + 3_600L)
                    AriResult.Success(StoredSession(token = token, expiresAtEpochSeconds = expiresAt))
                }
            }.getOrElse { err ->
                AriResult.Failure(friendlyNetworkMessage(err), err)
            }
        }

    override suspend fun logout(baseUrl: String, token: String): AriResult<Unit> =
        withContext(Dispatchers.IO) {
            val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Success(Unit)
            val request = Request.Builder()
                .url("$endpoint/api/auth/logout")
                .header("Authorization", "Bearer $token")
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            runCatching {
                httpClient.newCall(request).execute().use {
                    AriResult.Success(Unit)
                }
            }.getOrElse {
                // Local sign-out still clears the Keystore token even if offline.
                AriResult.Success(Unit)
            }
        }

    override fun streamChat(
        baseUrl: String,
        token: String,
        request: AiChatRequest,
    ): Flow<AiStreamEvent> = callbackFlow {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp)
        if (endpoint == null) {
            trySend(
                AiStreamEvent.NotConfigured(
                    "No ARI backend URL configured. Set your HTTPS backend URL in Settings.",
                ),
            )
            close()
            return@callbackFlow
        }

        val payload = buildJsonObject {
            request.conversationId?.let { put("conversationId", JsonPrimitive(it)) }
            put("message", JsonPrimitive(request.message))
            put("provider", JsonPrimitive(request.requestedProvider.id))
            put("fallbackEnabled", JsonPrimitive(request.fallbackEnabled))
            if (request.retry) {
                put("retry", JsonPrimitive(true))
            }
        }.toString()

        val httpRequest = Request.Builder()
            .url("$endpoint/api/chat")
            .header("Accept", "text/event-stream")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        val call = httpClient.newCall(httpRequest)
        val cancelHook = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null && !call.isCanceled()) {
                call.cancel()
            }
        }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    val failure = mapHttpFailure(
                        status = response.code,
                        retryAfterHeader = response.header("Retry-After"),
                        body = body,
                    )
                    trySend(AiStreamEvent.Failed(failure))
                    close()
                    return@callbackFlow
                }

                val source = response.body?.source()
                if (source == null) {
                    trySend(
                        AiStreamEvent.Failed(
                            AiFailure(
                                code = AiFailureCode.SERVER,
                                message = "Backend returned an empty response stream.",
                                retryable = true,
                            ),
                        ),
                    )
                    close()
                    return@callbackFlow
                }

                val parser = SseEventParser()
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    val frame = parser.feedLine(line) ?: continue
                    parser.decodeBackendEvent(frame)?.let { event ->
                        trySend(event)
                    }
                }
                parser.flush()?.let { frame ->
                    parser.decodeBackendEvent(frame)?.let { event ->
                        trySend(event)
                    }
                }
            }
        } catch (err: Exception) {
            if (call.isCanceled()) {
                trySend(
                    AiStreamEvent.Failed(
                        AiFailure(
                            code = AiFailureCode.CANCELLED,
                            message = "Response generation stopped.",
                            retryable = true,
                        ),
                    ),
                )
            } else {
                val code = if (err is SocketTimeoutException) {
                    AiFailureCode.TIMEOUT
                } else {
                    AiFailureCode.NETWORK
                }
                trySend(
                    AiStreamEvent.Failed(
                        AiFailure(
                            code = code,
                            message = friendlyNetworkMessage(err),
                            retryable = true,
                        ),
                    ),
                )
            }
        } finally {
            cancelHook?.dispose()
            close()
        }

        awaitClose {
            if (!call.isCanceled()) {
                call.cancel()
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun listConversations(
        baseUrl: String,
        token: String,
    ): AriResult<List<ConversationSummary>> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Backend URL not configured.",
        )
        val request = Request.Builder()
            .url("$endpoint/api/conversations")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    notifyIfUnauthorized(response.code)
                    return@withContext AriResult.Failure(
                        extractErrorMessage(body) ?: "Failed to load conversations (HTTP ${response.code}).",
                    )
                }
                val root = json.parseToJsonElement(body).jsonObject
                val items = root["conversations"]?.jsonArray.orEmpty().mapNotNull { element ->
                    val obj = element.jsonObject
                    ConversationSummary(
                        id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                        title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Conversation",
                        updatedAtIso = obj["updatedAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        messageCount = obj["messageCount"]?.jsonPrimitive?.intOrNull ?: 0,
                        lastMessagePreview = obj["lastMessagePreview"]?.jsonPrimitive?.contentOrNull,
                    )
                }
                AriResult.Success(items)
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    private val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    override suspend fun getConversation(
        baseUrl: String,
        token: String,
        conversationId: String,
    ): AriResult<Pair<ConversationSummary, List<ConversationMessage>>> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Backend URL not configured.",
        )
        if (!uuidRegex.matches(conversationId)) {
            return@withContext AriResult.Failure("Invalid conversation ID.")
        }
        val request = Request.Builder()
            .url("$endpoint/api/conversations/$conversationId")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    notifyIfUnauthorized(response.code)
                    return@withContext AriResult.Failure(
                        extractErrorMessage(body) ?: "Failed to open conversation (HTTP ${response.code}).",
                    )
                }
                val root = json.parseToJsonElement(body).jsonObject
                val convObj = root["conversation"]?.jsonObject
                    ?: return@withContext AriResult.Failure("Invalid conversation response.")
                val messages = root["messages"]?.jsonArray.orEmpty().mapNotNull { element ->
                    val obj = element.jsonObject
                    val role = obj["role"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val author = when (role) {
                        "user" -> MessageAuthor.USER
                        "assistant" -> MessageAuthor.ASSISTANT
                        else -> MessageAuthor.SYSTEM
                    }
                    val status = obj["status"]?.jsonPrimitive?.contentOrNull
                    val deliveryState = when {
                        author == MessageAuthor.SYSTEM -> MessageDeliveryState.NOTICE
                        status == "failed" -> MessageDeliveryState.FAILED
                        else -> MessageDeliveryState.SENT
                    }
                    val createdAt = obj["createdAt"]?.jsonPrimitive?.contentOrNull
                    val epochMillis = createdAt?.let {
                        runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
                    } ?: System.currentTimeMillis()
                    ConversationMessage(
                        id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                        author = author,
                        content = obj["content"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        timestampEpochMillis = epochMillis,
                        deliveryState = deliveryState,
                        providerId = obj["provider"]?.jsonPrimitive?.contentOrNull,
                        model = obj["model"]?.jsonPrimitive?.contentOrNull,
                        errorCode = obj["errorCode"]?.jsonPrimitive?.contentOrNull,
                    )
                }
                val summary = ConversationSummary(
                    id = convObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = convObj["title"]?.jsonPrimitive?.contentOrNull ?: "Conversation",
                    updatedAtIso = convObj["updatedAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    messageCount = messages.size,
                    lastMessagePreview = messages.lastOrNull()?.content?.take(96),
                )
                AriResult.Success(summary to messages)
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    override suspend fun deleteConversation(
        baseUrl: String,
        token: String,
        conversationId: String,
    ): AriResult<Boolean> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Backend URL not configured.",
        )
        if (!uuidRegex.matches(conversationId)) {
            return@withContext AriResult.Failure("Invalid conversation ID.")
        }
        val request = Request.Builder()
            .url("$endpoint/api/conversations/$conversationId")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    notifyIfUnauthorized(response.code)
                    return@withContext AriResult.Failure(
                        extractErrorMessage(body) ?: "Failed to delete conversation (HTTP ${response.code}).",
                    )
                }
                AriResult.Success(true)
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    override suspend fun deleteAllConversations(
        baseUrl: String,
        token: String,
    ): AriResult<Int> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Backend URL not configured.",
        )
        val request = Request.Builder()
            .url("$endpoint/api/conversations")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    notifyIfUnauthorized(response.code)
                    return@withContext AriResult.Failure(
                        extractErrorMessage(body) ?: "Failed to delete cloud history (HTTP ${response.code}).",
                    )
                }
                val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                val deleted = root?.get("deletedCount")?.jsonPrimitive?.intOrNull ?: 0
                AriResult.Success(deleted)
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    override suspend fun presignUpload(
        baseUrl: String,
        token: String,
        request: PresignUploadRequest,
    ): AriResult<PresignUploadResponse> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Enter a valid HTTPS backend URL in Settings.",
        )
        val payload = buildJsonObject {
            put("filename", JsonPrimitive(request.filename))
            put("mimeType", JsonPrimitive(request.mimeType))
            put("sizeBytes", JsonPrimitive(request.sizeBytes))
            request.sha256Base64?.let { put("sha256Base64", JsonPrimitive(it)) }
            request.conversationId?.let { put("conversationId", JsonPrimitive(it)) }
        }.toString()

        val httpRequest = Request.Builder()
            .url("$endpoint/api/files/presign-upload")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        runCatching {
            httpClient.newCall(httpRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext AriResult.Failure(
                        mapFileHttpError(
                            status = response.code,
                            retryAfterHeader = response.header("Retry-After"),
                            body = body,
                            fallbackAction = "Failed to prepare file upload",
                        ),
                    )
                }
                val root = json.parseToJsonElement(body).jsonObject
                val fileObj = root["file"]?.jsonObject
                    ?: return@withContext AriResult.Failure("Missing file metadata in presign response.")
                val uploadObj = root["upload"]?.jsonObject
                    ?: return@withContext AriResult.Failure("Missing upload instructions in presign response.")
                val storedFile = parseStoredFile(fileObj)
                    ?: return@withContext AriResult.Failure("Malformed file metadata in presign response.")
                val rawUrl = uploadObj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val validUrl = normalizePresignedStorageUrl(rawUrl, allowInsecureStorageUrlForTests)
                    ?: return@withContext AriResult.Failure("Backend returned a non-HTTPS upload URL.")
                val headersObj = uploadObj["requiredHeaders"]?.jsonObject
                val requiredHeaders = headersObj?.entries?.mapNotNull { (k, v) ->
                    v.jsonPrimitive.contentOrNull?.let { k to it }
                }?.toMap().orEmpty()

                AriResult.Success(
                    PresignUploadResponse(
                        file = storedFile,
                        upload = PresignedUploadInstruction(
                            url = validUrl,
                            method = uploadObj["method"]?.jsonPrimitive?.contentOrNull ?: "PUT",
                            expiresAtIso = uploadObj["expiresAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            expiresInSeconds = uploadObj["expiresInSeconds"]?.jsonPrimitive?.intOrNull ?: 0,
                            requiredHeaders = requiredHeaders,
                        ),
                    ),
                )
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    override suspend fun completeUpload(
        baseUrl: String,
        token: String,
        fileId: String,
    ): AriResult<StoredFile> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Backend URL not configured.",
        )
        if (!uuidRegex.matches(fileId)) {
            return@withContext AriResult.Failure("Invalid file ID.")
        }
        val httpRequest = Request.Builder()
            .url("$endpoint/api/files/$fileId/complete")
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(jsonMediaType))
            .build()

        runCatching {
            httpClient.newCall(httpRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext AriResult.Failure(
                        mapFileHttpError(
                            status = response.code,
                            retryAfterHeader = response.header("Retry-After"),
                            body = body,
                            fallbackAction = "Failed to verify uploaded file",
                        ),
                    )
                }
                val root = json.parseToJsonElement(body).jsonObject
                val fileObj = root["file"]?.jsonObject
                    ?: return@withContext AriResult.Failure("Missing file metadata in completion response.")
                val file = parseStoredFile(fileObj)
                    ?: return@withContext AriResult.Failure("Malformed file metadata in completion response.")
                AriResult.Success(file)
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    override suspend fun getDownloadUrl(
        baseUrl: String,
        token: String,
        fileId: String,
    ): AriResult<PresignedDownloadResponse> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Backend URL not configured.",
        )
        if (!uuidRegex.matches(fileId)) {
            return@withContext AriResult.Failure("Invalid file ID.")
        }
        val httpRequest = Request.Builder()
            .url("$endpoint/api/files/$fileId/download-url")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        runCatching {
            httpClient.newCall(httpRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext AriResult.Failure(
                        mapFileHttpError(
                            status = response.code,
                            retryAfterHeader = response.header("Retry-After"),
                            body = body,
                            fallbackAction = "Failed to obtain file download URL",
                        ),
                    )
                }
                val obj = json.parseToJsonElement(body).jsonObject
                val rawUrl = obj["downloadUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val validUrl = normalizePresignedStorageUrl(rawUrl, allowInsecureStorageUrlForTests)
                    ?: return@withContext AriResult.Failure("Backend returned a non-HTTPS download URL.")

                AriResult.Success(
                    PresignedDownloadResponse(
                        fileId = obj["fileId"]?.jsonPrimitive?.contentOrNull ?: fileId,
                        filename = obj["filename"]?.jsonPrimitive?.contentOrNull ?: "attachment",
                        mimeType = obj["mimeType"]?.jsonPrimitive?.contentOrNull ?: "application/octet-stream",
                        sizeBytes = obj["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                        downloadUrl = validUrl,
                        expiresAtIso = obj["expiresAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        expiresInSeconds = obj["expiresInSeconds"]?.jsonPrimitive?.intOrNull ?: 0,
                    ),
                )
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    override suspend fun listFiles(
        baseUrl: String,
        token: String,
        conversationId: String?,
    ): AriResult<List<StoredFile>> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Backend URL not configured.",
        )
        val url = if (conversationId != null) {
            if (!uuidRegex.matches(conversationId)) {
                return@withContext AriResult.Failure("Invalid conversation ID.")
            }
            "$endpoint/api/files?conversationId=$conversationId"
        } else {
            "$endpoint/api/files"
        }

        val httpRequest = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        runCatching {
            httpClient.newCall(httpRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext AriResult.Failure(
                        mapFileHttpError(
                            status = response.code,
                            retryAfterHeader = response.header("Retry-After"),
                            body = body,
                            fallbackAction = "Failed to list files",
                        ),
                    )
                }
                val root = json.parseToJsonElement(body).jsonObject
                val items = root["files"]?.jsonArray.orEmpty().mapNotNull { el ->
                    parseStoredFile(el.jsonObject)
                }
                AriResult.Success(items)
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    override suspend fun deleteFile(
        baseUrl: String,
        token: String,
        fileId: String,
    ): AriResult<Boolean> = withContext(Dispatchers.IO) {
        val endpoint = normalizeUrl(baseUrl, allowDebugHttp) ?: return@withContext AriResult.Failure(
            "Backend URL not configured.",
        )
        if (!uuidRegex.matches(fileId)) {
            return@withContext AriResult.Failure("Invalid file ID.")
        }
        val httpRequest = Request.Builder()
            .url("$endpoint/api/files/$fileId")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()

        runCatching {
            httpClient.newCall(httpRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext AriResult.Failure(
                        mapFileHttpError(
                            status = response.code,
                            retryAfterHeader = response.header("Retry-After"),
                            body = body,
                            fallbackAction = "Failed to delete file",
                        ),
                    )
                }
                AriResult.Success(true)
            }
        }.getOrElse { err ->
            AriResult.Failure(friendlyNetworkMessage(err), err)
        }
    }

    private fun parseStoredFile(obj: kotlinx.serialization.json.JsonObject): StoredFile? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val filename = obj["filename"]?.jsonPrimitive?.contentOrNull ?: return null
        val mimeType = obj["mimeType"]?.jsonPrimitive?.contentOrNull ?: return null
        val sizeBytes = obj["sizeBytes"]?.jsonPrimitive?.longOrNull ?: return null
        val status = FileUploadStatus.fromApiValue(obj["status"]?.jsonPrimitive?.contentOrNull)
        return StoredFile(
            id = id,
            conversationId = obj["conversationId"]?.jsonPrimitive?.contentOrNull,
            messageId = obj["messageId"]?.jsonPrimitive?.contentOrNull,
            filename = filename,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            etag = obj["etag"]?.jsonPrimitive?.contentOrNull,
            status = status,
            uploadedAtIso = obj["uploadedAt"]?.jsonPrimitive?.contentOrNull,
            createdAtIso = obj["createdAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    private fun mapFileHttpError(
        status: Int,
        retryAfterHeader: String?,
        body: String,
        fallbackAction: String,
    ): String {
        val baseFailure = mapHttpFailure(status, retryAfterHeader, body)
        val backendMessage = extractErrorMessage(body)
        return when (status) {
            401, 403 -> {
                if (status == 401) onSessionUnauthorized()
                baseFailure.message
            }
            404 -> backendMessage ?: "File or conversation was not found."
            409 -> backendMessage ?: "File is not ready or was already deleted."
            410 -> backendMessage ?: "Upload URL or file has expired."
            413 -> backendMessage ?: "File exceeds maximum allowed upload size."
            415 -> backendMessage ?: "File type is not permitted."
            422 -> backendMessage ?: "Uploaded file failed verification."
            429 -> {
                val waitSec = retryAfterHeader?.trim()?.toLongOrNull()
                if (waitSec != null) {
                    "Too many storage requests. Please retry in $waitSec seconds."
                } else {
                    baseFailure.message
                }
            }
            503 -> backendMessage ?: "Cloudflare R2 file storage is not configured or unavailable."
            else -> backendMessage ?: "$fallbackAction (HTTP $status)."
        }
    }

    private fun mapHttpFailure(
        status: Int,
        retryAfterHeader: String?,
        body: String,
    ): AiFailure {
        val parsedCode = runCatching {
            json.parseToJsonElement(body).jsonObject["error"]
                ?.jsonObject?.get("code")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        val message = extractErrorMessage(body)
        val retryAfterMs = retryAfterHeader?.trim()?.toLongOrNull()?.times(1_000L)

        return when {
            parsedCode == "TOKEN_EXPIRED" || parsedCode == "TOKEN_REVOKED" -> AiFailure(
                code = AiFailureCode.TOKEN_EXPIRED,
                message = message ?: "Session expired. Please sign in again in Settings.",
                retryable = false,
            )
            status == 401 || status == 403 -> AiFailure(
                code = AiFailureCode.UNAUTHORIZED,
                message = message ?: "Authentication required. Sign in with your ARI access code in Settings.",
                retryable = false,
            )
            status == 429 -> AiFailure(
                code = AiFailureCode.RATE_LIMITED,
                message = message ?: "Rate limit reached. Please wait a moment and retry.",
                retryable = true,
                retryAfterMs = retryAfterMs,
            )
            status == 408 || status == 504 -> AiFailure(
                code = AiFailureCode.TIMEOUT,
                message = message ?: "Request timed out. Please retry.",
                retryable = true,
            )
            status >= 500 -> AiFailure(
                code = AiFailureCode.SERVER,
                message = message ?: "ARI backend is temporarily unavailable (HTTP $status).",
                retryable = true,
            )
            else -> AiFailure(
                code = AiFailureCode.INVALID_REQUEST,
                message = message ?: "Request failed (HTTP $status).",
                retryable = false,
            )
        }
    }

    private fun notifyIfUnauthorized(status: Int) {
        if (status == 401) {
            onSessionUnauthorized()
        }
    }

    private fun extractErrorMessage(body: String): String? {
        if (body.isBlank()) return null
        return runCatching {
            json.parseToJsonElement(body).jsonObject["error"]
                ?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }

    private fun friendlyNetworkMessage(err: Throwable): String = when (err) {
        is SocketTimeoutException -> "Connection timed out. Check your network and retry."
        is IOException -> "Unable to reach the ARI backend. Check your connection and backend URL."
        else -> "Network request failed."
    }

    companion object {
        fun normalizeUrl(raw: String, allowDebugHttp: Boolean = BuildConfig.DEBUG): String? {
            val trimmed = raw.trim().removeSuffix("/")
            if (trimmed.isEmpty()) return null
            return when {
                trimmed.startsWith("https://") -> trimmed
                allowDebugHttp && trimmed.startsWith("http://") -> trimmed
                else -> null
            }
        }

        fun normalizePresignedStorageUrl(
            raw: String,
            allowInsecureForTests: Boolean = false,
        ): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return when {
                trimmed.startsWith("https://") -> trimmed
                allowInsecureForTests &&
                    (trimmed.startsWith("http://127.0.0.1") || trimmed.startsWith("http://localhost")) -> trimmed
                else -> null
            }
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
