package tech.tushardevx01.ari.presentation.assistant.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.AssistantState

@Composable
fun StateIndicatorRow(
    selectedState: AssistantState,
    onStateSelected: (AssistantState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AriTheme.colors

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AssistantState.entries.forEach { state ->
            val isSelected = state == selectedState
            val dotColor = when (state) {
                AssistantState.IDLE -> colors.statusIdle
                AssistantState.LISTENING -> colors.statusListening
                AssistantState.THINKING -> colors.statusThinking
                AssistantState.SPEAKING -> colors.statusSpeaking
            }
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) colors.surfaceElevated else colors.background,
                animationSpec = tween(220),
                label = "statePillBg",
            )
            val borderColor by animateColorAsState(
                targetValue = if (isSelected) colors.borderStrong else colors.border,
                animationSpec = tween(220),
                label = "statePillBorder",
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) colors.textPrimary else colors.textTertiary,
                animationSpec = tween(220),
                label = "statePillText",
            )

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(bgColor)
                    .border(width = 1.dp, color = borderColor, shape = RoundedCornerShape(50))
                    .clickable { onStateSelected(state) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) dotColor else colors.textTertiary.copy(alpha = 0.5f)),
                )
                Text(
                    text = state.displayLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = textColor,
                )
            }
        }
    }
}
