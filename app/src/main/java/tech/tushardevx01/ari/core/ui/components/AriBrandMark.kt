package tech.tushardevx01.ari.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import tech.tushardevx01.ari.core.ui.theme.AriTheme

/**
 * Geometric aperture mark for ARI — clean vector arcs and a central node
 * matching the launcher icon.
 */
@Composable
fun AriBrandMark(
    modifier: Modifier = Modifier,
    rotationDegrees: Float = 0f,
    coreScale: Float = 1f,
) {
    val colors = AriTheme.colors
    Canvas(modifier = modifier) {
        val minDim = size.minDimension
        val strokeWidth = minDim * 0.068f
        val outerInset = strokeWidth * 1.2f
        val outerDiameter = minDim - outerInset * 2f
        val topLeft = Offset(outerInset, outerInset)
        val arcSize = Size(outerDiameter, outerDiameter)

        rotate(degrees = rotationDegrees) {
            drawArc(
                color = colors.accentPrimary,
                startAngle = -50f,
                sweepAngle = 250f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
            drawArc(
                color = colors.accentSecondary,
                startAngle = 225f,
                sweepAngle = 55f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }

        drawCircle(
            color = colors.accentPrimary.copy(alpha = 0.28f),
            radius = minDim * 0.26f,
            style = Stroke(width = strokeWidth * 0.55f),
        )

        drawCircle(
            color = colors.accentPrimary,
            radius = minDim * 0.11f * coreScale,
        )
    }
}
