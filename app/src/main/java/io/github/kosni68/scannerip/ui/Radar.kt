package io.github.kosni68.scannerip.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Angle d'or : répartit les points des appareils trouvés sans qu'ils se chevauchent. */
private const val GOLDEN_ANGLE = 2.39996323

/**
 * Écran de radar : cercles, appareils trouvés ([blips]) et, pendant le scan
 * ([active]), un balayage qui tourne.
 */
@Composable
fun Radar(active: Boolean, blips: Int, color: Color, modifier: Modifier = Modifier) {
    if (!active) {
        Canvas(modifier) { drawRadar(color, blips, sweep = null, pulse = 0f) }
        return
    }
    val transition = rememberInfiniteTransition(label = "radar")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "sweep",
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "pulse",
    )
    Canvas(modifier) { drawRadar(color, blips, sweep, pulse) }
}

private fun DrawScope.drawRadar(color: Color, blips: Int, sweep: Float?, pulse: Float) {
    val radius = size.minDimension / 2
    val stroke = (radius / 40f).coerceAtLeast(1f)
    for (ring in 1..3) {
        drawCircle(color.copy(alpha = 0.22f + 0.06f * ring), radius = radius * ring / 3f, style = Stroke(stroke))
    }
    drawLine(color.copy(alpha = 0.18f), Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), stroke)
    drawLine(color.copy(alpha = 0.18f), Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), stroke)
    if (sweep != null) {
        rotate(sweep) {
            drawCircle(
                Brush.sweepGradient(
                    0f to Color.Transparent,
                    0.7f to Color.Transparent,
                    1f to color.copy(alpha = 0.45f),
                    center = center,
                ),
                radius = radius,
            )
            drawLine(color, center, Offset(center.x + radius, center.y), stroke * 1.6f, StrokeCap.Round)
        }
    }
    val dot = (radius / 14f).coerceAtLeast(2f)
    for (i in 0 until blips.coerceAtMost(40)) {
        val angle = i * GOLDEN_ANGLE
        // Distance croissante, sans atteindre le bord ni le centre.
        val distance = radius * (0.25f + 0.65f * sqrt((i + 1f) / 41f))
        val position = Offset(
            center.x + (distance * cos(angle)).toFloat(),
            center.y + (distance * sin(angle)).toFloat(),
        )
        drawCircle(color.copy(alpha = 0.25f), radius = dot * (1.8f + pulse * 0.6f), center = position)
        drawCircle(color, radius = dot, center = position)
    }
    drawCircle(color, radius = dot * 1.3f)
}
