package tech.tushardevx01.ari.presentation.assistant.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.ConversationMessage
import tech.tushardevx01.ari.domain.model.MessageAuthor
import tech.tushardevx01.ari.domain.model.MessageDeliveryState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MessageList(
    messages: List<ConversationMessage>,
    onRetry: (prompt: String, failedMessageId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val lastContentLength = messages.lastOrNull()?.content?.length ?: 0
    LaunchedEffect(messages.size, lastContentLength) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(items = messages, key = { it.id }) { message ->
            val formattedTime = timeFormatter.format(Date(message.timestampEpochMillis))
            when (message.author) {
                MessageAuthor.USER -> UserMessageBubble(
                    content = message.content,
                    timestamp = formattedTime,
                    deliveryState = message.deliveryState,
                )

                MessageAuthor.ASSISTANT -> AssistantMessageBubble(
                    message = message,
                    timestamp = formattedTime,
                    onRetry = onRetry,
                )

                MessageAuthor.SYSTEM -> SystemNoticeCard(
                    content = message.content,
                    timestamp = formattedTime,
                )
            }
        }
    }
}

@Composable
private fun UserMessageBubble(
    content: String,
    timestamp: String,
    deliveryState: MessageDeliveryState,
) {
    val colors = AriTheme.colors
    val shape = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = 20.dp,
        bottomEnd = 6.dp,
    )
    val subtitle = when (deliveryState) {
        MessageDeliveryState.LOCAL_ONLY -> "You · $timestamp · Local"
        else -> "You · $timestamp"
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 304.dp)
                .shadow(elevation = 6.dp, shape = shape, clip = false)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(colors.gradientStart, colors.gradientEnd),
                    ),
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = content,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textTertiary,
            modifier = Modifier.padding(top = 5.dp, end = 4.dp),
        )
    }
}

@Composable
private fun AssistantMessageBubble(
    message: ConversationMessage,
    timestamp: String,
    onRetry: (prompt: String, failedMessageId: String) -> Unit,
) {
    val colors = AriTheme.colors
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember(message.id) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }

    val isFailed = message.deliveryState == MessageDeliveryState.FAILED
    val isStreaming = message.deliveryState == MessageDeliveryState.STREAMING
    val shape = RoundedCornerShape(
        topStart = 6.dp,
        topEnd = 20.dp,
        bottomStart = 20.dp,
        bottomEnd = 20.dp,
    )
    val borderColor = if (isFailed) colors.danger.copy(alpha = 0.55f) else colors.border
    val providerLabel = message.providerId?.replaceFirstChar { it.uppercase() } ?: "ARI"

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
    ) {
        Row(
            modifier = Modifier.padding(bottom = 6.dp, start = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .shadow(elevation = 3.dp, shape = CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(colors.gradientStart, colors.gradientEnd),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AriIcons.Sparkles,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }

            Text(
                text = "ARI",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isFailed) colors.danger.copy(alpha = 0.14f) else colors.cardTintBlue)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = if (!message.model.isNullOrBlank()) {
                        "$providerLabel · ${message.model}"
                    } else {
                        providerLabel
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isFailed) colors.danger else colors.accentPrimary,
                )
            }
        }

        Column(
            modifier = Modifier
                .widthIn(max = 318.dp)
                .shadow(elevation = 4.dp, shape = shape, clip = false)
                .clip(shape)
                .background(colors.surface)
                .border(width = 1.dp, color = borderColor, shape = shape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isStreaming) {
                val pulse = rememberInfiniteTransition(label = "streamCursor")
                val cursorAlpha by pulse.animateFloat(
                    initialValue = 0.25f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 520),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "cursorAlpha",
                )
                Text(
                    text = "${message.content} ▍",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    modifier = Modifier.alpha(if (message.content.isEmpty()) cursorAlpha else 1f),
                )
            } else {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isFailed) colors.textSecondary else colors.textPrimary,
                )
            }

            if (isFailed && message.retryPrompt != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(colors.cardTintBlue)
                        .border(1.dp, colors.accentPrimary.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .clickable { onRetry(message.retryPrompt, message.id) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = AriIcons.Refresh,
                        contentDescription = null,
                        tint = colors.accentPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Retry",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accentPrimary,
                    )
                }
            }
        }

        val statusSuffix = when {
            isStreaming -> "Streaming…"
            isFailed -> message.errorCode?.lowercase()?.replace('_', ' ') ?: "Failed"
            else -> timestamp
        }
        Row(
            modifier = Modifier.padding(top = 5.dp, start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = statusSuffix,
                style = MaterialTheme.typography.bodySmall,
                color = if (isFailed) colors.danger else colors.textTertiary,
            )

            if (!isStreaming && message.content.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button) {
                            clipboard.setText(AnnotatedString(message.content))
                            copied = true
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (copied) AriIcons.Check else AriIcons.Copy,
                        contentDescription = "Copy response",
                        tint = if (copied) colors.success else colors.textTertiary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (copied) "Copied" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copied) colors.success else colors.textTertiary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemNoticeCard(
    content: String,
    timestamp: String,
) {
    val colors = AriTheme.colors
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(elevation = 2.dp, shape = shape, clip = false)
            .clip(shape)
            .background(colors.surface)
            .border(width = 1.dp, color = colors.border, shape = shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.cardTintCyan),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AriIcons.Info,
                contentDescription = null,
                tint = colors.accentPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = "STATUS · $timestamp",
                style = MaterialTheme.typography.labelSmall,
                color = colors.accentPrimary,
            )
            Text(
                text = content,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
        }
    }
}
