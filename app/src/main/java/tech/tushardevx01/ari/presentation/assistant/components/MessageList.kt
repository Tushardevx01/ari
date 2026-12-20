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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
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
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = 18.dp,
        bottomEnd = 4.dp,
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
                .widthIn(max = 300.dp)
                .clip(shape)
                .background(colors.userBubble)
                .border(width = 1.dp, color = colors.border, shape = shape)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            Text(
                text = content,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textTertiary,
            modifier = Modifier.padding(top = 4.dp, end = 4.dp),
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
    val isFailed = message.deliveryState == MessageDeliveryState.FAILED
    val isStreaming = message.deliveryState == MessageDeliveryState.STREAMING
    val shape = RoundedCornerShape(
        topStart = 4.dp,
        topEnd = 18.dp,
        bottomStart = 18.dp,
        bottomEnd = 18.dp,
    )
    val borderColor = if (isFailed) colors.danger.copy(alpha = 0.55f) else colors.border
    val providerLabel = message.providerId?.replaceFirstChar { it.uppercase() } ?: "ARI"

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
    ) {
        Row(
            modifier = Modifier.padding(bottom = 4.dp, start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = providerLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (isFailed) colors.danger else colors.accentPrimary,
            )
            if (!message.model.isNullOrBlank()) {
                Text(
                    text = "· ${message.model}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary,
                )
            }
        }

        Column(
            modifier = Modifier
                .widthIn(max = 312.dp)
                .clip(shape)
                .background(colors.surface)
                .border(width = 1.dp, color = borderColor, shape = shape)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(50))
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
        Text(
            text = statusSuffix,
            style = MaterialTheme.typography.bodySmall,
            color = if (isFailed) colors.danger else colors.textTertiary,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
        )
    }
}

@Composable
private fun SystemNoticeCard(
    content: String,
    timestamp: String,
) {
    val colors = AriTheme.colors
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.systemNoticeBg)
            .border(width = 1.dp, color = colors.border, shape = shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = AriIcons.Info,
            contentDescription = null,
            tint = colors.accentPrimary,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp),
        )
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
