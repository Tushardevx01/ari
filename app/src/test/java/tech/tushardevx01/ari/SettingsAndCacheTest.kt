package tech.tushardevx01.ari

import kotlinx.coroutines.CoroutineDispatcher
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
import tech.tushardevx01.ari.core.dispatchers.DispatcherProvider
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.data.remote.AndroidAttachmentFileGateway
import tech.tushardevx01.ari.data.remote.AttachmentFileGateway
import tech.tushardevx01.ari.data.security.InMemorySessionStore
import tech.tushardevx01.ari.data.security.StoredSession
import tech.tushardevx01.ari.device.DeviceInfoProvider
import tech.tushardevx01.ari.device.DeviceMetadata
import tech.tushardevx01.ari.domain.model.AccentOption
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.DownloadResult
import tech.tushardevx01.ari.domain.model.FileUploadStatus
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.ThemeMode
import tech.tushardevx01.ari.domain.model.UploadProgress
import tech.tushardevx01.ari.domain.model.UploadResult
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.repository.FileTransferRepository
import tech.tushardevx01.ari.domain.repository.PreferencesRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.domain.usecase.UpdatePreferencesUseCase
import tech.tushardevx01.ari.permissions.AriPermissionInspector
import tech.tushardevx01.ari.presentation.settings.SettingsViewModel
import java.io.File
import java.nio.file.Files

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

    @Test
    fun deleteCachedAttachmentFilesBlocksSymlinkEscapeInsideAttachmentsDir() {
        val parentDir = File(System.getProperty("java.io.tmpdir"), "ari-symlink-test-${System.nanoTime()}")
        val attachmentsDir = File(parentDir, "attachments").apply { mkdirs() }
        val outsideTarget = File(parentDir, "outside-secret.txt").apply { writeText("do-not-delete") }
        val siblingTarget = File(attachmentsDir, "22222222-2222-4222-8222-222222222222_keep.txt").apply {
            writeText("keep-sibling")
        }
        val symlinkId = "11111111-1111-4111-8111-111111111111"
        val symlinkFile = File(attachmentsDir, "${symlinkId}_escape.txt")

        try {
            Files.createSymbolicLink(symlinkFile.toPath(), outsideTarget.toPath())
            assertFalse(
                AndroidAttachmentFileGateway.deleteCachedAttachmentFiles(
                    attachmentsDir = attachmentsDir,
                    fileId = symlinkId,
                    expectedDestination = symlinkFile,
                ),
            )
            assertTrue(outsideTarget.exists())
            assertTrue(siblingTarget.exists())
        } finally {
            parentDir.deleteRecursively()
        }
    }

    @Test
    fun settingsDeleteCloudHistoryCleansUpDeletedAttachmentCacheAndPreservesOnFailure() = runTest {
        val rootDir = File(System.getProperty("java.io.tmpdir"), "ari-settings-del-${System.nanoTime()}")
        val attachmentsDir = File(rootDir, "attachments").apply { mkdirs() }
        val outsideFile = File(rootDir, "outside.txt").apply { writeText("outside-secret") }

        val convFile1 = StoredFile(
            id = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            conversationId = "11111111-1111-4111-8111-111111111111",
            filename = "report.pdf",
            mimeType = "application/pdf",
            sizeBytes = 512L,
            status = FileUploadStatus.READY,
            createdAtIso = "2026-12-22T10:00:00Z",
        )
        val convFile2 = StoredFile(
            id = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            conversationId = "22222222-2222-4222-8222-222222222222",
            filename = "diagram.png",
            mimeType = "image/png",
            sizeBytes = 256L,
            status = FileUploadStatus.READY,
            createdAtIso = "2026-12-22T10:05:00Z",
        )
        val unattachedFile = StoredFile(
            id = "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
            conversationId = null,
            filename = "scratch.txt",
            mimeType = "text/plain",
            sizeBytes = 64L,
            status = FileUploadStatus.READY,
            createdAtIso = "2026-12-22T10:10:00Z",
        )
        val traversalFile = StoredFile(
            id = "../outside",
            conversationId = "11111111-1111-4111-8111-111111111111",
            filename = "outside.txt",
            mimeType = "text/plain",
            sizeBytes = 32L,
            status = FileUploadStatus.READY,
            createdAtIso = "2026-12-22T10:12:00Z",
        )

        val cachedConv1 = File(attachmentsDir, "${convFile1.id}_${convFile1.filename}").apply { writeText("c1") }
        val cachedConv2 = File(attachmentsDir, "${convFile2.id}_${convFile2.filename}").apply { writeText("c2") }
        val cachedUnattached = File(attachmentsDir, "${unattachedFile.id}_${unattachedFile.filename}").apply { writeText("u1") }

        val backendApi = ConfigurableDeleteBackendApi(
            files = mutableListOf(convFile1, convFile2, unattachedFile, traversalFile),
        )
        val fileRepo = StubFileTransferRepository(backendApi)
        val prefsRepo = DefaultRestoringPreferencesRepository("https://ari-backend-fawn.vercel.app")
        val convRepo = InMemoryConversationRepository().apply {
            setConversations(
                listOf(
                    ConversationSummary("11111111-1111-4111-8111-111111111111", "One", "", 2, "Hi"),
                    ConversationSummary("22222222-2222-4222-8222-222222222222", "Two", "", 2, "Bye"),
                ),
            )
        }
        val sessionStore = InMemorySessionStore(
            StoredSession(
                token = "valid-session-jwt",
                expiresAtEpochSeconds = System.currentTimeMillis() / 1_000L + 3_600L,
            ),
        )
        val gateway = object : AttachmentFileGateway {
            override fun destinationFor(file: StoredFile): File =
                File(attachmentsDir, "${file.id}_${AndroidAttachmentFileGateway.sanitizeCachedFilename(file.filename)}")

            override fun toShareableContentUri(file: File): String? = null

            override fun deleteCachedFile(file: StoredFile): Boolean {
                return AndroidAttachmentFileGateway.deleteCachedAttachmentFiles(
                    attachmentsDir = attachmentsDir,
                    fileId = file.id,
                    expectedDestination = destinationFor(file),
                )
            }
        }
        val dispatchers = object : DispatcherProvider {
            override val main: CoroutineDispatcher = testDispatcher
            override val io: CoroutineDispatcher = testDispatcher
            override val default: CoroutineDispatcher = testDispatcher
        }

        val vm = SettingsViewModel(
            observePreferencesUseCase = ObservePreferencesUseCase(prefsRepo),
            observeConversationUseCase = ObserveConversationUseCase(convRepo),
            conversationRepository = convRepo,
            updatePreferencesUseCase = UpdatePreferencesUseCase(prefsRepo),
            clearConversationUseCase = ClearConversationUseCase(convRepo),
            syncCloudConversationsUseCase = SyncCloudConversationsUseCase(
                backendApi = backendApi,
                conversationRepository = convRepo,
                preferencesRepository = prefsRepo,
                sessionStore = sessionStore,
            ),
            backendApi = backendApi,
            sessionStore = sessionStore,
            permissionInspector = AriPermissionInspector(),
            deviceInfoProvider = object : DeviceInfoProvider {
                override fun getMetadata(): DeviceMetadata =
                    DeviceMetadata("ARI", "0.1.0", 1, "tech.tushardevx01.ari", "17", 37, "Pixel")
            },
            fileTransferRepository = fileRepo,
            attachmentFileGateway = gateway,
            dispatchers = dispatchers,
        )

        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        try {
            // 1. Failure during cloud history deletion must preserve ALL local cached files.
            backendApi.failNextDeleteAll = true
            var callbackCount = 0
            vm.onDeleteCloudHistory { callbackCount++ }
            advanceUntilIdle()

            assertEquals(0, callbackCount)
            assertNotNull(vm.uiState.value.authError)
            assertTrue(cachedConv1.exists())
            assertTrue(cachedConv2.exists())
            assertTrue(cachedUnattached.exists())
            assertTrue(outsideFile.exists())
            assertEquals(2, vm.uiState.value.cloudConversationCount)

            // 2. Successful cloud history deletion removes attached cached files, keeps unattached & outside files.
            backendApi.failNextDeleteAll = false
            vm.onDeleteCloudHistory { callbackCount++ }
            advanceUntilIdle()

            assertEquals(1, callbackCount)
            assertNull(vm.uiState.value.authError)
            assertEquals("Deleted 2 conversation(s) from cloud history.", vm.uiState.value.authFeedback)
            assertEquals(0, vm.uiState.value.cloudConversationCount)
            assertFalse(cachedConv1.exists())
            assertFalse(cachedConv2.exists())
            assertTrue(cachedUnattached.exists())
            assertTrue(outsideFile.exists())
        } finally {
            collectJob.cancel()
            rootDir.deleteRecursively()
        }
    }

    private class ConfigurableDeleteBackendApi(
        private val files: MutableList<StoredFile>,
    ) : AriBackendApi {
        var failNextDeleteAll = false
        override suspend fun checkHealth(baseUrl: String): AriResult<BackendCapabilities> = AriResult.Failure("unused")
        override suspend fun createSession(baseUrl: String, accessCode: String): AriResult<StoredSession> = AriResult.Failure("unused")
        override suspend fun logout(baseUrl: String, token: String): AriResult<Unit> = AriResult.Success(Unit)
        override fun streamChat(baseUrl: String, token: String, request: AiChatRequest): Flow<AiStreamEvent> = flowOf()
        override suspend fun listConversations(baseUrl: String, token: String): AriResult<List<ConversationSummary>> = AriResult.Success(emptyList())
        override suspend fun getConversation(baseUrl: String, token: String, conversationId: String): AriResult<Pair<ConversationSummary, List<ConversationMessage>>> = AriResult.Failure("unused")
        override suspend fun deleteConversation(baseUrl: String, token: String, conversationId: String): AriResult<Boolean> = AriResult.Success(true)
        override suspend fun deleteAllConversations(baseUrl: String, token: String): AriResult<Int> {
            if (failNextDeleteAll) {
                return AriResult.Failure("Simulated cloud deletion outage")
            }
            files.removeAll { it.conversationId != null }
            return AriResult.Success(2)
        }
        override suspend fun presignUpload(baseUrl: String, token: String, request: PresignUploadRequest): AriResult<PresignUploadResponse> = AriResult.Failure("unused")
        override suspend fun completeUpload(baseUrl: String, token: String, fileId: String): AriResult<StoredFile> = AriResult.Failure("unused")
        override suspend fun getDownloadUrl(baseUrl: String, token: String, fileId: String): AriResult<PresignedDownloadResponse> = AriResult.Failure("unused")
        override suspend fun listFiles(baseUrl: String, token: String, conversationId: String?): AriResult<List<StoredFile>> =
            AriResult.Success(files.toList())
        override suspend fun deleteFile(baseUrl: String, token: String, fileId: String): AriResult<Boolean> = AriResult.Success(true)
    }

    private class StubFileTransferRepository(
        private val api: AriBackendApi,
    ) : FileTransferRepository {
        override suspend fun uploadFile(
            uri: String,
            conversationId: String?,
            onProgress: (UploadProgress) -> Unit,
        ): AriResult<UploadResult> = AriResult.Failure("unused")

        override suspend fun listFiles(conversationId: String?): AriResult<List<StoredFile>> =
            api.listFiles("https://ari-backend-fawn.vercel.app", "token", conversationId)

        override suspend fun getDownloadUrl(fileId: String): AriResult<String> = AriResult.Failure("unused")

        override suspend fun downloadFile(
            fileId: String,
            destination: File,
            onProgress: (UploadProgress) -> Unit,
        ): AriResult<DownloadResult> = AriResult.Failure("unused")

        override suspend fun deleteFile(fileId: String): AriResult<Boolean> = AriResult.Failure("unused")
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
