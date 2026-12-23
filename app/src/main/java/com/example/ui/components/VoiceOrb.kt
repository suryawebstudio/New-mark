package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.core.VoicePhase
import com.example.ui.theme.AetherAmber
import com.example.ui.theme.AetherCobalt
import com.example.ui.theme.AetherCyan
import com.example.ui.theme.AetherEmerald
import com.example.ui.theme.AetherRose
import com.example.ui.theme.AetherViolet
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun VoiceOrb(
    phase: VoicePhase,
    rmsLevel: Float,
    isMuted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "orb_transition")

    val breath by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (phase) {
                    VoicePhase.LISTENING -> 900
                    VoicePhase.THINKING -> 1100
                    VoicePhase.EXECUTING -> 850
                    VoicePhase.SPEAKING -> 700
                    else -> 2400
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breath"
    )

    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (phase) {
                    VoicePhase.EXECUTING -> 2200
                    VoicePhase.THINKING -> 3000
                    VoicePhase.SPEAKING -> 4500
                    else -> 9500
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_spin"
    )

    val smoothRms by animateFloatAsState(
        targetValue = if (phase == VoicePhase.LISTENING) rmsLevel else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 260f),
        label = "orb_rms"
    )

    val (primaryGlow, secondaryGlow) = when {
        isMuted && phase == VoicePhase.IDLE -> MaterialTheme.colorScheme.outline to ObsidianElevated
        phase == VoicePhase.LISTENING -> AetherCyan to AetherCobalt
        phase == VoicePhase.THINKING -> AetherViolet to AetherCobalt
        phase == VoicePhase.EXECUTING -> AetherEmerald to AetherCyan
        phase == VoicePhase.SPEAKING -> AetherCyan to AetherEmerald
        phase == VoicePhase.AWAITING_CONFIRMATION -> AetherAmber to AetherViolet
        phase == VoicePhase.ERROR -> AetherRose to AetherViolet
        else -> AetherCobalt to AetherCyan
    }

    val icon = when {
        isMuted && phase == VoicePhase.IDLE -> Icons.Rounded.MicOff
        phase == VoicePhase.LISTENING -> Icons.Rounded.GraphicEq
        phase == VoicePhase.THINKING -> Icons.Rounded.AutoAwesome
        phase == VoicePhase.EXECUTING -> Icons.Rounded.Stop
        phase == VoicePhase.SPEAKING -> Icons.Rounded.GraphicEq
        phase == VoicePhase.AWAITING_CONFIRMATION -> Icons.Rounded.Security
        phase == VoicePhase.ERROR -> Icons.Rounded.PriorityHigh
        else -> Icons.Rounded.Mic
    }

    val description = when (phase) {
        VoicePhase.IDLE -> if (isMuted) "Microphone muted. Tap to unmute and listen" else "Tap to speak to Aether"
        VoicePhase.LISTENING -> "Listening. Tap to pause"
        VoicePhase.THINKING -> "Thinking. Tap to cancel"
        VoicePhase.EXECUTING -> "Executing task. Tap to stop"
        VoicePhase.SPEAKING -> "Speaking. Tap to interrupt and listen"
        VoicePhase.AWAITING_CONFIRMATION -> "Awaiting confirmation for sensitive action"
        VoicePhase.ERROR -> "Error occurred. Tap to retry"
    }

    Box(
        modifier = modifier
            .size(224.dp)
            .clip(CircleShape)
            .testTag("voice_orb_button")
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true, color = primaryGlow),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val dynamicScale = breath + (smoothRms * 0.14f)

            // Outer ambient radial halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = if (phase == VoicePhase.IDLE) 0.20f else 0.34f),
                        secondaryGlow.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = (maxR * dynamicScale).coerceAtMost(maxR)
                ),
                radius = maxR,
                center = center
            )

            // Reactive outer waveform ring nodes
            val ringRadius = maxR * 0.72f * (0.97f + smoothRms * 0.12f)
            drawCircle(
                color = primaryGlow.copy(alpha = 0.24f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // Rotating harmonic arc segments
            rotate(degrees = spin, pivot = center) {
                val arcDiameter = maxR * 1.56f
                val topLeft = Offset(center.x - arcDiameter / 2f, center.y - arcDiameter / 2f)
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(Color.Transparent, primaryGlow, secondaryGlow, Color.Transparent),
                        center = center
                    ),
                    startAngle = 0f,
                    sweepAngle = if (phase == VoicePhase.THINKING || phase == VoicePhase.EXECUTING) 200f else 120f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(arcDiameter, arcDiameter),
                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Counter-rotating dashed orbit ticks
            rotate(degrees = -spin * 0.55f, pivot = center) {
                val dots = 12
                val dotRadius = maxR * 0.84f
                for (i in 0 until dots) {
                    val angleRad = (i * (360f / dots)) * (PI / 180.0)
                    val dx = center.x + (cos(angleRad) * dotRadius).toFloat()
                    val dy = center.y + (sin(angleRad) * dotRadius).toFloat()
                    drawCircle(
                        color = primaryGlow.copy(alpha = if (i % 3 == 0) 0.65f else 0.22f),
                        radius = if (i % 3 == 0) 2.5.dp.toPx() else 1.5.dp.toPx(),
                        center = Offset(dx, dy)
                    )
                }
            }

            // Core glass sphere
            val coreRadius = maxR * 0.50f * (0.98f + smoothRms * 0.08f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = 0.36f),
                        secondaryGlow.copy(alpha = 0.24f),
                        ObsidianVoid.copy(alpha = 0.94f)
                    ),
                    center = Offset(center.x - coreRadius * 0.2f, center.y - coreRadius * 0.25f),
                    radius = coreRadius * 1.2f
                ),
                radius = coreRadius,
                center = center
            )

            // Crisp luminous inner border
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = 0.88f),
                        secondaryGlow.copy(alpha = 0.40f),
                        primaryGlow.copy(alpha = 0.18f)
                    ),
                    start = Offset(center.x - coreRadius, center.y - coreRadius),
                    end = Offset(center.x + coreRadius, center.y + coreRadius)
                ),
                radius = coreRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
        }

        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isMuted && phase == VoicePhase.IDLE) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onBackground
            },
            modifier = Modifier.size(38.dp)
        )
    }
}
