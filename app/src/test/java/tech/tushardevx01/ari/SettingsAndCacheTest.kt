package tech.tushardevx01.ari

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.tushardevx01.ari.ai.AiChatRequest
import tech.tushardevx01.ari.ai.AiStreamEvent
import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.ai.BackendCapabilities
import tech.tushardevx01.ari.ai.BackendUrlValidator
import tech.tushardevx01.ari.ai.PresignUploadRequest
import tech.tushardevx01.ari.ai.PresignUploadResponse
import tech.tushardevx01.ari.ai.PresignedDownloadResponse
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.data.remote.AndroidAttachmentFileGateway
import tech.tushardevx01.ari.data.security.InMemorySessionStore
import tech.tushardevx01.ari.data.security.StoredSession
import tech.tushardevx01.ari.device.DeviceInfoProvider
import tech.tushardevx01.ari.device.DeviceMetadata
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.repository.PreferencesRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.domain.usecase.UpdatePreferencesUseCase
import tech.tushardevx01.ari.permissions.AriPermissionInspector
import tech.tushardevx01.ari.presentation.settings.SettingsViewModel
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsAndCacheTest {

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
    fun backendUrlValidatorEnforcesHttpsAndRejectsHttpOrMalformedUrls() {
        assertEquals(
            "https://ari-backend-fawn.vercel.app",
            BackendUrlValidator.validateHttps("  https://ari-backend-fawn.vercel.app/  "),
        )
        assertEquals(
            "https://custom.ari.dev:8443/api-v2",
            BackendUrlValidator.validateHttps("HTTPS://CUSTOM.ARI.DEV:8443/api-v2/"),
        )

        assertNull(BackendUrlValidator.validateHttps(""))
        assertNull(BackendUrlValidator.validateHttps("   \t\n "))
        assertNull(BackendUrlValidator.validateHttps("http://10.0.2.2:3001"))
        assertNull(BackendUrlValidator.validateHttps("http://ari-backend-fawn.vercel.app"))
        assertNull(BackendUrlValidator.validateHttps("ari-backend-fawn.vercel.app"))
        assertNull(BackendUrlValidator.validateHttps("ftp://ari.example.com"))
        assertNull(BackendUrlValidator.validateHttps("https://"))
        assertNull(BackendUrlValidator.validateHttps("https://singlelabel"))
        assertNull(BackendUrlValidator.validateHttps("https://user:pass@ari.example.com"))
        assertNull(BackendUrlValidator.validateHttps("https://ari.example.com?q=1"))
        assertNull(BackendUrlValidator.validateHttps("https://ari.example.com#frag"))
    }

    @Test
    fun settingsBackendUrlResetRestoresDefaultPreservesHttpsAndRejectsInvalidUrls() = runTest {
        val defaultUrl = "https://ari-backend-fawn.vercel.app"
        val prefsRepo = DefaultRestoringPreferencesRepository(defaultUrl)
        val convRepo = InMemoryConversationRepository()
        val sessionStore = InMemorySessionStore()
        val vm = SettingsViewModel(
            observePreferencesUseCase = ObservePreferencesUseCase(prefsRepo),
            observeConversationUseCase = ObserveConversationUseCase(convRepo),
            conversationRepository = convRepo,
            updatePreferencesUseCase = UpdatePreferencesUseCase(prefsRepo),
            clearConversationUseCase = ClearConversationUseCase(convRepo),
            syncCloudConversationsUseCase = SyncCloudConversationsUseCase(
                backendApi = DummyBackendApi(),
                conversationRepository = convRepo,
                preferencesRepository = prefsRepo,
                sessionStore = sessionStore,
            ),
            backendApi = DummyBackendApi(),
            sessionStore = sessionStore,
            permissionInspector = AriPermissionInspector(),
            deviceInfoProvider = object : DeviceInfoProvider {
                override fun getMetadata(): DeviceMetadata =
                    DeviceMetadata("ARI", "0.1.0", 1, "tech.tushardevx01.ari", "17", 37, "Pixel")
            },
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(defaultUrl, vm.uiState.value.preferences.backendUrl)

        // Valid HTTPS runtime override is normalized and persisted.
        vm.onBackendUrlSaved("https://override.ari.example.com/")
        advanceUntilIdle()
        assertEquals("https://override.ari.example.com", vm.uiState.value.preferences.backendUrl)
        assertNull(vm.uiState.value.authError)
        assertEquals("Backend URL saved.", vm.uiState.value.authFeedback)

        // HTTP URL is rejected and keeps previous valid effective URL.
        vm.onBackendUrlSaved("http://10.0.2.2:3001")
        advanceUntilIdle()
        assertEquals("https://override.ari.example.com", vm.uiState.value.preferences.backendUrl)
        assertNotNull(vm.uiState.value.authError)

        // Malformed URL is rejected and keeps previous valid effective URL.
        vm.onBackendUrlSaved("not a valid url")
        advanceUntilIdle()
        assertEquals("https://override.ari.example.com", vm.uiState.value.preferences.backendUrl)
        assertNotNull(vm.uiState.value.authError)

        // Empty input restores default configured URL.
        vm.onBackendUrlSaved("")
        advanceUntilIdle()
        assertEquals(defaultUrl, vm.uiState.value.preferences.backendUrl)
        assertNull(vm.uiState.value.authError)
        assertEquals("Restored default backend URL.", vm.uiState.value.authFeedback)

        // Override again, then whitespace-only input restores default.
        vm.onBackendUrlSaved("https://staging.ari.example.com")
        advanceUntilIdle()
        assertEquals("https://staging.ari.example.com", vm.uiState.value.preferences.backendUrl)

        vm.onBackendUrlSaved("   \t  ")
        advanceUntilIdle()
        assertEquals(defaultUrl, vm.uiState.value.preferences.backendUrl)
        assertEquals("Restored default backend URL.", vm.uiState.value.authFeedback)

        collectJob.cancel()
    }

    @Test
    fun deleteCachedAttachmentFilesRemovesOnlyTargetAndBlocksTraversal() {
        val parentDir = File(System.getProperty("java.io.tmpdir"), "ari-cache-test-${System.nanoTime()}")
        val attachmentsDir = File(parentDir, "attachments").apply { mkdirs() }
        val outsideFile = File(parentDir, "secret-outside.txt").apply { writeText("keep-outside") }

        val targetId = "11111111-1111-4111-8111-111111111111"
        val siblingId = "22222222-2222-4222-8222-222222222222"
        val targetFile = File(attachmentsDir, "${targetId}_note.txt").apply { writeText("target") }
        val siblingFile = File(attachmentsDir, "${siblingId}_note.txt").apply { writeText("sibling") }
        val prefixTrapFile = File(attachmentsDir, "${targetId}extra_note.txt").apply { writeText("trap") }

        try {
            // Traversal or unsafe IDs do nothing and never touch outside files.
            assertFalse(
                AndroidAttachmentFileGateway.deleteCachedAttachmentFiles(
                    attachmentsDir = attachmentsDir,
                    fileId = "../secret-outside",
                    expectedDestination = outsideFile,
                ),
            )
            assertFalse(
                AndroidAttachmentFileGateway.deleteCachedAttachmentFiles(
                    attachmentsDir = attachmentsDir,
                    fileId = "bad/id",
                ),
            )
            assertTrue(outsideFile.exists())

            // Deleting target removes only target and leaves sibling & prefix-trap files untouched.
            assertTrue(
                AndroidAttachmentFileGateway.deleteCachedAttachmentFiles(
                    attachmentsDir = attachmentsDir,
                    fileId = targetId,
                    expectedDestination = targetFile,
                ),
            )
            assertFalse(targetFile.exists())
            assertTrue(siblingFile.exists())
            assertTrue(prefixTrapFile.exists())
            assertTrue(outsideFile.exists())

            // Missing file returns false gracefully without throwing.
            assertFalse(
                AndroidAttachmentFileGateway.deleteCachedAttachmentFiles(
                    attachmentsDir = attachmentsDir,
                    fileId = targetId,
                    expectedDestination = targetFile,
                ),
            )
        } finally {
            parentDir.deleteRecursively()
        }
    }

    private class DefaultRestoringPreferencesRepository(
        private val defaultUrl: String,
    ) : PreferencesRepository {
        private val _preferences = MutableStateFlow(UserPreferences(backendUrl = defaultUrl))
        override val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

        override suspend fun updateThemeMode(mode: ThemeMode) =
            _preferences.update { it.copy(themeMode = mode) }

        override suspend fun updateAccentOption(option: AccentOption) =
            _preferences.update { it.copy(accentOption = option) }

        override suspend fun updateSelectedProvider(provider: AiProviderOption) =
            _preferences.update { it.copy(selectedProvider = provider) }

        override suspend fun updateFallbackEnabled(enabled: Boolean) =
            _preferences.update { it.copy(fallbackEnabled = enabled) }

        override suspend fun updateBackendUrl(url: String) {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) {
                _preferences.update { it.copy(backendUrl = defaultUrl) }
                return
            }
            val valid = BackendUrlValidator.validateHttps(trimmed) ?: return
            _preferences.update { it.copy(backendUrl = valid) }
        }

        override suspend fun updateSpeechRate(rate: Float) =
            _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(speechRate = rate)) }

        override suspend fun updateSpeechPitch(pitch: Float) =
            _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(speechPitch = pitch)) }

        override suspend fun updateSpokenRepliesEnabled(enabled: Boolean) =
            _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(spokenRepliesEnabled = enabled)) }

        override suspend fun updateHapticsEnabled(enabled: Boolean) =
            _preferences.update { it.copy(voicePreferences = it.voicePreferences.copy(hapticsEnabled = enabled)) }
    }

    private class DummyBackendApi : AriBackendApi {
        override suspend fun checkHealth(baseUrl: String): AriResult<BackendCapabilities> = AriResult.Failure("unused")
        override suspend fun createSession(baseUrl: String, accessCode: String): AriResult<StoredSession> = AriResult.Failure("unused")
        override suspend fun logout(baseUrl: String, token: String): AriResult<Unit> = AriResult.Success(Unit)
        override fun streamChat(baseUrl: String, token: String, request: AiChatRequest): Flow<AiStreamEvent> = flowOf()
        override suspend fun listConversations(baseUrl: String, token: String): AriResult<List<ConversationSummary>> = AriResult.Success(emptyList())
        override suspend fun getConversation(baseUrl: String, token: String, conversationId: String): AriResult<Pair<ConversationSummary, List<ConversationMessage>>> = AriResult.Failure("unused")
        override suspend fun deleteConversation(baseUrl: String, token: String, conversationId: String): AriResult<Boolean> = AriResult.Success(true)
        override suspend fun deleteAllConversations(baseUrl: String, token: String): AriResult<Int> = AriResult.Success(0)
        override suspend fun presignUpload(baseUrl: String, token: String, request: PresignUploadRequest): AriResult<PresignUploadResponse> = AriResult.Failure("unused")
        override suspend fun completeUpload(baseUrl: String, token: String, fileId: String): AriResult<StoredFile> = AriResult.Failure("unused")
        override suspend fun getDownloadUrl(baseUrl: String, token: String, fileId: String): AriResult<PresignedDownloadResponse> = AriResult.Failure("unused")
        override suspend fun listFiles(baseUrl: String, token: String, conversationId: String?): AriResult<List<StoredFile>> = AriResult.Success(emptyList())
        override suspend fun deleteFile(baseUrl: String, token: String, fileId: String): AriResult<Boolean> = AriResult.Success(true)
    }
}
