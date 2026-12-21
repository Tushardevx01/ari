package tech.tushardevx01.ari.presentation.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import tech.tushardevx01.ari.core.AppContainer
import tech.tushardevx01.ari.core.di.singleViewModelFactory
import tech.tushardevx01.ari.presentation.assistant.AssistantScreen
import tech.tushardevx01.ari.presentation.assistant.AssistantViewModel
import tech.tushardevx01.ari.presentation.settings.SettingsScreen
import tech.tushardevx01.ari.presentation.settings.SettingsViewModel
import tech.tushardevx01.ari.presentation.splash.SplashScreen

@Composable
fun AriNavGraph(
    appContainer: AppContainer,
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = AriDestination.SPLASH,
        enterTransition = { fadeIn(animationSpec = tween(260)) },
        exitTransition = { fadeOut(animationSpec = tween(220)) },
    ) {
        composable(AriDestination.SPLASH) {
            SplashScreen(
                onFinished = {
                    navController.navigate(AriDestination.ASSISTANT) {
                        popUpTo(AriDestination.SPLASH) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(AriDestination.ASSISTANT) {
            val viewModel: AssistantViewModel = viewModel(
                factory = singleViewModelFactory {
                    AssistantViewModel(
                        observeConversationUseCase = appContainer.observeConversationUseCase,
                        observePreferencesUseCase = appContainer.observePreferencesUseCase,
                        conversationRepository = appContainer.conversationRepository,
                        sendUserMessageUseCase = appContainer.sendUserMessageUseCase,
                        clearConversationUseCase = appContainer.clearConversationUseCase,
                        syncCloudConversationsUseCase = appContainer.syncCloudConversationsUseCase,
                        sessionStore = appContainer.sessionStore,
                        voiceController = appContainer.voiceController,
                        fileTransferRepository = appContainer.fileTransferRepository,
                        localFileResolver = appContainer.localFileSourceResolver,
                        attachmentFileGateway = appContainer.attachmentFileGateway,
                        dispatchers = appContainer.dispatchers,
                    )
                },
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            AssistantScreen(
                uiState = uiState,
                onInputTextChanged = viewModel::onInputTextChanged,
                onSendMessage = viewModel::onSendMessage,
                onStopGeneration = viewModel::onStopGeneration,
                onRetryMessage = viewModel::onRetryMessage,
                onVoiceButtonTapped = viewModel::onVoiceButtonTapped,
                onStateSelected = viewModel::onStateSelected,
                onClearLocalSession = viewModel::onClearLocalSession,
                onRefreshHistory = viewModel::refreshCloudConversations,
                onNewConversation = viewModel::onStartNewConversation,
                onOpenConversation = viewModel::onOpenConversation,
                onDeleteCloudConversation = viewModel::onDeleteCloudConversation,
                onAttachmentsSelected = viewModel::onAttachmentsSelected,
                onRemovePendingAttachment = viewModel::onRemovePendingAttachment,
                onClearCompletedAttachments = viewModel::onClearCompletedAttachments,
                onUploadPendingAttachments = viewModel::onUploadPendingAttachments,
                onRetryAttachmentUpload = viewModel::onRetryAttachmentUpload,
                onCancelAttachmentUpload = viewModel::onCancelAttachmentUpload,
                onDismissAttachmentBannerError = viewModel::onDismissAttachmentBannerError,
                onRefreshAttachments = viewModel::refreshConversationAttachments,
                onDownloadAttachment = viewModel::onDownloadAttachment,
                onDownloadedFileOpened = viewModel::onDownloadedFileOpened,
                onViewerUnavailable = viewModel::onViewerUnavailable,
                onRequestDeleteAttachment = viewModel::onRequestDeleteAttachment,
                onDismissDeleteAttachment = viewModel::onDismissDeleteAttachment,
                onConfirmDeleteAttachment = viewModel::onConfirmDeleteAttachment,
                onOpenSettings = {
                    navController.navigate(AriDestination.SETTINGS) {
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(
            route = AriDestination.SETTINGS,
            enterTransition = {
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(280),
                ) + fadeIn(animationSpec = tween(240))
            },
            popExitTransition = {
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = tween(240),
                ) + fadeOut(animationSpec = tween(180))
            },
        ) {
            val viewModel: SettingsViewModel = viewModel(
                factory = singleViewModelFactory {
                    SettingsViewModel(
                        observePreferencesUseCase = appContainer.observePreferencesUseCase,
                        observeConversationUseCase = appContainer.observeConversationUseCase,
                        conversationRepository = appContainer.conversationRepository,
                        updatePreferencesUseCase = appContainer.updatePreferencesUseCase,
                        clearConversationUseCase = appContainer.clearConversationUseCase,
                        syncCloudConversationsUseCase = appContainer.syncCloudConversationsUseCase,
                        backendApi = appContainer.backendApi,
                        sessionStore = appContainer.sessionStore,
                        permissionInspector = appContainer.permissionInspector,
                        deviceInfoProvider = appContainer.deviceInfoProvider,
                    )
                },
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            SettingsScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onThemeModeSelected = viewModel::onThemeModeSelected,
                onAccentSelected = viewModel::onAccentSelected,
                onProviderSelected = viewModel::onProviderSelected,
                onFallbackEnabledChanged = viewModel::onFallbackEnabledChanged,
                onBackendUrlSaved = viewModel::onBackendUrlSaved,
                onCheckBackendHealth = viewModel::onCheckBackendHealth,
                onSignIn = viewModel::onSignIn,
                onSignOut = viewModel::onSignOut,
                onSpeechRateChanged = viewModel::onSpeechRateChanged,
                onSpeechPitchChanged = viewModel::onSpeechPitchChanged,
                onSpokenRepliesChanged = viewModel::onSpokenRepliesChanged,
                onHapticsChanged = viewModel::onHapticsChanged,
                onClearLocalSession = viewModel::onClearLocalSession,
                onDeleteCloudHistory = viewModel::onDeleteCloudHistory,
            )
        }
    }
}
