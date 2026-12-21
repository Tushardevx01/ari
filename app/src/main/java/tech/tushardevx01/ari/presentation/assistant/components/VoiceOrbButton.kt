package tech.tushardevx01.ari.presentation.assistant.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tech.tushardevx01.ari.core.ui.icons.AriIcons
import tech.tushardevx01.ari.core.ui.theme.AriTheme
import tech.tushardevx01.ari.domain.model.AssistantState

@Composable
fun VoiceOrbButton(
    state: AssistantState,
    hapticsEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 152.dp,
) {
    val colors = AriTheme.colors
    val haptics = LocalHapticFeedback.current

    val stateColor by animateColorAsState(
        targetValue = when (state) {
            AssistantState.IDLE -> colors.accentPrimary
            AssistantState.LISTENING -> colors.statusListening
            AssistantState.THINKING -> colors.statusThinking
            AssistantState.SPEAKING -> colors.statusSpeaking
        },
        animationSpec = tween(durationMillis = 360),
        label = "voiceOrbColor",
    )

    val transition = rememberInfiniteTransition(label = "voiceOrbMotion")

    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )

    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )

    val orbit by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbit",
    )

    val wave by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "wave",
    )

    val interactionSource = remember { MutableInteractionSource() }
    val coreFraction = 0.62f
    val coreSize = size * coreFraction
    val iconSize = (coreSize.value * 0.34f).dp

    Box(
        modifier = modifier
            .size(size)
            .semantics {
                contentDescription = "Voice button, state ${state.displayLabel}."
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val radius = this.size.minDimension / 2f
            val coreRadius = radius * coreFraction

            // Soft luminous atmosphere backdrop around the sphere
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        stateColor.copy(alpha = if (colors.isDark) 0.24f else 0.20f),
                        colors.accentSecondary.copy(alpha = if (colors.isDark) 0.08f else 0.06f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
            )

            when (state) {
                AssistantState.IDLE -> {
                    drawCircle(
                        color = stateColor.copy(alpha = 0.10f + 0.06f * breath),
                        radius = coreRadius + radius * (0.09f + 0.05f * breath),
                    )
                    drawCircle(
                        color = stateColor.copy(alpha = 0.26f + 0.12f * breath),
                        radius = coreRadius + radius * 0.06f,
                        style = Stroke(width = 1.25.dp.toPx()),
                    )
                }

                AssistantState.LISTENING -> {
                    val rippleRadius = coreRadius + (radius * 0.36f * pulse)
                    drawCircle(
                        color = stateColor.copy(alpha = (1f - pulse) * 0.42f),
                        radius = rippleRadius,
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                    val secondaryPulse = (pulse + 0.45f) % 1f
                    drawCircle(
                        color = stateColor.copy(alpha = (1f - secondaryPulse) * 0.24f),
                        radius = coreRadius + (radius * 0.36f * secondaryPulse),
                        style = Stroke(width = 1.1.dp.toPx()),
                    )
                }

                AssistantState.THINKING -> {
                    val arcDiameter = (coreRadius + radius * 0.14f) * 2f
                    val arcTopLeft = Offset(
                        x = center.x - arcDiameter / 2f,
                        y = center.y - arcDiameter / 2f,
                    )
                    rotate(degrees = orbit) {
                        drawArc(
                            color = stateColor,
                            startAngle = 0f,
                            sweepAngle = 92f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = Size(arcDiameter, arcDiameter),
                            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = colors.accentSecondary.copy(alpha = 0.55f),
                            startAngle = 180f,
                            sweepAngle = 68f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = Size(arcDiameter, arcDiameter),
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }

                AssistantState.SPEAKING -> {
                    drawCircle(
                        color = stateColor.copy(alpha = 0.18f + 0.12f * wave),
                        radius = coreRadius + radius * (0.08f + 0.14f * wave),
                    )
                    drawCircle(
                        color = stateColor.copy(alpha = 0.48f - 0.18f * wave),
                        radius = coreRadius + radius * (0.14f + 0.18f * wave),
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                }
            }

            // Frosted luminous spherical glass core matching the reference centerpiece
            val sphereHighlight = Offset(
                x = center.x - coreRadius * 0.32f,
                y = center.y - coreRadius * 0.34f,
            )
            val sphereColors = if (colors.isDark) {
                listOf(
                    colors.surfaceSubtle.copy(alpha = 0.98f),
                    colors.cardTintBlue.copy(alpha = 0.96f),
                    stateColor.copy(alpha = if (state == AssistantState.IDLE) 0.24f else 0.38f),
                )
            } else {
                listOf(
                    Color.White,
                    Color(0xFFD6ECFF),
                    Color(0xFF9ED4FF),
                )
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = sphereColors,
                    center = sphereHighlight,
                    radius = coreRadius * 1.45f,
                ),
                radius = coreRadius,
            )
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (colors.isDark) 0.24f else 0.85f),
                        stateColor.copy(alpha = if (state == AssistantState.IDLE) 0.42f else 0.82f),
                    ),
                ),
                radius = coreRadius,
                style = Stroke(width = 1.6.dp.toPx()),
            )
        }

        Box(
            modifier = Modifier
                .size(coreSize)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = stateColor),
                    role = Role.Button,
                    onClick = {
                        if (hapticsEnabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onClick()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            val iconTint = if (colors.isDark) {
                if (state == AssistantState.IDLE) colors.textPrimary else stateColor
            } else {
                colors.gradientStart
            }
            when (state) {
                AssistantState.SPEAKING -> {
                    SpeakingBarsIndicator(
                        color = iconTint,
                        progress = wave,
                        modifier = Modifier.size(iconSize),
                    )
                }

                AssistantState.THINKING -> {
                    ThinkingDotsIndicator(
                        color = iconTint,
                        progress = orbit / 360f,
                        modifier = Modifier.size(iconSize),
                    )
                }

                AssistantState.LISTENING -> {
                    Icon(
                        imageVector = AriIcons.Microphone,
                        contentDescription = null,
                        tint = stateColor,
                        modifier = Modifier.size(iconSize),
                    )
                }

                AssistantState.IDLE -> {
                    Icon(
                        imageVector = AriIcons.Sparkles,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeakingBarsIndicator(
    color: Color,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val barCount = 4
        val spacing = size.width / (barCount + 1f)
        val strokeWidth = (size.width * 0.11f).coerceIn(1.8.dp.toPx(), 3.2.dp.toPx())
        val amplitudes = listOf(0.45f, 0.9f, 0.65f, 0.85f)
        for (i in 0 until barCount) {
            val phase = ((progress + i * 0.23f) % 1f)
            val heightFactor = 0.28f + amplitudes[i] * 0.68f * (1f - kotlin.math.abs(phase * 2f - 1f))
            val halfHeight = (size.height * heightFactor) / 2f
            val x = spacing * (i + 1)
            drawLine(
                color = color,
                start = Offset(x, center.y - halfHeight),
                end = Offset(x, center.y + halfHeight),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun ThinkingDotsIndicator(
    color: Color,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val count = 3
        val spacing = size.width / (count + 1f)
        val baseRadius = 2.5.dp.toPx()
        for (i in 0 until count) {
            val distance = kotlin.math.abs(((progress * count) % count) - i)
            val active = (1f - distance.coerceIn(0f, 1f))
            drawCircle(
                color = color.copy(alpha = 0.35f + 0.65f * active),
                radius = baseRadius * (0.85f + 0.45f * active),
                center = Offset(spacing * (i + 1), center.y),
            )
        }
    }
}
