package tech.tushardevx01.ari.presentation.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
    val markScale = remember { Animatable(0.82f) }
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AriBrandMark(
                modifier = Modifier
                    .size(84.dp)
                    .scale(markScale.value)
                    .alpha(markAlpha.value),
                rotationDegrees = markRotation.value,
            )

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "ARI",
                style = MaterialTheme.typography.displaySmall,
                color = colors.textPrimary,
                modifier = Modifier.alpha(textAlpha.value),
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "PERSONAL AI ASSISTANT",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textTertiary,
                modifier = Modifier.alpha(textAlpha.value),
            )

            Spacer(modifier = Modifier.height(36.dp))

            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(colors.border)
                    .alpha(textAlpha.value),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(barProgress.value)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(colors.accentPrimary),
                )
            }
        }
    }
}
