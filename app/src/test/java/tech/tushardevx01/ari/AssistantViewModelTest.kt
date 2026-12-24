package tech.tushardevx01.ari

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.ai.AiStreamEvent
import tech.tushardevx01.ari.ai.BackendCapabilities
import tech.tushardevx01.ari.ai.PresignUploadRequest
import tech.tushardevx01.ari.ai.PresignUploadResponse
import tech.tushardevx01.ari.ai.PresignedDownloadResponse
import tech.tushardevx01.ari.ai.UnconfiguredAiEngine
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.data.security.InMemorySessionStore
import tech.tushardevx01.ari.data.security.StoredSession
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.presentation.assistant.AssistantViewModel
import tech.tushardevx01.ari.voice.PreviewVoiceController

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun sendMessageUpdatesStateClearsDraftAndSupportsLocalClear() = runTest {
        val conversationRepository = InMemoryConversationRepository()
        val preferencesRepository = AiProviderRouterTest.TestPreferencesRepository(
            UserPreferences(selectedProvider = AiProviderOption.NONE),
        )
        val sessionStore = InMemorySessionStore()
        val noOpApi = NoOpBackendApi()

        val viewModel = AssistantViewModel(
            observeConversationUseCase = ObserveConversationUseCase(conversationRepository),
            observePreferencesUseCase = ObservePreferencesUseCase(preferencesRepository),
            conversationRepository = conversationRepository,
            sendUserMessageUseCase = SendUserMessageUseCase(
                conversationRepository = conversationRepository,
                preferencesRepository = preferencesRepository,
                aiEngine = UnconfiguredAiEngine(),
                clock = Clock { 5_000L },
            ),
            clearConversationUseCase = ClearConversationUseCase(conversationRepository),
            syncCloudConversationsUseCase = SyncCloudConversationsUseCase(
                backendApi = noOpApi,
                conversationRepository = conversationRepository,
                preferencesRepository = preferencesRepository,
                sessionStore = sessionStore,
            ),
            sessionStore = sessionStore,
            voiceController = PreviewVoiceController(),
        )

        val collectJob = launch { viewModel.uiState.collect {} }

        viewModel.onInputTextChanged("Check status")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.canSendMessage)

        viewModel.onSendMessage()
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.value.inputText)
        assertFalse(viewModel.uiState.value.isGenerating)
        assertEquals(2, viewModel.uiState.value.messages.size)
        assertEquals("Check status", viewModel.uiState.value.messages.first().content)

        viewModel.onVoiceButtonTapped()
        advanceUntilIdle()
        assertEquals(AssistantState.LISTENING, viewModel.uiState.value.assistantState)

        viewModel.onClearLocalSession()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.messages.isEmpty())
        assertEquals(AssistantState.IDLE, viewModel.uiState.value.assistantState)

        collectJob.cancel()
    }

    private class NoOpBackendApi : AriBackendApi {
        override suspend fun checkHealth(baseUrl: String): AriResult<BackendCapabilities> =
            AriResult.Failure("unused")

        override suspend fun createSession(baseUrl: String, accessCode: String): AriResult<StoredSession> =
            AriResult.Failure("unused")

        override suspend fun logout(baseUrl: String, token: String): AriResult<Unit> =
            AriResult.Success(Unit)

        override fun streamChat(
            baseUrl: String,
            token: String,
            request: tech.tushardevx01.ari.ai.AiChatRequest,
        ): Flow<AiStreamEvent> = flowOf()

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
}
