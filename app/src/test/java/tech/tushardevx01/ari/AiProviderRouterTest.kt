package tech.tushardevx01.ari

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.tushardevx01.ari.ai.AiChatRequest
import tech.tushardevx01.ari.ai.AiFailure
import tech.tushardevx01.ari.ai.AiFailureCode
import tech.tushardevx01.ari.ai.AiProviderRouter
import tech.tushardevx01.ari.ai.AiStreamEvent
import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.ai.BackendCapabilities
import tech.tushardevx01.ari.ai.GeminiProvider
import tech.tushardevx01.ari.ai.GroqProvider
import tech.tushardevx01.ari.ai.PresignUploadRequest
import tech.tushardevx01.ari.ai.PresignUploadResponse
import tech.tushardevx01.ari.ai.PresignedDownloadResponse
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.security.InMemorySessionStore
import tech.tushardevx01.ari.data.security.StoredSession
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.repository.PreferencesRepository

class AiProviderRouterTest {

    private fun futureSession() = StoredSession(
        token = "valid-session-token",
        expiresAtEpochSeconds = System.currentTimeMillis() / 1_000L + 3_600L,
    )

    @Test
    fun routesToLocalOfflineModeWhenNoneSelected() = runTest {
        val fakeApi = FakeBackendApi()
        val router = AiProviderRouter(
            backendApi = fakeApi,
            geminiProvider = GeminiProvider(fakeApi),
            groqProvider = GroqProvider(fakeApi),
            preferencesRepository = TestPreferencesRepository(
                UserPreferences(selectedProvider = AiProviderOption.NONE),
            ),
            sessionStore = InMemorySessionStore(futureSession()),
        )

        val events = router.streamResponse(
            AiChatRequest(
                conversationId = null,
                message = "Hi",
                requestedProvider = AiProviderOption.NONE,
                fallbackEnabled = true,
            ),
        ).toList()

        assertEquals(1, events.size)
        assertTrue(events[0] is AiStreamEvent.NotConfigured)
        assertEquals(0, fakeApi.streamCallCount)
    }

    @Test
    fun returnsNotConfiguredWhenBackendUrlIsMissing() = runTest {
        val fakeApi = FakeBackendApi()
        val router = AiProviderRouter(
            backendApi = fakeApi,
            geminiProvider = GeminiProvider(fakeApi),
            groqProvider = GroqProvider(fakeApi),
            preferencesRepository = TestPreferencesRepository(
                UserPreferences(selectedProvider = AiProviderOption.AUTO, backendUrl = ""),
            ),
            sessionStore = InMemorySessionStore(futureSession()),
        )

        val events = router.streamResponse(
            AiChatRequest(null, "Hi", AiProviderOption.AUTO, true),
        ).toList()

        assertTrue(events.single() is AiStreamEvent.NotConfigured)
    }

    @Test
    fun returnsUnauthorizedWhenSessionIsMissingOrExpired() = runTest {
        val fakeApi = FakeBackendApi()
        val expiredSession = StoredSession("expired", expiresAtEpochSeconds = 10L)
        val sessionStore = InMemorySessionStore(expiredSession)
        val router = AiProviderRouter(
            backendApi = fakeApi,
            geminiProvider = GeminiProvider(fakeApi),
            groqProvider = GroqProvider(fakeApi),
            preferencesRepository = TestPreferencesRepository(
                UserPreferences(backendUrl = "https://ari.example.com"),
            ),
            sessionStore = sessionStore,
        )

        val events = router.streamResponse(
            AiChatRequest(null, "Hi", AiProviderOption.AUTO, true),
        ).toList()

        val failed = events.single() as AiStreamEvent.Failed
        assertEquals(AiFailureCode.UNAUTHORIZED, failed.failure.code)
        assertNull(sessionStore.sessionFlow.value)
    }

    @Test
    fun clearsSessionOnTokenExpiredStreamEvent() = runTest {
        val fakeApi = FakeBackendApi(
            streamEvents = flowOf(
                AiStreamEvent.Failed(
                    AiFailure(AiFailureCode.TOKEN_EXPIRED, "Expired", retryable = false),
                ),
            ),
        )
        val sessionStore = InMemorySessionStore(futureSession())
        val router = AiProviderRouter(
            backendApi = fakeApi,
            geminiProvider = GeminiProvider(fakeApi),
            groqProvider = GroqProvider(fakeApi),
            preferencesRepository = TestPreferencesRepository(
                UserPreferences(
                    selectedProvider = AiProviderOption.GEMINI,
                    fallbackEnabled = false,
                    backendUrl = "https://ari.example.com",
                ),
            ),
            sessionStore = sessionStore,
        )

        val events = router.streamResponse(
            AiChatRequest(null, "Hi", AiProviderOption.GEMINI, false),
        ).toList()

        assertEquals(AiFailureCode.TOKEN_EXPIRED, (events.single() as AiStreamEvent.Failed).failure.code)
        assertEquals(AiProviderOption.GEMINI, fakeApi.lastRequest?.requestedProvider)
        assertEquals(false, fakeApi.lastRequest?.fallbackEnabled)
        assertNull(sessionStore.sessionFlow.value)
    }

    @Test
    fun rejectsCleartextHttpWhenDebugModeDisabled() {
        assertEquals(
            "https://ari.example.com",
            tech.tushardevx01.ari.ai.OkHttpAriBackendClient.normalizeUrl(
                "https://ari.example.com/",
                allowDebugHttp = false,
            ),
        )
        assertNull(
            tech.tushardevx01.ari.ai.OkHttpAriBackendClient.normalizeUrl(
                "http://10.0.2.2:3001",
                allowDebugHttp = false,
            ),
        )
        assertEquals(
            "http://10.0.2.2:3001",
            tech.tushardevx01.ari.ai.OkHttpAriBackendClient.normalizeUrl(
                "http://10.0.2.2:3001/",
                allowDebugHttp = true,
            ),
        )
    }

    @Test
    fun emitsNetworkFailureIfStreamEndsWithoutTerminalEvent() = runTest {
        val fakeApi = FakeBackendApi(
            streamEvents = flowOf(AiStreamEvent.Delta("partial", "groq", "openai/gpt-oss-120b")),
        )
        val router = AiProviderRouter(
            backendApi = fakeApi,
            geminiProvider = GeminiProvider(fakeApi),
            groqProvider = GroqProvider(fakeApi),
            preferencesRepository = TestPreferencesRepository(
                UserPreferences(
                    selectedProvider = AiProviderOption.GROQ,
                    backendUrl = "https://ari.example.com",
                ),
            ),
            sessionStore = InMemorySessionStore(futureSession()),
        )

        val events = router.streamResponse(
            AiChatRequest(null, "Hi", AiProviderOption.GROQ, true),
        ).toList()

        assertEquals(2, events.size)
        assertTrue(events[0] is AiStreamEvent.Delta)
        assertEquals(AiFailureCode.NETWORK, (events[1] as AiStreamEvent.Failed).failure.code)
    }

    private class FakeBackendApi(
        private val streamEvents: Flow<AiStreamEvent> = flowOf(),
    ) : AriBackendApi {
        var streamCallCount = 0
        var lastRequest: AiChatRequest? = null

        override suspend fun checkHealth(baseUrl: String): AriResult<BackendCapabilities> =
            AriResult.Failure("unused")

        override suspend fun createSession(baseUrl: String, accessCode: String): AriResult<StoredSession> =
            AriResult.Failure("unused")

        override suspend fun logout(baseUrl: String, token: String): AriResult<Unit> =
            AriResult.Success(Unit)

        override fun streamChat(
            baseUrl: String,
            token: String,
            request: AiChatRequest,
        ): Flow<AiStreamEvent> {
            streamCallCount++
            lastRequest = request
            return streamEvents
        }

        override suspend fun listConversations(baseUrl: String, token: String): AriResult<List<ConversationSummary>> =
            AriResult.Success(emptyList())

        override suspend fun getConversation(
            baseUrl: String,
            token: String,
            conversationId: String,
        ): AriResult<Pair<ConversationSummary, List<ConversationMessage>>> =
            AriResult.Failure("unused")

        override suspend fun deleteConversation(baseUrl: String, token: String, conversationId: String): AriResult<Boolean> =
            AriResult.Success(true)

        override suspend fun deleteAllConversations(baseUrl: String, token: String): AriResult<Int> =
            AriResult.Success(0)

        override suspend fun presignUpload(
            baseUrl: String,
            token: String,
            request: PresignUploadRequest,
        ): AriResult<PresignUploadResponse> = AriResult.Failure("unused")

        override suspend fun completeUpload(
            baseUrl: String,
            token: String,
            fileId: String,
        ): AriResult<StoredFile> = AriResult.Failure("unused")

        override suspend fun getDownloadUrl(
            baseUrl: String,
            token: String,
            fileId: String,
        ): AriResult<PresignedDownloadResponse> = AriResult.Failure("unused")

        override suspend fun listFiles(
            baseUrl: String,
            token: String,
            conversationId: String?,
        ): AriResult<List<StoredFile>> = AriResult.Success(emptyList())

        override suspend fun deleteFile(
            baseUrl: String,
            token: String,
            fileId: String,
        ): AriResult<Boolean> = AriResult.Success(true)
    }

    class TestPreferencesRepository(initial: UserPreferences) : PreferencesRepository {
        private val _preferences = MutableStateFlow(initial)
        override val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

        override suspend fun updateThemeMode(mode: ThemeMode) =
            _preferences.update { it.copy(themeMode = mode) }

        override suspend fun updateAccentOption(option: AccentOption) =
            _preferences.update { it.copy(accentOption = option) }

        override suspend fun updateSelectedProvider(provider: AiProviderOption) =
            _preferences.update { it.copy(selectedProvider = provider) }

        override suspend fun updateFallbackEnabled(enabled: Boolean) =
            _preferences.update { it.copy(fallbackEnabled = enabled) }

        override suspend fun updateBackendUrl(url: String) =
            _preferences.update { it.copy(backendUrl = url) }

        override suspend fun updateSpeechRate(rate: Float) =
            _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(speechRate = rate)) }

        override suspend fun updateSpeechPitch(pitch: Float) =
            _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(speechPitch = pitch)) }

        override suspend fun updateSpokenRepliesEnabled(enabled: Boolean) =
            _preferences.update {
                it.copy(voicePreferences = it.voicePreferences.copy(spokenRepliesEnabled = enabled))
            }

        override suspend fun updateHapticsEnabled(enabled: Boolean) =
            _preferences.update {
                it.copy(voicePreferences = it.voicePreferences.copy(hapticsEnabled = enabled))
            }
    }
}
