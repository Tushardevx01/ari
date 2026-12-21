package tech.tushardevx01.ari

import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.tushardevx01.ari.ai.AiChatRequest
import tech.tushardevx01.ari.ai.AiEngine
import tech.tushardevx01.ari.ai.AiFailureCode
import tech.tushardevx01.ari.ai.AiStreamEvent
import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.ai.BackendCapabilities
import tech.tushardevx01.ari.ai.PresignUploadRequest
import tech.tushardevx01.ari.ai.PresignUploadResponse
import tech.tushardevx01.ari.ai.PresignedDownloadResponse
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.data.security.InMemorySessionStore
import tech.tushardevx01.ari.data.security.StoredSession
import tech.tushardevx01.ari.device.DeviceInfoProvider
import tech.tushardevx01.ari.device.DeviceMetadata
import tech.tushardevx01.ari.device.StaticConnectivityMonitor
import tech.tushardevx01.ari.domain.local.LocalCommandEngine
import tech.tushardevx01.ari.domain.local.LocalCommandResult
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.model.MessageDeliveryState
import tech.tushardevx01.ari.domain.model.PermissionState
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.model.VoicePreferences
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendMessageStatus
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.permissions.AriPermissionInspector
import tech.tushardevx01.ari.presentation.assistant.AssistantViewModel
import tech.tushardevx01.ari.voice.SpeechErrorMapper
import tech.tushardevx01.ari.voice.VoiceController
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineAndVoiceTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val fakeDeviceProvider = object : DeviceInfoProvider {
        override fun getMetadata(): DeviceMetadata = DeviceMetadata(
            appName = "ARI",
            versionName = "0.1.0",
            versionCode = 1,
            packageName = "tech.tushardevx01.ari",
            androidVersion = "17",
            apiLevel = 37,
            deviceModel = "Google Pixel",
        )
    }

    @Test
    fun localCommandEngineHandlesDeterministicOfflineCommandsWithoutHijackingNormalPrompts() {
        val fixedMillis = Instant.parse("2026-12-21T14:30:45Z").toEpochMilli()
        val engine = LocalCommandEngine(
            clock = Clock { fixedMillis },
            deviceInfoProvider = fakeDeviceProvider,
            zoneId = ZoneOffset.UTC,
        )
        val prefs = UserPreferences(
            selectedProvider = AiProviderOption.AUTO,
            backendUrl = "https://ari.example.com",
        )

        val timeResult = engine.evaluate("/time", prefs, isOnline = false, isSignedIn = false)
        assertTrue(timeResult is LocalCommandResult.Handled)
        assertTrue((timeResult as LocalCommandResult.Handled).responseText.contains("14:30:45"))

        val dateResult = engine.evaluate("What date is it?", prefs, isOnline = false, isSignedIn = true)
        assertTrue(dateResult is LocalCommandResult.Handled)
        assertTrue((dateResult as LocalCommandResult.Handled).responseText.contains("December 21, 2026"))

        val statusResult = engine.evaluate("/status", prefs, isOnline = false, isSignedIn = true)
        assertTrue(statusResult is LocalCommandResult.Handled)
        assertTrue((statusResult as LocalCommandResult.Handled).responseText.contains("Offline"))
        assertTrue(statusResult.responseText.contains("Signed in"))

        val deviceResult = engine.evaluate("/device", prefs, isOnline = true, isSignedIn = false)
        assertTrue(deviceResult is LocalCommandResult.Handled)
        assertTrue((deviceResult as LocalCommandResult.Handled).responseText.contains("Google Pixel"))

        val helpResult = engine.evaluate("/help", prefs, isOnline = false, isSignedIn = false)
        assertTrue(helpResult is LocalCommandResult.Handled)
        assertTrue((helpResult as LocalCommandResult.Handled).responseText.contains("/time"))

        val clearResult = engine.evaluate("/clear", prefs, isOnline = false, isSignedIn = false)
        assertTrue((clearResult as LocalCommandResult.Handled).clearConversation)

        val normalPrompt = engine.evaluate("Explain quantum entanglement", prefs, isOnline = true, isSignedIn = true)
        assertEquals(LocalCommandResult.NotACommand, normalPrompt)
    }

    @Test
    fun offlineModeExecutesLocalCommandsAndGuidesAiRequestsSafelyUntilReconnected() = runTest {
        val convRepo = InMemoryConversationRepository()
        val prefsRepo = AiProviderRouterTest.TestPreferencesRepository(
            UserPreferences(selectedProvider = AiProviderOption.AUTO),
        )
        val connectivity = StaticConnectivityMonitor(initialOnline = false)
        var remoteCalls = 0
        val countingEngine = object : AiEngine {
            override val providerId: String = "gemini"
            override fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent> = flow {
                remoteCalls++
                emit(AiStreamEvent.Delta("Online reply", providerId = "gemini", model = "gemini-3-flash-preview"))
                emit(AiStreamEvent.Completed(messageId = "m1", conversationId = "c1", providerId = "gemini", model = "gemini-3-flash-preview", latencyMs = 15L))
            }
        }
        val fixedClock = Clock { 10_000L }
        val useCase = SendUserMessageUseCase(
            conversationRepository = convRepo,
            preferencesRepository = prefsRepo,
            aiEngine = countingEngine,
            clock = fixedClock,
            localCommandEngine = LocalCommandEngine(fixedClock, fakeDeviceProvider, ZoneOffset.UTC),
            connectivityMonitor = connectivity,
            hasValidSession = { true },
        )

        // 1. Local command works cleanly offline with zero remote AI calls
        val localStatuses = useCase("/time").toList()
        assertEquals(SendMessageStatus.Completed, localStatuses.last())
        assertEquals(0, remoteCalls)
        assertEquals("local", convRepo.messages.value.last().providerId)
        assertEquals(MessageDeliveryState.LOCAL_ONLY, convRepo.messages.value.last().deliveryState)

        // 2. Conversational AI prompt offline emits clean NETWORK failure with retry prompt
        val offlineStatuses = useCase("Summarize today's news").toList()
        assertTrue(offlineStatuses.last() is SendMessageStatus.Failed)
        val failedStatus = offlineStatuses.last() as SendMessageStatus.Failed
        assertEquals(AiFailureCode.NETWORK, failedStatus.code)
        assertEquals(0, remoteCalls)
        assertEquals("Summarize today's news", convRepo.messages.value.last().retryPrompt)

        // 3. Reconnecting allows remote AI request to succeed
        connectivity.setOnline(true)
        val onlineStatuses = useCase("Hello online ARI").toList()
        assertEquals(SendMessageStatus.Completed, onlineStatuses.last())
        assertEquals(1, remoteCalls)
        assertEquals("Online reply", convRepo.messages.value.last().content)
    }

    @Test
    fun voiceControllerSttTranscriptTtsSpokenRepliesAndPermissionStatesWorkTogether() = runTest {
        val convRepo = InMemoryConversationRepository()
        val prefsRepo = AiProviderRouterTest.TestPreferencesRepository(
            UserPreferences(
                selectedProvider = AiProviderOption.AUTO,
                voicePreferences = VoicePreferences(
                    speechRate = 1.15f,
                    speechPitch = 0.95f,
                    spokenRepliesEnabled = true,
                ),
            ),
        )
        val sessionStore = InMemorySessionStore()
        val connectivity = StaticConnectivityMonitor(initialOnline = false)
        val fakeVoice = FakeVoiceController()
        val clock = Clock { 10_000L }

        val viewModel = AssistantViewModel(
            observeConversationUseCase = ObserveConversationUseCase(convRepo),
            observePreferencesUseCase = ObservePreferencesUseCase(prefsRepo),
            conversationRepository = convRepo,
            sendUserMessageUseCase = SendUserMessageUseCase(
                conversationRepository = convRepo,
                preferencesRepository = prefsRepo,
                aiEngine = object : AiEngine {
                    override val providerId: String = "none"
                    override fun streamResponse(request: AiChatRequest): Flow<AiStreamEvent> = flow {}
                },
                clock = clock,
                localCommandEngine = LocalCommandEngine(clock, fakeDeviceProvider, ZoneOffset.UTC),
                connectivityMonitor = connectivity,
                hasValidSession = { false },
            ),
            clearConversationUseCase = ClearConversationUseCase(convRepo),
            syncCloudConversationsUseCase = SyncCloudConversationsUseCase(
                backendApi = StubBackendApi(),
                conversationRepository = convRepo,
                preferencesRepository = prefsRepo,
                sessionStore = sessionStore,
            ),
            sessionStore = sessionStore,
            voiceController = fakeVoice,
            connectivityMonitor = connectivity,
        )

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isOnline)
        assertEquals("Offline", viewModel.uiState.value.statusBadgeLabel)

        // Trigger explicit STT listening -> deliver transcript -> local /time executes -> TTS speaks reply
        viewModel.onStartVoiceInput(autoSend = true)
        advanceUntilIdle()
        assertEquals(AssistantState.LISTENING, viewModel.uiState.value.assistantState)

        fakeVoice.deliverTranscript("/time")
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.messages.size)
        assertEquals(1, fakeVoice.spokenRequests.size)
        assertEquals(1.15f, fakeVoice.spokenRequests.first().second, 0.001f)
        assertEquals(0.95f, fakeVoice.spokenRequests.first().third, 0.001f)

        // Stop speaking resets state
        viewModel.onStopVoiceSpeaking()
        advanceUntilIdle()
        assertEquals(AssistantState.IDLE, viewModel.uiState.value.assistantState)
        assertTrue(fakeVoice.stopSpeakingCalled)

        // Permanent permission denial exposes clear message & flag, dismissible cleanly
        viewModel.onVoicePermissionDenied(permanentlyDenied = true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isVoicePermissionPermanentlyDenied)
        assertTrue(viewModel.uiState.value.voiceErrorMessage?.contains("App Settings") == true)

        viewModel.onDismissVoiceError()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.voiceErrorMessage)
        assertFalse(viewModel.uiState.value.isVoicePermissionPermanentlyDenied)

        collectJob.cancel()
    }

    @Test
    fun speechErrorMapperFormatsSpeechErrorsAndMarkdownForTtsSafely() {
        assertTrue(
            SpeechErrorMapper.toUserMessage(SpeechRecognizer.ERROR_NO_MATCH)
                .contains("No clear speech"),
        )
        assertTrue(
            SpeechErrorMapper.toUserMessage(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                .contains("Microphone permission"),
        )
        assertEquals(
            "Title Hello world code",
            SpeechErrorMapper.normalizeSpokenText("## Title **Hello** world `code`"),
        )

        val entries = AriPermissionInspector(null).inspectDeclaredPermissions()
        val mic = entries.first { it.title.contains("Microphone") }
        assertEquals(PermissionState.NOT_REQUESTED, mic.state)
        assertTrue(mic.description.contains("wake-word", ignoreCase = true))
    }

    private class FakeVoiceController : VoiceController {
        private val _state = MutableStateFlow(AssistantState.IDLE)
        override val assistantState: StateFlow<AssistantState> = _state.asStateFlow()
        override val isMicrophoneActive: Boolean get() = _state.value == AssistantState.LISTENING
        private val _partial = MutableStateFlow<String?>(null)
        override val partialTranscript: StateFlow<String?> = _partial.asStateFlow()
        private val _error = MutableStateFlow<String?>(null)
        override val voiceError: StateFlow<String?> = _error.asStateFlow()
        override val isSpeechRecognitionAvailable: Boolean = true

        private var listenerCallback: ((String) -> Unit)? = null
        val spokenRequests = mutableListOf<Triple<String, Float, Float>>()
        var stopSpeakingCalled = false

        override fun onPrimaryButtonTap() = Unit
        override fun setState(state: AssistantState) {
            _state.value = state
        }
        override fun reset() {
            _state.value = AssistantState.IDLE
        }

        override fun startListening(onTranscriptReady: (String) -> Unit) {
            listenerCallback = onTranscriptReady
            _state.value = AssistantState.LISTENING
        }

        fun deliverTranscript(text: String) {
            _state.value = AssistantState.IDLE
            listenerCallback?.invoke(text)
        }

        override fun stopListening() {
            if (_state.value == AssistantState.LISTENING) {
                _state.value = AssistantState.IDLE
            }
        }

        override fun speak(text: String, speechRate: Float, speechPitch: Float) {
            spokenRequests += Triple(text, speechRate, speechPitch)
            _state.value = AssistantState.SPEAKING
        }

        override fun stopSpeaking() {
            stopSpeakingCalled = true
            if (_state.value == AssistantState.SPEAKING) {
                _state.value = AssistantState.IDLE
            }
        }

        override fun clearVoiceError() {
            _error.value = null
        }
    }

    private class StubBackendApi : AriBackendApi {
        override suspend fun checkHealth(baseUrl: String): AriResult<BackendCapabilities> =
            AriResult.Failure("unused")
        override suspend fun createSession(baseUrl: String, accessCode: String): AriResult<StoredSession> =
            AriResult.Failure("unused")
        override suspend fun logout(baseUrl: String, token: String): AriResult<Unit> =
            AriResult.Success(Unit)
        override fun streamChat(baseUrl: String, token: String, request: AiChatRequest): Flow<AiStreamEvent> =
            flow {}
        override suspend fun listConversations(baseUrl: String, token: String): AriResult<List<ConversationSummary>> =
            AriResult.Success(emptyList())
        override suspend fun getConversation(baseUrl: String, token: String, conversationId: String): AriResult<Pair<ConversationSummary, List<ConversationMessage>>> =
            AriResult.Failure("unused")
        override suspend fun deleteConversation(baseUrl: String, token: String, conversationId: String): AriResult<Boolean> =
            AriResult.Success(true)
        override suspend fun deleteAllConversations(baseUrl: String, token: String): AriResult<Int> =
            AriResult.Success(0)
        override suspend fun presignUpload(baseUrl: String, token: String, request: PresignUploadRequest): AriResult<PresignUploadResponse> =
            AriResult.Failure("unused")
        override suspend fun completeUpload(baseUrl: String, token: String, fileId: String): AriResult<StoredFile> =
            AriResult.Failure("unused")
        override suspend fun getDownloadUrl(baseUrl: String, token: String, fileId: String): AriResult<PresignedDownloadResponse> =
            AriResult.Failure("unused")
        override suspend fun listFiles(baseUrl: String, token: String, conversationId: String?): AriResult<List<StoredFile>> =
            AriResult.Success(emptyList())
        override suspend fun deleteFile(baseUrl: String, token: String, fileId: String): AriResult<Boolean> =
            AriResult.Success(true)
    }
}
