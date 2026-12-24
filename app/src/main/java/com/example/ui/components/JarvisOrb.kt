package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed

/**
 * Lightweight animated Jarvis presence orb (v3.0 Phase 7).
 * Reacts visually to IDLE / LISTENING / THINKING / SPEAKING / WORKING.
 * Honest non-sentience indicator — represents real local engine/automation state.
 */
@Composable
fun JarvisOrb(
    state: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val normState = state.uppercase()
    val tint = when (normState) {
        "LISTENING" -> SignalGreen
        "THINKING" -> SignalAmber
        "SPEAKING" -> SignalCyan
        "WORKING" -> SignalCyan
        "ERROR", "STOPPED" -> SignalRed
        else -> SignalCyan
    }
    val durationMs = when (normState) {
        "LISTENING", "SPEAKING" -> 700
        "THINKING", "WORKING" -> 950
        else -> 2200
    }
    val infinite = rememberInfiniteTransition(label = "jarvis_orb")
    val pulse by infinite.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "jarvis_orb_pulse",
    )

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "Jarvis state: $normState" },
    ) {
        val radius = this.size.minDimension / 2f
        val outerRadius = radius * (0.68f + 0.28f * pulse)
        drawCircle(
            color = tint.copy(alpha = 0.22f * pulse),
            radius = outerRadius,
        )
        drawCircle(
            color = tint.copy(alpha = 0.65f),
            radius = radius * 0.74f,
            style = Stroke(width = radius * 0.12f),
        )
        drawCircle(
            color = tint.copy(alpha = 0.92f),
            radius = radius * (0.34f + 0.1f * pulse),
        )
    }
}
