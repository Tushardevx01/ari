package tech.tushardevx01.ari

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.tushardevx01.ari.ai.AiChatRequest
import tech.tushardevx01.ari.ai.AiStreamEvent
import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.ai.BackendCapabilities
import tech.tushardevx01.ari.ai.PresignUploadRequest
import tech.tushardevx01.ari.ai.PresignUploadResponse
import tech.tushardevx01.ari.ai.PresignedDownloadResponse
import tech.tushardevx01.ari.ai.UnconfiguredAiEngine
import tech.tushardevx01.ari.core.dispatchers.DispatcherProvider
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.data.remote.AndroidAttachmentFileGateway
import tech.tushardevx01.ari.data.remote.AttachmentFileGateway
import tech.tushardevx01.ari.data.remote.LocalFileSourceResolver
import tech.tushardevx01.ari.data.remote.ResolvedLocalFile
import tech.tushardevx01.ari.data.security.InMemorySessionStore
import tech.tushardevx01.ari.data.security.StoredSession
import tech.tushardevx01.ari.domain.model.AiProviderOption
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.ConversationSummary
import tech.tushardevx01.ari.domain.model.DownloadResult
import tech.tushardevx01.ari.domain.model.FileTransferPhase
import tech.tushardevx01.ari.domain.model.FileUploadStatus
import tech.tushardevx01.ari.domain.model.FileValidationRules
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.model.UploadProgress
import tech.tushardevx01.ari.domain.model.UploadResult
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.repository.FileTransferRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.presentation.assistant.AttachmentUploadStage
import tech.tushardevx01.ari.presentation.assistant.AssistantViewModel
import tech.tushardevx01.ari.presentation.assistant.RemoteFileDownloadStage
import tech.tushardevx01.ari.voice.PreviewVoiceController
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantAttachmentViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private val testDispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun activeSession() = StoredSession(
        token = "valid-session-jwt",
        expiresAtEpochSeconds = System.currentTimeMillis() / 1_000L + 3_600L,
    )

    private class FakeFileTransferRepository : FileTransferRepository {
        val uploadCalls = mutableListOf<Pair<String, String?>>()
        val downloadCalls = mutableListOf<String>()
        val deleteCalls = mutableListOf<String>()
        var failUri: String? = null
        var suspendUploadGate: CompletableDeferred<Unit>? = null
        var failNextDownload = false
        var failNextDelete = false
        val listedFiles = mutableListOf<StoredFile>()
        private val seq = AtomicInteger(1)

        override suspend fun uploadFile(
            uri: String,
            conversationId: String?,
            onProgress: (UploadProgress) -> Unit,
        ): AriResult<UploadResult> {
            uploadCalls += uri to conversationId
            onProgress(UploadProgress(50L, 100L, FileTransferPhase.TRANSFERRING))
            suspendUploadGate?.await()
            if (failUri == uri) {
                return AriResult.Failure("Simulated upload network failure")
            }
            onProgress(UploadProgress(100L, 100L, FileTransferPhase.COMPLETED))
            val remote = StoredFile(
                id = "file-${seq.getAndIncrement()}",
                conversationId = conversationId,
                filename = uri.substringAfterLast('/'),
                mimeType = "application/pdf",
                sizeBytes = 100L,
                status = FileUploadStatus.READY,
                createdAtIso = "2026-12-21T16:15:00Z",
            )
            listedFiles.add(0, remote)
            return AriResult.Success(UploadResult(remote, 100L))
        }

        override suspend fun listFiles(conversationId: String?): AriResult<List<StoredFile>> {
            val filtered = if (conversationId == null) {
                listedFiles.toList()
            } else {
                listedFiles.filter { it.conversationId == conversationId }
            }
            return AriResult.Success(filtered)
        }

        override suspend fun getDownloadUrl(fileId: String): AriResult<String> =
            AriResult.Success("https://r2.example.com/$fileId")

        override suspend fun downloadFile(
            fileId: String,
            destination: File,
            onProgress: (UploadProgress) -> Unit,
        ): AriResult<DownloadResult> {
            downloadCalls += fileId
            onProgress(UploadProgress(40L, 100L, FileTransferPhase.TRANSFERRING))
            if (failNextDownload) {
                failNextDownload = false
                return AriResult.Failure("Download timed out")
            }
            destination.parentFile?.mkdirs()
            destination.writeText("downloaded-content")
            onProgress(UploadProgress(100L, 100L, FileTransferPhase.COMPLETED))
            val file = listedFiles.first { it.id == fileId }
            return AriResult.Success(DownloadResult(file, destination.absolutePath, 18L))
        }

        override suspend fun deleteFile(fileId: String): AriResult<Boolean> {
            deleteCalls += fileId
            if (failNextDelete) {
                failNextDelete = false
                return AriResult.Failure("R2 delete temporarily unavailable")
            }
            listedFiles.removeAll { it.id == fileId }
            return AriResult.Success(true)
        }
    }

    private class FakeBackendApiForFiles : AriBackendApi {
        var sentMessages = mutableListOf<String>()
        override suspend fun checkHealth(baseUrl: String): AriResult<BackendCapabilities> = AriResult.Failure("unused")
        override suspend fun createSession(baseUrl: String, accessCode: String): AriResult<StoredSession> = AriResult.Failure("unused")
        override suspend fun logout(baseUrl: String, token: String): AriResult<Unit> = AriResult.Success(Unit)
        override fun streamChat(baseUrl: String, token: String, request: AiChatRequest): Flow<AiStreamEvent> {
            sentMessages += request.message
            return flowOf()
        }
        override suspend fun listConversations(baseUrl: String, token: String): AriResult<List<ConversationSummary>> =
            AriResult.Success(emptyList())
        override suspend fun getConversation(baseUrl: String, token: String, conversationId: String): AriResult<Pair<ConversationSummary, List<ConversationMessage>>> =
            AriResult.Success(
                ConversationSummary(conversationId, "Thread", "", 0, null) to emptyList(),
            )
        override suspend fun deleteConversation(baseUrl: String, token: String, conversationId: String): AriResult<Boolean> = AriResult.Success(true)
        override suspend fun deleteAllConversations(baseUrl: String, token: String): AriResult<Int> = AriResult.Success(0)
        override suspend fun presignUpload(baseUrl: String, token: String, request: PresignUploadRequest): AriResult<PresignUploadResponse> = AriResult.Failure("unused")
        override suspend fun completeUpload(baseUrl: String, token: String, fileId: String): AriResult<StoredFile> = AriResult.Failure("unused")
        override suspend fun getDownloadUrl(baseUrl: String, token: String, fileId: String): AriResult<PresignedDownloadResponse> = AriResult.Failure("unused")
        override suspend fun listFiles(baseUrl: String, token: String, conversationId: String?): AriResult<List<StoredFile>> = AriResult.Success(emptyList())
        override suspend fun deleteFile(baseUrl: String, token: String, fileId: String): AriResult<Boolean> = AriResult.Success(true)
    }

    private fun buildHarness(
        fileRepo: FakeFileTransferRepository = FakeFileTransferRepository(),
        localFiles: Map<String, ResolvedLocalFile> = emptyMap(),
        backendApi: FakeBackendApiForFiles = FakeBackendApiForFiles(),
        cacheRoot: File = File(System.getProperty("java.io.tmpdir"), "ari-vm-test-${System.nanoTime()}"),
    ): Triple<AssistantViewModel, FakeFileTransferRepository, FakeBackendApiForFiles> {
        val convRepo = InMemoryConversationRepository()
        val prefsRepo = AiProviderRouterTest.TestPreferencesRepository(
            UserPreferences(selectedProvider = AiProviderOption.NONE, backendUrl = "https://ari.example.com"),
        )
        val sessionStore = InMemorySessionStore(activeSession())
        val tempRoot = cacheRoot
        val gateway = object : AttachmentFileGateway {
            override fun destinationFor(file: StoredFile): File = File(tempRoot, "${file.id}_${file.filename}")
            override fun toShareableContentUri(file: File): String =
                "content://tech.tushardevx01.ari.debug.fileprovider/ari_attachments/${file.name}"
            override fun deleteCachedFile(file: StoredFile): Boolean =
                AndroidAttachmentFileGateway.deleteCachedAttachmentFiles(
                    attachmentsDir = tempRoot,
                    fileId = file.id,
                    expectedDestination = destinationFor(file),
                )
        }
        val resolver = LocalFileSourceResolver { uri ->
            localFiles[uri]?.let { AriResult.Success(it) } ?: AriResult.Failure("Missing file")
        }

        val vm = AssistantViewModel(
            observeConversationUseCase = ObserveConversationUseCase(convRepo),
            observePreferencesUseCase = ObservePreferencesUseCase(prefsRepo),
            conversationRepository = convRepo,
            sendUserMessageUseCase = SendUserMessageUseCase(
                conversationRepository = convRepo,
                preferencesRepository = prefsRepo,
                aiEngine = UnconfiguredAiEngine(),
                clock = Clock { 10_000L },
            ),
            clearConversationUseCase = ClearConversationUseCase(convRepo),
            syncCloudConversationsUseCase = SyncCloudConversationsUseCase(
                backendApi = backendApi,
                conversationRepository = convRepo,
                preferencesRepository = prefsRepo,
                sessionStore = sessionStore,
            ),
            sessionStore = sessionStore,
            voiceController = PreviewVoiceController(),
            fileTransferRepository = fileRepo,
            localFileResolver = resolver,
            attachmentFileGateway = gateway,
            dispatchers = testDispatchers,
        )
        return Triple(vm, fileRepo, backendApi)
    }

    private fun fakeLocal(name: String, mime: String, size: Long) = ResolvedLocalFile(
        filename = name,
        mimeType = mime,
        sizeBytes = size,
        openStream = { ByteArrayInputStream(ByteArray(0)) },
    )

    @Test
    fun validatesUnsupportedMimeAndOversizedFilesBeforeUpload() = runTest {
        val (vm, fileRepo, _) = buildHarness(
            localFiles = mapOf(
                "content://valid" to fakeLocal("spec.pdf", "application/pdf", 2048L),
                "content://bad-mime" to fakeLocal("page.html", "text/html", 512L),
                "content://too-big" to fakeLocal(
                    "giant.pdf",
                    "application/pdf",
                    FileValidationRules.DEFAULT_MAX_FILE_SIZE_BYTES + 1L,
                ),
            ),
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onAttachmentsSelected(listOf("content://valid", "content://bad-mime", "content://too-big"))
        advanceUntilIdle()

        val items = vm.uiState.value.pendingAttachments
        assertEquals(3, items.size)
        assertEquals(AttachmentUploadStage.PENDING, items[0].status)
        assertEquals(AttachmentUploadStage.FAILED, items[1].status)
        assertFalse(items[1].canRetry)
        assertEquals(AttachmentUploadStage.FAILED, items[2].status)
        assertFalse(items[2].canRetry)
        assertNotNull(vm.uiState.value.attachmentBannerError)

        // Upload only attempts valid PENDING file.
        vm.onUploadPendingAttachments()
        advanceUntilIdle()
        assertEquals(1, fileRepo.uploadCalls.size)
        assertEquals("content://valid", fileRepo.uploadCalls.single().first)

        collectJob.cancel()
    }

    @Test
    fun supportsMultiSelectionIndependentFailurePreserveSuccessRetryAndDuplicateGuard() = runTest {
        val fileRepo = FakeFileTransferRepository().apply {
            failUri = "content://fail-initially"
        }
        val (vm, _, _) = buildHarness(
            fileRepo = fileRepo,
            localFiles = mapOf(
                "content://ok" to fakeLocal("notes.txt", "text/plain", 100L),
                "content://fail-initially" to fakeLocal("diagram.png", "image/png", 100L),
            ),
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        // Duplicate selection of same URI while PENDING is deduplicated.
        vm.onAttachmentsSelected(listOf("content://ok", "content://fail-initially", "content://ok"))
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.pendingAttachments.size)

        // Repeated taps on Upload trigger only one upload per item.
        vm.onUploadPendingAttachments()
        vm.onUploadPendingAttachments()
        advanceUntilIdle()

        assertEquals(2, fileRepo.uploadCalls.size)
        val okItem = vm.uiState.value.pendingAttachments.first { it.uri == "content://ok" }
        val failedItem = vm.uiState.value.pendingAttachments.first { it.uri == "content://fail-initially" }
        assertEquals(AttachmentUploadStage.COMPLETED, okItem.status)
        assertEquals(1f, okItem.progressFraction, 0.001f)
        assertEquals(AttachmentUploadStage.FAILED, failedItem.status)
        assertTrue(failedItem.canRetry)
        assertEquals(1, vm.uiState.value.conversationAttachments.size)

        // Retry succeeds without touching the already-completed file.
        fileRepo.failUri = null
        vm.onRetryAttachmentUpload(failedItem.localId)
        advanceUntilIdle()

        assertEquals(3, fileRepo.uploadCalls.size)
        assertEquals(2, vm.uiState.value.conversationAttachments.size)
        val retried = vm.uiState.value.pendingAttachments.first { it.localId == failedItem.localId }
        assertEquals(AttachmentUploadStage.COMPLETED, retried.status)

        collectJob.cancel()
    }

    @Test
    fun supportsMidUploadProgressCancellationAndCleanStateTransition() = runTest {
        val gate = CompletableDeferred<Unit>()
        val fileRepo = FakeFileTransferRepository().apply { suspendUploadGate = gate }
        val (vm, _, _) = buildHarness(
            fileRepo = fileRepo,
            localFiles = mapOf("content://slow" to fakeLocal("audio.mp3", "audio/mpeg", 100L)),
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onAttachmentsSelected(listOf("content://slow"))
        advanceUntilIdle()
        val localId = vm.uiState.value.pendingAttachments.single().localId

        vm.onUploadPendingAttachments()
        testScheduler.runCurrent()

        val uploading = vm.uiState.value.pendingAttachments.single()
        assertEquals(AttachmentUploadStage.UPLOADING, uploading.status)
        assertEquals(0.5f, uploading.progressFraction, 0.001f)

        vm.onCancelAttachmentUpload(localId)
        advanceUntilIdle()

        val cancelled = vm.uiState.value.pendingAttachments.single()
        assertEquals(AttachmentUploadStage.CANCELLED, cancelled.status)
        assertTrue(cancelled.canRetry)
        assertEquals(0, vm.uiState.value.conversationAttachments.size)

        collectJob.cancel()
    }

    @Test
    fun handlesConversationAttachmentRefreshDownloadOpenAndDeleteConfirmation() = runTest {
        val fileRepo = FakeFileTransferRepository().apply {
            listedFiles += StoredFile(
                id = "conv-file-1",
                conversationId = "conv-1",
                filename = "summary.pdf",
                mimeType = "application/pdf",
                sizeBytes = 100L,
                status = FileUploadStatus.READY,
                createdAtIso = "2026-12-21T16:15:00Z",
            )
        }
        val cacheRoot = File(System.getProperty("java.io.tmpdir"), "ari-vm-del-${System.nanoTime()}")
        try {
            val (vm, _, _) = buildHarness(fileRepo = fileRepo, cacheRoot = cacheRoot)
            val collectJob = launch { vm.uiState.collect {} }
            advanceUntilIdle()

            vm.onOpenConversation("conv-1")
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.conversationAttachments.size)

            // Download failure does not claim success or emit open event.
            fileRepo.failNextDownload = true
            vm.onDownloadAttachment("conv-file-1")
            advanceUntilIdle()
            assertEquals(RemoteFileDownloadStage.FAILED, vm.uiState.value.conversationAttachments.single().downloadStage)
            assertNull(vm.uiState.value.downloadedOpenEvent)

            // Successful download emits FileProvider URI without exposing raw path in event.
            vm.onDownloadAttachment("conv-file-1")
            advanceUntilIdle()
            val downloadedItem = vm.uiState.value.conversationAttachments.single()
            assertEquals(RemoteFileDownloadStage.DOWNLOADED, downloadedItem.downloadStage)
            val openEvent = vm.uiState.value.downloadedOpenEvent
            assertNotNull(openEvent)
            assertTrue(openEvent!!.contentUri.startsWith("content://"))
            vm.onViewerUnavailable(openEvent.filename, openEvent.mimeType)
            advanceUntilIdle()
            assertNull(vm.uiState.value.downloadedOpenEvent)
            assertTrue(vm.uiState.value.attachmentsError!!.contains("no installed app"))

            val cachedFile = File(cacheRoot, openEvent.contentUri.substringAfterLast('/'))
            assertTrue(cachedFile.exists())

            // Delete confirmation failure keeps remote attachment AND locally cached file.
            vm.onRequestDeleteAttachment(downloadedItem.file)
            advanceUntilIdle()
            assertNotNull(vm.uiState.value.pendingDeleteAttachment)

            fileRepo.failNextDelete = true
            vm.onConfirmDeleteAttachment()
            advanceUntilIdle()
            assertNull(vm.uiState.value.pendingDeleteAttachment)
            assertEquals(1, vm.uiState.value.conversationAttachments.size)
            assertFalse(vm.uiState.value.conversationAttachments.single().isDeleting)
            assertTrue(cachedFile.exists())

            // Retry delete removes remote attachment AND locally cached file.
            vm.onRequestDeleteAttachment(downloadedItem.file)
            vm.onConfirmDeleteAttachment()
            advanceUntilIdle()
            assertEquals(0, vm.uiState.value.conversationAttachments.size)
            assertFalse(cachedFile.exists())

            collectJob.cancel()
        } finally {
            cacheRoot.deleteRecursively()
        }
    }

    @Test
    fun neverInjectsAttachmentDetailsIntoAiChatPrompts() = runTest {
        val (vm, _, _) = buildHarness(
            localFiles = mapOf("content://secret" to fakeLocal("private-bank.pdf", "application/pdf", 120L)),
        )
        val collectJob = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        vm.onAttachmentsSelected(listOf("content://secret"))
        vm.onUploadPendingAttachments()
        vm.onInputTextChanged("Hello ARI")
        vm.onSendMessage()
        advanceUntilIdle()

        val sentPrompt = vm.uiState.value.messages.first().content
        assertEquals("Hello ARI", sentPrompt)
        assertFalse(sentPrompt.contains("private-bank.pdf"))

        collectJob.cancel()
    }
}
