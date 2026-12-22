package tech.tushardevx01.ari.presentation.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import tech.tushardevx01.ari.presentation.home.HomeScreen
import tech.tushardevx01.ari.presentation.settings.SettingsScreen
import tech.tushardevx01.ari.presentation.settings.SettingsViewModel
import tech.tushardevx01.ari.presentation.splash.SplashScreen

@Composable
fun AriNavGraph(
    appContainer: AppContainer,
) {
    val navController = rememberNavController()

    // Single shared ViewModel preserves active chat, streaming, history, and attachments across Home <-> Assistant.
    val assistantViewModel: AssistantViewModel = viewModel(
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
                connectivityMonitor = appContainer.connectivityMonitor,
            )
        },
    )
    val assistantUiState by assistantViewModel.uiState.collectAsStateWithLifecycle()

    val navigateToAssistant: () -> Unit = {
        if (navController.currentDestination?.route != AriDestination.ASSISTANT) {
            navController.navigate(AriDestination.ASSISTANT) {
                launchSingleTop = true
            }
        }
    }

    val navigateToSettings: () -> Unit = {
        if (navController.currentDestination?.route != AriDestination.SETTINGS) {
            navController.navigate(AriDestination.SETTINGS) {
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = AriDestination.SPLASH,
        enterTransition = { fadeIn(animationSpec = tween(260)) },
        exitTransition = { fadeOut(animationSpec = tween(220)) },
    ) {
        composable(AriDestination.SPLASH) {
            SplashScreen(
                onFinished = {
                    navController.navigate(AriDestination.HOME) {
                        popUpTo(AriDestination.SPLASH) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(AriDestination.HOME) {
            HomeScreen(
                uiState = assistantUiState,
                onOpenChat = navigateToAssistant,
                onStartNewChat = {
                    if (navController.currentDestination?.route == AriDestination.HOME) {
                        assistantViewModel.onStartNewConversation()
                        navigateToAssistant()
                    }
                },
                onOpenConversation = { conversationId ->
                    if (navController.currentDestination?.route == AriDestination.HOME) {
                        assistantViewModel.onOpenConversation(conversationId)
                        navigateToAssistant()
                    }
                },
                onDeleteCloudConversation = assistantViewModel::onDeleteCloudConversation,
                onRefreshHistory = assistantViewModel::refreshCloudConversations,
                onVoiceButtonTapped = { assistantViewModel.onStartVoiceInput(autoSend = true) },
                onStopVoiceInput = assistantViewModel::onStopVoiceInput,
                onStopVoiceSpeaking = assistantViewModel::onStopVoiceSpeaking,
                onVoicePermissionDenied = assistantViewModel::onVoicePermissionDenied,
                onDismissVoiceError = assistantViewModel::onDismissVoiceError,
                onStateSelected = assistantViewModel::onStateSelected,
                onRefreshAttachments = assistantViewModel::refreshConversationAttachments,
                onAttachmentsSelected = assistantViewModel::onAttachmentsSelected,
                onRemovePendingAttachment = assistantViewModel::onRemovePendingAttachment,
                onClearCompletedAttachments = assistantViewModel::onClearCompletedAttachments,
                onUploadPendingAttachments = assistantViewModel::onUploadPendingAttachments,
                onRetryAttachmentUpload = assistantViewModel::onRetryAttachmentUpload,
                onCancelAttachmentUpload = assistantViewModel::onCancelAttachmentUpload,
                onDismissAttachmentBannerError = assistantViewModel::onDismissAttachmentBannerError,
                onDownloadAttachment = assistantViewModel::onDownloadAttachment,
                onDownloadedFileOpened = assistantViewModel::onDownloadedFileOpened,
                onViewerUnavailable = assistantViewModel::onViewerUnavailable,
                onRequestDeleteAttachment = assistantViewModel::onRequestDeleteAttachment,
                onDismissDeleteAttachment = assistantViewModel::onDismissDeleteAttachment,
                onConfirmDeleteAttachment = assistantViewModel::onConfirmDeleteAttachment,
                onOpenSettings = navigateToSettings,
            )
        }

        composable(
            route = AriDestination.ASSISTANT,
            enterTransition = {
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(260),
                ) + fadeIn(animationSpec = tween(220))
            },
            popExitTransition = {
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = tween(220),
                ) + fadeOut(animationSpec = tween(180))
            },
        ) {
            AssistantScreen(
                uiState = assistantUiState,
                onInputTextChanged = assistantViewModel::onInputTextChanged,
                onSendMessage = assistantViewModel::onSendMessage,
                onStopGeneration = assistantViewModel::onStopGeneration,
                onRetryMessage = assistantViewModel::onRetryMessage,
                onVoiceButtonTapped = { assistantViewModel.onStartVoiceInput(autoSend = true) },
                onStopVoiceInput = assistantViewModel::onStopVoiceInput,
                onStopVoiceSpeaking = assistantViewModel::onStopVoiceSpeaking,
                onVoicePermissionDenied = assistantViewModel::onVoicePermissionDenied,
                onDismissVoiceError = assistantViewModel::onDismissVoiceError,
                onStateSelected = assistantViewModel::onStateSelected,
                onClearLocalSession = assistantViewModel::onClearLocalSession,
                onRefreshHistory = assistantViewModel::refreshCloudConversations,
                onNewConversation = assistantViewModel::onStartNewConversation,
                onOpenConversation = assistantViewModel::onOpenConversation,
                onDeleteCloudConversation = assistantViewModel::onDeleteCloudConversation,
                onAttachmentsSelected = assistantViewModel::onAttachmentsSelected,
                onRemovePendingAttachment = assistantViewModel::onRemovePendingAttachment,
                onClearCompletedAttachments = assistantViewModel::onClearCompletedAttachments,
                onUploadPendingAttachments = assistantViewModel::onUploadPendingAttachments,
                onRetryAttachmentUpload = assistantViewModel::onRetryAttachmentUpload,
                onCancelAttachmentUpload = assistantViewModel::onCancelAttachmentUpload,
                onDismissAttachmentBannerError = assistantViewModel::onDismissAttachmentBannerError,
                onRefreshAttachments = assistantViewModel::refreshConversationAttachments,
                onDownloadAttachment = assistantViewModel::onDownloadAttachment,
                onDownloadedFileOpened = assistantViewModel::onDownloadedFileOpened,
                onViewerUnavailable = assistantViewModel::onViewerUnavailable,
                onRequestDeleteAttachment = assistantViewModel::onRequestDeleteAttachment,
                onDismissDeleteAttachment = assistantViewModel::onDismissDeleteAttachment,
                onConfirmDeleteAttachment = assistantViewModel::onConfirmDeleteAttachment,
                onBack = { navController.popBackStack() },
                onOpenSettings = navigateToSettings,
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
                        fileTransferRepository = appContainer.fileTransferRepository,
                        attachmentFileGateway = appContainer.attachmentFileGateway,
                        dispatchers = appContainer.dispatchers,
                    )
                },
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) {
                viewModel.refreshPermissions()
            }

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
                onDeleteCloudHistory = {
                    viewModel.onDeleteCloudHistory {
                        assistantViewModel.refreshConversationAttachments()
                    }
                },
            )
        }
    }
}
