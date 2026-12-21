package tech.tushardevx01.ari.presentation.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tech.tushardevx01.ari.core.ui.components.AriBrandMark
import tech.tushardevx01.ari.core.ui.theme.AriTheme

@Composable
fun SplashScreen(
    onFinished: () -> Unit,
) {
    val colors = AriTheme.colors
    val markScale = remember { Animatable(0.84f) }
    val markAlpha = remember { Animatable(0f) }
    val markRotation = remember { Animatable(-28f) }
    val textAlpha = remember { Animatable(0f) }
    val barProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            markAlpha.animateTo(1f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }
        launch {
            markScale.animateTo(1f, tween(durationMillis = 620, easing = FastOutSlowInEasing))
        }
        launch {
            markRotation.animateTo(0f, tween(durationMillis = 820, easing = FastOutSlowInEasing))
        }
        launch {
            delay(180)
            textAlpha.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        }
        launch {
            delay(140)
            barProgress.animateTo(1f, tween(durationMillis = 900, easing = LinearEasing))
        }
        delay(1180)
        onFinished()
    }

    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(
            colors.backgroundGlowTop,
            colors.background,
            colors.background,
        ),
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(164.dp)
                    .scale(markScale.value)
                    .alpha(markAlpha.value),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.accentPrimary.copy(alpha = if (colors.isDark) 0.24f else 0.20f),
                                colors.accentSecondary.copy(alpha = if (colors.isDark) 0.10f else 0.08f),
                                colors.background.copy(alpha = 0f),
                            ),
                        ),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .shadow(elevation = 10.dp, shape = CircleShape, clip = false)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(1.dp, colors.border, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    AriBrandMark(
                        modifier = Modifier.size(62.dp),
                        rotationDegrees = markRotation.value,
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "ARI",
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                modifier = Modifier.alpha(textAlpha.value),
            )

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .alpha(textAlpha.value)
                    .clip(RoundedCornerShape(50))
                    .background(colors.cardTintBlue)
                    .border(1.dp, colors.border, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "YOUR PERSONAL AI COMPANION",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accentPrimary,
                )
            }

            Spacer(modifier = Modifier.height(34.dp))

            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(colors.surfaceSubtle)
                    .alpha(textAlpha.value),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(barProgress.value)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(colors.gradientStart, colors.gradientEnd),
                            ),
                        ),
                )
            }
        }
    }
}
