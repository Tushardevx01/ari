package tech.tushardevx01.ari

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.tushardevx01.ari.ai.UnconfiguredAiEngine
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.repository.PreferencesRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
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
    fun sendMessageUpdatesStateAndClearsDraft() = runTest {
        val conversationRepository = InMemoryConversationRepository()
        val preferencesRepository = FakePreferencesRepository()
        val viewModel = AssistantViewModel(
            observeConversationUseCase = ObserveConversationUseCase(conversationRepository),
            observePreferencesUseCase = ObservePreferencesUseCase(preferencesRepository),
            sendUserMessageUseCase = SendUserMessageUseCase(
                conversationRepository = conversationRepository,
                aiEngine = UnconfiguredAiEngine(),
                clock = Clock { 5_000L },
            ),
            clearConversationUseCase = ClearConversationUseCase(conversationRepository),
            voiceController = PreviewVoiceController(),
        )

        val collectJob = launch { viewModel.uiState.collect {} }

        viewModel.onInputTextChanged("Check status")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.canSendMessage)

        viewModel.onSendMessage()
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.value.inputText)
        assertEquals(2, viewModel.uiState.value.messages.size)
        assertEquals("Check status", viewModel.uiState.value.messages.first().content)

        viewModel.onVoiceButtonTapped()
        advanceUntilIdle()
        assertEquals(AssistantState.LISTENING, viewModel.uiState.value.assistantState)

        viewModel.onClearConversation()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.messages.isEmpty())
        assertEquals(AssistantState.IDLE, viewModel.uiState.value.assistantState)

        collectJob.cancel()
    }

    private class FakePreferencesRepository : PreferencesRepository {
        private val _preferences = MutableStateFlow(UserPreferences())
        override val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

        override suspend fun updateThemeMode(mode: ThemeMode) {
            _preferences.update { it.copy(themeMode = mode) }
        }

        override suspend fun updateAccentOption(option: AccentOption) {
            _preferences.update { it.copy(accentOption = option) }
        }

        override suspend fun updateSelectedProvider(provider: AiProviderOption) {
            _preferences.update { it.copy(selectedProvider = provider) }
        }

        override suspend fun updateSpeechRate(rate: Float) {
            _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(speechRate = rate)) }
        }

        override suspend fun updateSpeechPitch(pitch: Float) {
            _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(speechPitch = pitch)) }
        }

        override suspend fun updateSpokenRepliesEnabled(enabled: Boolean) {
            _preferences.update {
                it.copy(voicePreferences = it.voicePreferences.copy(spokenRepliesEnabled = enabled))
            }
        }

        override suspend fun updateHapticsEnabled(enabled: Boolean) {
            _preferences.update {
                it.copy(voicePreferences = it.voicePreferences.copy(hapticsEnabled = enabled))
            }
        }
    }
}
