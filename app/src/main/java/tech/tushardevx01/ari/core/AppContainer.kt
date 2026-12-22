package tech.tushardevx01.ari.core

import android.content.Context
import tech.tushardevx01.ari.ai.AiEngine
import tech.tushardevx01.ari.ai.AiProviderRouter
import tech.tushardevx01.ari.ai.AriBackendApi
import tech.tushardevx01.ari.ai.GeminiProvider
import tech.tushardevx01.ari.ai.GroqProvider
import tech.tushardevx01.ari.ai.OkHttpAriBackendClient
import tech.tushardevx01.ari.core.dispatchers.DefaultDispatcherProvider
import tech.tushardevx01.ari.core.dispatchers.DispatcherProvider
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.core.time.SystemClock
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.data.local.SharedPreferencesRepository
import tech.tushardevx01.ari.data.local.SharedPrefsConversationCache
import tech.tushardevx01.ari.data.remote.AndroidAttachmentFileGateway
import tech.tushardevx01.ari.data.remote.AndroidContentResolverSource
import tech.tushardevx01.ari.data.remote.AriFileTransferRepository
import tech.tushardevx01.ari.data.remote.AttachmentFileGateway
import tech.tushardevx01.ari.data.remote.LocalFileSourceResolver
import tech.tushardevx01.ari.data.remote.OkHttpR2TransferClient
import tech.tushardevx01.ari.data.remote.R2TransferClient
import tech.tushardevx01.ari.data.security.KeystoreSessionStore
import tech.tushardevx01.ari.data.security.SessionStore
import tech.tushardevx01.ari.device.AndroidConnectivityMonitor
import tech.tushardevx01.ari.device.AndroidDeviceInfoProvider
import tech.tushardevx01.ari.device.ConnectivityMonitor
import tech.tushardevx01.ari.device.DeviceInfoProvider
import tech.tushardevx01.ari.domain.local.LocalCommandEngine
import tech.tushardevx01.ari.domain.repository.ConversationRepository
import tech.tushardevx01.ari.domain.repository.FileTransferRepository
import tech.tushardevx01.ari.domain.repository.PreferencesRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
import tech.tushardevx01.ari.domain.usecase.SyncCloudConversationsUseCase
import tech.tushardevx01.ari.domain.usecase.UpdatePreferencesUseCase
import tech.tushardevx01.ari.permissions.AriPermissionInspector
import tech.tushardevx01.ari.permissions.PermissionInspector
import tech.tushardevx01.ari.voice.AndroidVoiceController
import tech.tushardevx01.ari.voice.VoiceController

/**
 * Manual dependency container for ARI production builds.
 * Keeps startup instant and preserves clean interfaces without reflection overhead.
 */
class AppContainer(context: Context) {
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider()
    val clock: Clock = SystemClock()

    val conversationCache = SharedPrefsConversationCache(context)
    val conversationRepository: ConversationRepository =
        InMemoryConversationRepository(cache = conversationCache)
    val preferencesRepository: PreferencesRepository = SharedPreferencesRepository(context)
    val sessionStore: SessionStore = KeystoreSessionStore(context)

    val backendApi: AriBackendApi = OkHttpAriBackendClient(
        onSessionUnauthorized = { sessionStore.clear() },
    )
    val r2TransferClient: R2TransferClient = OkHttpR2TransferClient()
    val localFileSourceResolver: LocalFileSourceResolver = AndroidContentResolverSource(context)
    val attachmentFileGateway: AttachmentFileGateway = AndroidAttachmentFileGateway(context)
    val fileTransferRepository: FileTransferRepository = AriFileTransferRepository(
        backendApi = backendApi,
        r2TransferClient = r2TransferClient,
        localFileResolver = localFileSourceResolver,
        preferencesRepository = preferencesRepository,
        sessionStore = sessionStore,
    )
    val geminiProvider = GeminiProvider(backendApi)
    val groqProvider = GroqProvider(backendApi)

    val aiEngine: AiEngine = AiProviderRouter(
        backendApi = backendApi,
        geminiProvider = geminiProvider,
        groqProvider = groqProvider,
        preferencesRepository = preferencesRepository,
        sessionStore = sessionStore,
    )

    val voiceController: VoiceController = AndroidVoiceController(context)
    val deviceInfoProvider: DeviceInfoProvider = AndroidDeviceInfoProvider()
    val connectivityMonitor: ConnectivityMonitor = AndroidConnectivityMonitor(context)
    val localCommandEngine = LocalCommandEngine(clock = clock, deviceInfoProvider = deviceInfoProvider)
    val permissionInspector: PermissionInspector = AriPermissionInspector(context)

    val observeConversationUseCase = ObserveConversationUseCase(conversationRepository)
    val sendUserMessageUseCase = SendUserMessageUseCase(
        conversationRepository = conversationRepository,
        preferencesRepository = preferencesRepository,
        aiEngine = aiEngine,
        clock = clock,
        localCommandEngine = localCommandEngine,
        connectivityMonitor = connectivityMonitor,
        hasValidSession = { sessionStore.getValidSession() != null },
    )
    val clearConversationUseCase = ClearConversationUseCase(conversationRepository)
    val observePreferencesUseCase = ObservePreferencesUseCase(preferencesRepository)
    val updatePreferencesUseCase = UpdatePreferencesUseCase(preferencesRepository)
    val syncCloudConversationsUseCase = SyncCloudConversationsUseCase(
        backendApi = backendApi,
        conversationRepository = conversationRepository,
        preferencesRepository = preferencesRepository,
        sessionStore = sessionStore,
    )
}
