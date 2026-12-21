package tech.tushardevx01.ari.presentation.assistant.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme

@Composable
fun MessageInputBar(
    text: String,
    canSend: Boolean,
    isListening: Boolean = false,
    onTextChanged: (String) -> Unit,
    onSend: () -> Unit,
    onAttachFiles: () -> Unit,
    onVoiceTap: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = AriTheme.colors
    var isFocused by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (isFocused) colors.accentPrimary.copy(alpha = 0.65f) else colors.border,
        animationSpec = tween(200),
        label = "inputBorderColor",
    )
    val micBgColor by animateColorAsState(
        targetValue = if (isListening) colors.statusListening.copy(alpha = 0.18f) else colors.cardTintBlue,
        animationSpec = tween(180),
        label = "micButtonBg",
    )
    val micTint by animateColorAsState(
        targetValue = if (isListening) colors.statusListening else colors.accentPrimary,
        animationSpec = tween(180),
        label = "micButtonTint",
    )

    val shape = RoundedCornerShape(30.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 6.dp, shape = shape, clip = false)
            .clip(shape)
            .background(colors.surface)
            .border(width = 1.dp, color = borderColor, shape = shape)
            .padding(start = 8.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(colors.surfaceElevated)
                .clickable(role = Role.Button, onClick = onAttachFiles)
                .semantics { contentDescription = "Attach files" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AriIcons.Paperclip,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(17.dp),
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (text.isEmpty()) {
                Text(
                    text = "Ask anything…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textTertiary,
                )
            }
            BasicTextField(
                value = text,
                onValueChange = onTextChanged,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accentPrimary),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(
                    onSend = { if (canSend) onSend() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isFocused = it.isFocused },
            )
        }

        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(micBgColor)
                .clickable(role = Role.Button, onClick = onVoiceTap)
                .semantics {
                    contentDescription = if (isListening) "Stop voice input" else "Voice input"
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isListening) AriIcons.Stop else AriIcons.Microphone,
                contentDescription = null,
                tint = micTint,
                modifier = Modifier.size(17.dp),
            )
        }

        val sendBrush = if (canSend) {
            Brush.linearGradient(colors = listOf(colors.gradientStart, colors.gradientEnd))
        } else {
            Brush.linearGradient(colors = listOf(colors.surfaceSubtle, colors.surfaceSubtle))
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .shadow(elevation = if (canSend) 4.dp else 0.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(sendBrush)
                .clickable(
                    enabled = canSend,
                    role = Role.Button,
                    onClick = onSend,
                )
                .semantics { contentDescription = "Send message" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AriIcons.Send,
                contentDescription = null,
                tint = if (canSend) Color.White else colors.textTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
