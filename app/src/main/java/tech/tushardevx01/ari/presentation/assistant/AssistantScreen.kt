package tech.tushardevx01.ari.presentation.assistant

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import tech.tushardevx01.ari.core.ui.components.AriBrandMark
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.AssistantState
import tech.tushardevx01.ari.presentation.assistant.components.MessageInputBar
import tech.tushardevx01.ari.presentation.assistant.components.MessageList
import tech.tushardevx01.ari.presentation.assistant.components.StateIndicatorRow
import tech.tushardevx01.ari.presentation.assistant.components.VoiceOrbButton

@Composable
fun AssistantScreen(
    uiState: AssistantUiState,
    onInputTextChanged: (String) -> Unit,
    onSendMessage: () -> Unit,
    onVoiceButtonTapped: () -> Unit,
    onStateSelected: (AssistantState) -> Unit,
    onClearConversation: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = AriTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        AssistantTopBar(
            assistantState = uiState.assistantState,
            showClear = uiState.hasMessages,
            onClear = onClearConversation,
            onOpenSettings = onOpenSettings,
        )

        HorizontalDivider(color = colors.border.copy(alpha = 0.65f), thickness = 1.dp)

        AnimatedContent(
            targetState = uiState.hasMessages,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "assistantBody",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { hasMessages ->
            if (hasMessages) {
                ActiveConversationContent(
                    uiState = uiState,
                    onVoiceButtonTapped = onVoiceButtonTapped,
                    onStateSelected = onStateSelected,
                )
            } else {
                EmptyAssistantStage(
                    uiState = uiState,
                    onVoiceButtonTapped = onVoiceButtonTapped,
                    onStateSelected = onStateSelected,
                )
            }
        }

        MessageInputBar(
            text = uiState.inputText,
            canSend = uiState.canSendMessage,
            onTextChanged = onInputTextChanged,
            onSend = onSendMessage,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun AssistantTopBar(
    assistantState: AssistantState,
    showClear: Boolean,
    onClear: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = AriTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AriBrandMark(modifier = Modifier.size(28.dp))
            Column {
                Text(
                    text = "ARI",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "${assistantState.displayLabel} · Local",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showClear) {
                TopBarIconButton(
                    icon = AriIcons.Trash,
                    contentDescription = "Clear conversation",
                    onClick = onClear,
                )
            }
            TopBarIconButton(
                icon = AriIcons.Settings,
                contentDescription = "Open settings",
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun TopBarIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = AriTheme.colors
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(colors.surface)
            .border(width = 1.dp, color = colors.border, shape = CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun EmptyAssistantStage(
    uiState: AssistantUiState,
    onVoiceButtonTapped: () -> Unit,
    onStateSelected: (AssistantState) -> Unit,
) {
    val colors = AriTheme.colors

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = when (uiState.assistantState) {
                    AssistantState.IDLE -> "Ready when you are"
                    AssistantState.LISTENING -> "Listening"
                    AssistantState.THINKING -> "Thinking"
                    AssistantState.SPEAKING -> "Speaking"
                },
                style = MaterialTheme.typography.headlineMedium,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = uiState.assistantState.statusDetail,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(modifier = Modifier.height(40.dp))

        VoiceOrbButton(
            state = uiState.assistantState,
            hapticsEnabled = uiState.hapticsEnabled,
            onClick = onVoiceButtonTapped,
            size = 164.dp,
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Tap the orb to cycle voice states",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textTertiary,
        )

        Spacer(modifier = Modifier.height(28.dp))

        StateIndicatorRow(
            selectedState = uiState.assistantState,
            onStateSelected = onStateSelected,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

@Composable
private fun ActiveConversationContent(
    uiState: AssistantUiState,
    onVoiceButtonTapped: () -> Unit,
    onStateSelected: (AssistantState) -> Unit,
) {
    val colors = AriTheme.colors

    Column(modifier = Modifier.fillMaxSize()) {
        MessageList(
            messages = uiState.messages,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        HorizontalDivider(color = colors.border.copy(alpha = 0.55f), thickness = 1.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                VoiceOrbButton(
                    state = uiState.assistantState,
                    hapticsEnabled = uiState.hapticsEnabled,
                    onClick = onVoiceButtonTapped,
                    size = 64.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = uiState.assistantState.displayLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = uiState.assistantState.statusDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textTertiary,
                    )
                }
            }

            StateIndicatorRow(
                selectedState = uiState.assistantState,
                onStateSelected = onStateSelected,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}
