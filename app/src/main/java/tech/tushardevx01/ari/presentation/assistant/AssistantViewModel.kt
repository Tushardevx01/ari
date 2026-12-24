package tech.tushardevx01.ari.presentation.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import tech.tushardevx01.ari.core.dispatchers.DefaultDispatcherProvider
import tech.tushardevx01.ari.core.dispatchers.DispatcherProvider
import tech.tushardevx01.ari.core.result.AriResult
import tech.tushardevx01.ari.data.remote.AttachmentFileGateway
import tech.tushardevx01.ari.data.remote.LocalFileSourceResolver
import tech.tushardevx01.ari.data.security.SessionStore
import tech.tushardevx01.ari.device.ConnectivityMonitor
import tech.tushardevx01.ari.device.StaticConnectivityMonitor
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.domain.model.FileValidationRules
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.model.StoredFile
import tech.tushardevx01.ari.domain.repository.ConversationRepository
import tech.tushardevx01.ari.domain.repository.FileTransferRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendMessageStatus
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.voice.VoiceController
import java.util.UUID

class AssistantViewModel(
    private val observeConversationUseCase: ObserveConversationUseCase,
    private val observePreferencesUseCase: ObservePreferencesUseCase,
    private val conversationRepository: ConversationRepository,
    private val sendUserMessageUseCase: SendUserMessageUseCase,
    private val clearConversationUseCase: ClearConversationUseCase,
    private val syncCloudConversationsUseCase: SyncCloudConversationsUseCase,
    private val sessionStore: SessionStore,
    private val voiceController: VoiceController,
    private val fileTransferRepository: FileTransferRepository? = null,
    private val localFileResolver: LocalFileSourceResolver? = null,
    private val attachmentFileGateway: AttachmentFileGateway? = null,
    private val dispatchers: DispatcherProvider = DefaultDispatcherProvider(),
    private val connectivityMonitor: ConnectivityMonitor = StaticConnectivityMonitor(true),
) : ViewModel() {

    private val inputText = MutableStateFlow("")
    private val isGenerating = MutableStateFlow(false)
    private val activeProviderLabel = MutableStateFlow<String?>(null)
    private val isHistoryLoading = MutableStateFlow(false)
    private val historyError = MutableStateFlow<String?>(null)
    private val vmVoiceError = MutableStateFlow<String?>(null)
    private val voicePermissionPermanentlyDenied = MutableStateFlow(false)

    private val pendingAttachments = MutableStateFlow<List<PendingAttachmentUiState>>(emptyList())
    private val attachmentBannerError = MutableStateFlow<String?>(null)
    private val conversationAttachments = MutableStateFlow<List<ConversationAttachmentUiState>>(emptyList())
    private val isAttachmentsLoading = MutableStateFlow(false)
    private val attachmentsError = MutableStateFlow<String?>(null)
    private val pendingDeleteAttachment = MutableStateFlow<StoredFile?>(null)
    private val downloadedOpenEvent = MutableStateFlow<DownloadedFileOpenEvent?>(null)

    private var activeGenerationJob: Job? = null
    private var attachmentsRefreshJob: Job? = null
    private val activeUploadJobs = mutableMapOf<String, Job>()
    private val activeDownloadJobs = mutableMapOf<String, Job>()
    private val deletingFileIds = mutableSetOf<String>()

    private data class TransientState(
        val isGenerating: Boolean,
        val activeProviderLabel: String?,
        val isHistoryLoading: Boolean,
        val historyError: String?,
    )

    private data class AttachmentBundle(
        val pending: List<PendingAttachmentUiState>,
        val bannerError: String?,
        val conversationFiles: List<ConversationAttachmentUiState>,
        val isLoading: Boolean,
        val error: String?,
        val pendingDelete: StoredFile?,
        val openEvent: DownloadedFileOpenEvent?,
    )

    private data class VoiceUiBundle(
        val isOnline: Boolean,
        val partialTranscript: String?,
        val errorMessage: String?,
        val permanentlyDenied: Boolean,
    )

    private val voiceUiFlow = combine(
        connectivityMonitor.isOnline,
        voiceController.partialTranscript,
        voiceController.voiceError,
        vmVoiceError,
        voicePermissionPermanentlyDenied,
    ) { online, partial, controllerErr, vmErr, permDenied ->
        VoiceUiBundle(
            isOnline = online,
            partialTranscript = partial,
            errorMessage = vmErr ?: controllerErr,
            permanentlyDenied = permDenied,
        )
    }

    private val transientFlow = combine(
        isGenerating,
        activeProviderLabel,
        isHistoryLoading,
        historyError,
        voiceUiFlow,
    ) { generating, provider, loading, error, voice ->
        listOf(generating, provider, loading, error, voice)
    }

    private val attachmentMetaFlow = combine(
        pendingAttachments,
        attachmentBannerError,
        conversationAttachments,
        isAttachmentsLoading,
        attachmentsError,
    ) { pending, banner, remoteFiles, loading, error ->
        AttachmentBundle(pending, banner, remoteFiles, loading, error, null, null)
    }

    private val attachmentFlow = combine(
        attachmentMetaFlow,
        pendingDeleteAttachment,
        downloadedOpenEvent,
    ) { bundle, pendingDelete, openEvent ->
        bundle.copy(pendingDelete = pendingDelete, openEvent = openEvent)
    }

    val uiState: StateFlow<AssistantUiState> = combine(
        voiceController.assistantState,
        observeConversationUseCase(),
        conversationRepository.conversations,
        conversationRepository.activeConversationId,
        combine(
            inputText,
            observePreferencesUseCase(),
            sessionStore.sessionFlow,
            transientFlow,
            attachmentFlow,
        ) { draft, prefs, session, transient, attachments ->
            listOf(draft, prefs, session, transient, attachments)
        },
    ) { state, messages, conversations, activeId, packed ->
        val draft = packed[0] as String
        @Suppress("UNCHECKED_CAST")
        val prefs = packed[1] as tech.tushardevx01.ari.domain.model.UserPreferences
        val session = packed[2] as tech.tushardevx01.ari.data.security.StoredSession?
        @Suppress("UNCHECKED_CAST")
        val transientList = packed[3] as List<Any?>
        val generating = transientList[0] as Boolean
        val activeProv = transientList[1] as String?
        val historyLoading = transientList[2] as Boolean
        val histError = transientList[3] as String?
        val voice = transientList[4] as VoiceUiBundle
        val attachments = packed[4] as AttachmentBundle

        AssistantUiState(
            assistantState = state,
            messages = messages,
            conversations = conversations,
            activeConversationId = activeId,
            inputText = draft,
            isMicrophoneActive = state == AssistantState.LISTENING,
            isOnline = voice.isOnline,
            voicePartialTranscript = voice.partialTranscript,
            voiceErrorMessage = voice.errorMessage,
            isVoicePermissionPermanentlyDenied = voice.permanentlyDenied,
            isSpeechInputAvailable = voiceController.isSpeechRecognitionAvailable,
            hapticsEnabled = prefs.voicePreferences.hapticsEnabled,
            selectedProvider = prefs.selectedProvider,
            isGenerating = generating,
            activeProviderLabel = activeProv,
            isSignedIn = session != null && !session.isExpired(),
            isHistoryLoading = historyLoading,
            historyError = histError,
            pendingAttachments = attachments.pending,
            attachmentBannerError = attachments.bannerError,
            conversationAttachments = attachments.conversationFiles,
            isAttachmentsLoading = attachments.isLoading,
            attachmentsError = attachments.error,
            pendingDeleteAttachment = attachments.pendingDelete,
            downloadedOpenEvent = attachments.openEvent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AssistantUiState(
            assistantState = voiceController.assistantState.value,
            isMicrophoneActive = voiceController.isMicrophoneActive,
        ),
    )

    init {
        refreshCloudConversations()
    }

    fun onInputTextChanged(text: String) {
        inputText.value = text
    }

    fun onSendMessage() {
        val textToSend = inputText.value.trim()
        if (textToSend.isEmpty() || isGenerating.value) return
        inputText.value = ""
        launchGeneration(textToSend, isRetry = false)
    }

    fun onRetryMessage(prompt: String, failedMessageId: String) {
        if (isGenerating.value) return
        viewModelScope.launch {
            conversationRepository.removeMessage(failedMessageId)
            launchGeneration(prompt, isRetry = true)
        }
    }

    fun onStopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        isGenerating.value = false
        activeProviderLabel.value = null
        voiceController.stopListening()
        voiceController.stopSpeaking()
        voiceController.reset()
    }

    private fun launchGeneration(prompt: String, isRetry: Boolean) {
        activeGenerationJob?.cancel()
        voiceController.stopListening()
        voiceController.stopSpeaking()
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            isGenerating.value = true
            activeProviderLabel.value = null
            voiceController.setState(AssistantState.THINKING)
            try {
                sendUserMessageUseCase(prompt, isRetry = isRetry).collect { status ->
                    when (status) {
                        SendMessageStatus.Thinking -> {
                            voiceController.setState(AssistantState.THINKING)
                        }
                        is SendMessageStatus.Streaming -> {
                            activeProviderLabel.value = status.providerId?.replaceFirstChar { it.uppercase() }
                            voiceController.setState(AssistantState.SPEAKING)
                        }
                        SendMessageStatus.Completed -> {
                            val voicePrefs = observePreferencesUseCase().value.voicePreferences
                            val lastAssistant = conversationRepository.messages.value.lastOrNull {
                                it.author == MessageAuthor.ASSISTANT && it.content.isNotBlank()
                            }
                            if (voicePrefs.spokenRepliesEnabled && lastAssistant != null) {
                                voiceController.speak(
                                    text = lastAssistant.content,
                                    speechRate = voicePrefs.speechRate,
                                    speechPitch = voicePrefs.speechPitch,
                                )
                            } else {
                                voiceController.reset()
                            }
                            refreshCloudConversations()
                        }
                        is SendMessageStatus.Notice -> {
                            voiceController.reset()
                        }
                        is SendMessageStatus.Failed -> {
                            voiceController.reset()
                        }
                        SendMessageStatus.Idle -> Unit
                    }
                }
            } catch (_: CancellationException) {
                if (activeGenerationJob === currentJob) {
                    voiceController.stopSpeaking()
                    voiceController.reset()
                }
            } finally {
                if (activeGenerationJob === currentJob) {
                    activeGenerationJob = null
                    isGenerating.value = false
                    activeProviderLabel.value = null
                }
            }
        }
        activeGenerationJob = currentJob
        currentJob.start()
    }

    fun refreshCloudConversations() {
        if (sessionStore.getValidSession() == null) {
            historyError.value = null
            conversationAttachments.value = emptyList()
            return
        }
        viewModelScope.launch {
            isHistoryLoading.value = true
            historyError.value = null
            when (val result = syncCloudConversationsUseCase.refreshList()) {
                is AriResult.Success -> {
                    if (conversationRepository.messages.value.isEmpty() && result.data.isNotEmpty()) {
                        syncCloudConversationsUseCase.openConversation(result.data.first().id)
                    }
                }
                is AriResult.Failure -> {
                    historyError.value = result.reason
                }
            }
            isHistoryLoading.value = false
            refreshConversationAttachments()
        }
    }

    fun onOpenConversation(conversationId: String) {
        onStopGeneration()
        viewModelScope.launch {
            isHistoryLoading.value = true
            historyError.value = null
            when (val result = syncCloudConversationsUseCase.openConversation(conversationId)) {
                is AriResult.Success -> refreshConversationAttachments()
                is AriResult.Failure -> historyError.value = result.reason
            }
            isHistoryLoading.value = false
        }
    }

    fun onDeleteCloudConversation(conversationId: String) {
        viewModelScope.launch {
            historyError.value = null
            val associatedFiles = conversationAttachments.value
                .filter { it.file.conversationId == conversationId }
                .map { it.file }
            when (val result = syncCloudConversationsUseCase.deleteConversation(conversationId)) {
                is AriResult.Success -> {
                    if (associatedFiles.isNotEmpty()) {
                        withContext(dispatchers.io) {
                            associatedFiles.forEach { attachmentFileGateway?.deleteCachedFile(it) }
                        }
                    }
                    refreshConversationAttachments()
                }
                is AriResult.Failure -> historyError.value = result.reason
            }
        }
    }

    fun onStartNewConversation() {
        onStopGeneration()
        viewModelScope.launch {
            clearConversationUseCase()
            voiceController.reset()
            refreshConversationAttachments()
        }
    }

    fun onVoiceButtonTapped() {
        if (!isGenerating.value) {
            voiceController.onPrimaryButtonTap()
        }
    }

    fun onStartVoiceInput(autoSend: Boolean = true) {
        if (isGenerating.value) return
        vmVoiceError.value = null
        voicePermissionPermanentlyDenied.value = false
        voiceController.clearVoiceError()
        voiceController.startListening { transcript ->
            val clean = transcript.trim()
            if (clean.isEmpty()) return@startListening
            if (autoSend && !isGenerating.value) {
                inputText.value = ""
                launchGeneration(clean, isRetry = false)
            } else {
                inputText.value = clean
            }
        }
    }

    fun onStopVoiceInput() {
        voiceController.stopListening()
    }

    fun onStopVoiceSpeaking() {
        voiceController.stopSpeaking()
    }

    fun onVoicePermissionDenied(permanentlyDenied: Boolean) {
        voicePermissionPermanentlyDenied.value = permanentlyDenied
        vmVoiceError.value = if (permanentlyDenied) {
            "Microphone access was permanently denied. Enable it in App Settings to use voice input."
        } else {
            "Microphone permission is required for voice input. You can continue using text input."
        }
        voiceController.reset()
    }

    fun onDismissVoiceError() {
        vmVoiceError.value = null
        voicePermissionPermanentlyDenied.value = false
        voiceController.clearVoiceError()
    }

    fun onStateSelected(state: AssistantState) {
        if (!isGenerating.value) {
            if (state != AssistantState.SPEAKING) {
                voiceController.stopSpeaking()
            }
            if (state != AssistantState.LISTENING) {
                voiceController.stopListening()
            }
            voiceController.setState(state)
        }
    }

    fun onClearLocalSession() {
        onStopGeneration()
        viewModelScope.launch {
            clearConversationUseCase()
            voiceController.reset()
            refreshConversationAttachments()
        }
    }

    fun onAttachmentsSelected(uris: List<String>) {
        if (uris.isEmpty()) return
        val resolver = localFileResolver ?: return
        attachmentBannerError.value = null

        viewModelScope.launch {
            val newItems = mutableListOf<PendingAttachmentUiState>()
            val rejectionMessages = mutableListOf<String>()

            for (rawUri in uris.distinct()) {
                val alreadyActive = pendingAttachments.value.any {
                    it.uri == rawUri &&
                        (it.status == AttachmentUploadStage.PENDING || it.status == AttachmentUploadStage.UPLOADING)
                }
                if (alreadyActive) continue

                when (val resolved = withContext(dispatchers.io) { resolver.resolve(rawUri) }) {
                    is AriResult.Success -> {
                        val file = resolved.data
                        val validationError = FileValidationRules.validateForUpload(
                            filename = file.filename,
                            mimeType = file.mimeType,
                            sizeBytes = file.sizeBytes,
                        )
                        if (validationError == null) {
                            newItems += PendingAttachmentUiState(
                                localId = UUID.randomUUID().toString(),
                                uri = rawUri,
                                filename = file.filename,
                                mimeType = file.mimeType,
                                sizeBytes = file.sizeBytes,
                                status = AttachmentUploadStage.PENDING,
                                canRetry = false,
                            )
                        } else {
                            newItems += PendingAttachmentUiState(
                                localId = UUID.randomUUID().toString(),
                                uri = rawUri,
                                filename = file.filename,
                                mimeType = file.mimeType,
                                sizeBytes = file.sizeBytes,
                                status = AttachmentUploadStage.FAILED,
                                errorMessage = validationError,
                                canRetry = false,
                            )
                            rejectionMessages += "${file.filename}: $validationError"
                        }
                    }

                    is AriResult.Failure -> {
                        rejectionMessages += resolved.reason
                    }
                }
            }

            if (newItems.isNotEmpty()) {
                pendingAttachments.update { it + newItems }
            }
            if (rejectionMessages.isNotEmpty()) {
                attachmentBannerError.value = rejectionMessages.first()
            }
        }
    }

    fun onDismissAttachmentBannerError() {
        attachmentBannerError.value = null
    }

    fun onRemovePendingAttachment(localId: String) {
        activeUploadJobs[localId]?.cancel()
        activeUploadJobs.remove(localId)
        pendingAttachments.update { items -> items.filterNot { it.localId == localId } }
    }

    fun onClearCompletedAttachments() {
        pendingAttachments.update { items ->
            items.filterNot { it.status == AttachmentUploadStage.COMPLETED }
        }
    }

    fun onUploadPendingAttachments() {
        val candidates = pendingAttachments.value.filter {
            it.status == AttachmentUploadStage.PENDING && activeUploadJobs[it.localId]?.isActive != true
        }
        if (candidates.isEmpty()) return
        attachmentBannerError.value = null
        val conversationId = conversationRepository.activeConversationId.value
        for (item in candidates) {
            startUploadJob(item.localId, item.uri, conversationId)
        }
    }

    fun onRetryAttachmentUpload(localId: String) {
        val target = pendingAttachments.value.firstOrNull { it.localId == localId } ?: return
        if (!target.canRetry) return
        if (target.status != AttachmentUploadStage.FAILED && target.status != AttachmentUploadStage.CANCELLED) {
            return
        }
        if (activeUploadJobs[localId]?.isActive == true) return
        attachmentBannerError.value = null
        startUploadJob(target.localId, target.uri, conversationRepository.activeConversationId.value)
    }

    fun onCancelAttachmentUpload(localId: String) {
        activeUploadJobs[localId]?.cancel()
        activeUploadJobs.remove(localId)
        pendingAttachments.update { items ->
            items.map { item ->
                if (item.localId == localId && item.status == AttachmentUploadStage.UPLOADING) {
                    item.copy(
                        status = AttachmentUploadStage.CANCELLED,
                        errorMessage = "Upload cancelled.",
                        canRetry = true,
                    )
                } else {
                    item
                }
            }
        }
    }

    private fun startUploadJob(localId: String, uri: String, conversationId: String?) {
        val repo = fileTransferRepository
        if (repo == null) {
            updatePendingItem(localId) {
                it.copy(
                    status = AttachmentUploadStage.FAILED,
                    errorMessage = "File storage is unavailable.",
                    canRetry = true,
                )
            }
            return
        }

        updatePendingItem(localId) {
            it.copy(
                status = AttachmentUploadStage.UPLOADING,
                progressFraction = 0f,
                bytesTransferred = 0L,
                errorMessage = null,
                canRetry = false,
            )
        }

        val job = viewModelScope.launch {
            try {
                val result = repo.uploadFile(
                    uri = uri,
                    conversationId = conversationId,
                    onProgress = { progress ->
                        updatePendingItem(localId) { current ->
                            if (current.status != AttachmentUploadStage.UPLOADING) current
                            else current.copy(
                                bytesTransferred = progress.bytesTransferred,
                                progressFraction = progress.fraction,
                            )
                        }
                    },
                )
                when (result) {
                    is AriResult.Success -> {
                        updatePendingItem(localId) {
                            it.copy(
                                status = AttachmentUploadStage.COMPLETED,
                                progressFraction = 1f,
                                bytesTransferred = result.data.bytesUploaded,
                                errorMessage = null,
                                canRetry = false,
                                remoteFile = result.data.file,
                            )
                        }
                        refreshConversationAttachments()
                    }

                    is AriResult.Failure -> {
                        updatePendingItem(localId) {
                            it.copy(
                                status = AttachmentUploadStage.FAILED,
                                errorMessage = result.reason,
                                canRetry = true,
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                updatePendingItem(localId) {
                    it.copy(
                        status = AttachmentUploadStage.CANCELLED,
                        errorMessage = "Upload cancelled.",
                        canRetry = true,
                    )
                }
            } finally {
                activeUploadJobs.remove(localId)
            }
        }
        activeUploadJobs[localId] = job
    }

    private fun updatePendingItem(
        localId: String,
        transform: (PendingAttachmentUiState) -> PendingAttachmentUiState,
    ) {
        pendingAttachments.update { list ->
            list.map { item -> if (item.localId == localId) transform(item) else item }
        }
    }

    fun refreshConversationAttachments() {
        val repo = fileTransferRepository ?: return
        if (sessionStore.getValidSession() == null) {
            attachmentsRefreshJob?.cancel()
            isAttachmentsLoading.value = false
            attachmentsError.value = null
            conversationAttachments.value = emptyList()
            return
        }

        val targetConversationId = conversationRepository.activeConversationId.value
        attachmentsRefreshJob?.cancel()
        attachmentsRefreshJob = viewModelScope.launch {
            isAttachmentsLoading.value = true
            attachmentsError.value = null
            when (val result = repo.listFiles(conversationId = targetConversationId)) {
                is AriResult.Success -> {
                    val existingById = conversationAttachments.value.associateBy { it.file.id }
                    conversationAttachments.value = result.data.map { file ->
                        val prev = existingById[file.id]
                        if (prev != null) {
                            prev.copy(file = file)
                        } else {
                            ConversationAttachmentUiState(file = file)
                        }
                    }
                }

                is AriResult.Failure -> {
                    attachmentsError.value = result.reason
                }
            }
            isAttachmentsLoading.value = false
        }
    }

    fun onDownloadAttachment(fileId: String) {
        val repo = fileTransferRepository ?: return
        val gateway = attachmentFileGateway ?: return
        val current = conversationAttachments.value.firstOrNull { it.file.id == fileId } ?: return
        if (activeDownloadJobs[fileId]?.isActive == true) return

        // Re-open directly if already downloaded intact.
        val existingDest = gateway.destinationFor(current.file)
        if (current.downloadStage == RemoteFileDownloadStage.DOWNLOADED &&
            existingDest.exists() &&
            current.downloadedContentUri != null
        ) {
            downloadedOpenEvent.value = DownloadedFileOpenEvent(
                contentUri = current.downloadedContentUri,
                mimeType = current.file.mimeType,
                filename = current.file.filename,
            )
            return
        }

        updateConversationAttachment(fileId) {
            it.copy(
                downloadStage = RemoteFileDownloadStage.DOWNLOADING,
                downloadProgress = 0f,
                errorMessage = null,
            )
        }

        val job = viewModelScope.launch {
            try {
                val res = repo.downloadFile(
                    fileId = fileId,
                    destination = existingDest,
                    onProgress = { progress ->
                        updateConversationAttachment(fileId) { item ->
                            item.copy(
                                downloadStage = RemoteFileDownloadStage.DOWNLOADING,
                                downloadProgress = progress.fraction,
                            )
                        }
                    },
                )
                when (res) {
                    is AriResult.Success -> {
                        val contentUri = gateway.toShareableContentUri(existingDest)
                        if (contentUri == null) {
                            updateConversationAttachment(fileId) {
                                it.copy(
                                    downloadStage = RemoteFileDownloadStage.FAILED,
                                    errorMessage = "Unable to create shareable content URI.",
                                )
                            }
                        } else {
                            updateConversationAttachment(fileId) {
                                it.copy(
                                    downloadStage = RemoteFileDownloadStage.DOWNLOADED,
                                    downloadProgress = 1f,
                                    downloadedContentUri = contentUri,
                                    errorMessage = null,
                                )
                            }
                            downloadedOpenEvent.value = DownloadedFileOpenEvent(
                                contentUri = contentUri,
                                mimeType = current.file.mimeType,
                                filename = current.file.filename,
                            )
                        }
                    }

                    is AriResult.Failure -> {
                        updateConversationAttachment(fileId) {
                            it.copy(
                                downloadStage = RemoteFileDownloadStage.FAILED,
                                errorMessage = res.reason,
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                updateConversationAttachment(fileId) {
                    it.copy(downloadStage = RemoteFileDownloadStage.IDLE, downloadProgress = 0f)
                }
            } finally {
                activeDownloadJobs.remove(fileId)
            }
        }
        activeDownloadJobs[fileId] = job
    }

    fun onDownloadedFileOpened() {
        downloadedOpenEvent.value = null
    }

    fun onViewerUnavailable(filename: String, mimeType: String) {
        downloadedOpenEvent.value = null
        attachmentsError.value = "Downloaded $filename, but no installed app can open $mimeType."
    }

    fun onRequestDeleteAttachment(file: StoredFile) {
        if (deletingFileIds.contains(file.id)) return
        pendingDeleteAttachment.value = file
    }

    fun onDismissDeleteAttachment() {
        pendingDeleteAttachment.value = null
    }

    fun onConfirmDeleteAttachment() {
        val target = pendingDeleteAttachment.value ?: return
        val repo = fileTransferRepository ?: return
        if (deletingFileIds.contains(target.id)) return

        pendingDeleteAttachment.value = null
        deletingFileIds.add(target.id)
        attachmentsError.value = null
        updateConversationAttachment(target.id) { it.copy(isDeleting = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                when (val result = repo.deleteFile(target.id)) {
                    is AriResult.Success -> {
                        activeDownloadJobs[target.id]?.cancel()
                        withContext(dispatchers.io) {
                            attachmentFileGateway?.deleteCachedFile(target)
                        }
                        conversationAttachments.update { list -> list.filterNot { it.file.id == target.id } }
                        refreshConversationAttachments()
                    }

                    is AriResult.Failure -> {
                        updateConversationAttachment(target.id) {
                            it.copy(isDeleting = false, errorMessage = result.reason)
                        }
                        attachmentsError.value = result.reason
                    }
                }
            } finally {
                deletingFileIds.remove(target.id)
            }
        }
    }

    private fun updateConversationAttachment(
        fileId: String,
        transform: (ConversationAttachmentUiState) -> ConversationAttachmentUiState,
    ) {
        conversationAttachments.update { list ->
            list.map { item -> if (item.file.id == fileId) transform(item) else item }
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceController.stopListening()
        voiceController.stopSpeaking()
        activeUploadJobs.values.forEach { it.cancel() }
        activeUploadJobs.clear()
        activeDownloadJobs.values.forEach { it.cancel() }
        activeDownloadJobs.clear()
        attachmentsRefreshJob?.cancel()
    }
}
