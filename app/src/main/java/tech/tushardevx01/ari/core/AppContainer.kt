package tech.tushardevx01.ari.core

import android.content.Context
import tech.tushardevx01.ari.ai.AiEngine
import tech.tushardevx01.ari.ai.UnconfiguredAiEngine
import tech.tushardevx01.ari.core.dispatchers.DefaultDispatcherProvider
import tech.tushardevx01.ari.core.dispatchers.DispatcherProvider
import tech.tushardevx01.ari.core.time.Clock
import tech.tushardevx01.ari.core.time.SystemClock
import tech.tushardevx01.ari.data.local.InMemoryConversationRepository
import tech.tushardevx01.ari.data.local.SharedPreferencesRepository
import tech.tushardevx01.ari.device.AndroidDeviceInfoProvider
import tech.tushardevx01.ari.device.DeviceInfoProvider
import tech.tushardevx01.ari.domain.repository.ConversationRepository
import tech.tushardevx01.ari.domain.repository.PreferencesRepository
import tech.tushardevx01.ari.domain.usecase.ClearConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObserveConversationUseCase
import tech.tushardevx01.ari.domain.usecase.ObservePreferencesUseCase
import tech.tushardevx01.ari.domain.usecase.SendUserMessageUseCase
import tech.tushardevx01.ari.domain.usecase.UpdatePreferencesUseCase
import tech.tushardevx01.ari.permissions.PermissionInspector
import tech.tushardevx01.ari.permissions.Phase2PermissionInspector
import tech.tushardevx01.ari.voice.PreviewVoiceController
import tech.tushardevx01.ari.voice.VoiceController

/**
 * Manual dependency container for Phase 2.
 * Keeps startup instant and avoids reflection or code-generation overhead
 * while preserving clean interfaces ready for future DI migration if needed.
 */
class AppContainer(context: Context) {
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider()
    val clock: Clock = SystemClock()

    val conversationRepository: ConversationRepository = InMemoryConversationRepository()
    val preferencesRepository: PreferencesRepository = SharedPreferencesRepository(context)

    val aiEngine: AiEngine = UnconfiguredAiEngine()
    val voiceController: VoiceController = PreviewVoiceController()
    val deviceInfoProvider: DeviceInfoProvider = AndroidDeviceInfoProvider()
    val permissionInspector: PermissionInspector = Phase2PermissionInspector()

    val observeConversationUseCase = ObserveConversationUseCase(conversationRepository)
    val sendUserMessageUseCase = SendUserMessageUseCase(
        conversationRepository = conversationRepository,
        aiEngine = aiEngine,
        clock = clock,
    )
    val clearConversationUseCase = ClearConversationUseCase(conversationRepository)
    val observePreferencesUseCase = ObservePreferencesUseCase(preferencesRepository)
    val updatePreferencesUseCase = UpdatePreferencesUseCase(preferencesRepository)
}
