package com.example.budsai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.budsai.viewmodel.WakeActivationStage
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse
import kotlin.math.abs

@Composable
fun GlassSurfaceCard(
    modifier: Modifier = Modifier,
    highlightAccent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val borderBrush = if (highlightAccent) {
        Brush.linearGradient(listOf(cs.primary.copy(alpha = 0.65f), cs.secondary.copy(alpha = 0.45f)))
    } else {
        Brush.linearGradient(listOf(cs.outline.copy(alpha = 0.85f), cs.outlineVariant.copy(alpha = 0.55f)))
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = cs.surface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, borderBrush),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint
            )
        }
    }
}

@Composable
fun AcousticMicOrb(
    isListening: Boolean,
    isSpeaking: Boolean,
    rmsNormalized: Float,
    lowPowerMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isWakeArmed: Boolean = false,
    activationStage: WakeActivationStage = WakeActivationStage.IDLE
) {
    val cs = MaterialTheme.colorScheme
    val clampedRms = rmsNormalized.coerceIn(0f, 1f)
    val smoothedRms by animateFloatAsState(
        targetValue = when {
            isListening -> clampedRms
            activationStage == WakeActivationStage.WAKE_DETECTED -> 0.85f
            activationStage == WakeActivationStage.CONFIRMING_VOICE -> 0.55f
            isWakeArmed -> clampedRms
            else -> 0f
        },
        animationSpec = tween(durationMillis = 100),
        label = "rms_smooth"
    )

    val isIlluminated = isListening || isSpeaking ||
        activationStage == WakeActivationStage.WAKE_DETECTED ||
        activationStage == WakeActivationStage.CONFIRMING_VOICE ||
        activationStage == WakeActivationStage.PROCESSING_COMMAND

    val phase = if (!lowPowerMotion && isIlluminated) {
        val transition = rememberInfiniteTransition(label = "orb_pulse")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1300, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "ring_phase"
        )
        animated
    } else {
        0f
    }

    val targetRingColor = when (activationStage) {
        WakeActivationStage.WAKE_DETECTED -> EmeraldPulse
        WakeActivationStage.CONFIRMING_VOICE -> cs.secondary
        WakeActivationStage.LISTENING_COMMAND -> cs.primary
        WakeActivationStage.PROCESSING_COMMAND -> cs.secondary
        WakeActivationStage.SUCCEEDED -> EmeraldPulse
        WakeActivationStage.FAILED -> AmberNotice
        WakeActivationStage.IDLE -> when {
            isListening -> cs.primary
            isSpeaking -> cs.secondary
            isWakeArmed -> EmeraldPulse
            else -> cs.primary
        }
    }
    val activeColor by animateColorAsState(
        targetValue = targetRingColor,
        animationSpec = tween(260),
        label = "orb_ring_color"
    )

    Box(
        modifier = modifier.size(164.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.30f

            if (isIlluminated) {
                val outerRadius = baseRadius + (size.minDimension * 0.20f * (0.35f + 0.65f * phase))
                drawCircle(
                    color = activeColor.copy(alpha = (1f - phase) * 0.38f),
                    radius = outerRadius,
                    center = center
                )
            }

            if (smoothedRms > 0.01f || isWakeArmed) {
                val audioDrivenRadius = baseRadius + (size.minDimension * 0.16f * smoothedRms) +
                    if (isWakeArmed) 6.dp.toPx() else 0f
                drawCircle(
                    color = activeColor.copy(alpha = if (smoothedRms > 0.02f) 0.28f else 0.12f),
                    radius = audioDrivenRadius,
                    center = center
                )
            } else {
                drawCircle(
                    color = activeColor.copy(alpha = 0.09f),
                    radius = baseRadius + 14.dp.toPx(),
                    center = center
                )
            }
        }

        val orbGradient = when (activationStage) {
            WakeActivationStage.WAKE_DETECTED,
            WakeActivationStage.SUCCEEDED -> listOf(EmeraldPulse, cs.primary)
            WakeActivationStage.FAILED -> listOf(AmberNotice, cs.error)
            WakeActivationStage.PROCESSING_COMMAND -> listOf(cs.secondary, cs.primary)
            else -> when {
                isListening -> listOf(cs.error, cs.secondary)
                isSpeaking -> listOf(cs.secondary, cs.primary)
                isWakeArmed -> listOf(EmeraldPulse, cs.secondary)
                else -> listOf(cs.primary, cs.secondary)
            }
        }

        Box(
            modifier = Modifier
                .size(104.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(colors = orbGradient))
                .clickable(onClick = onClick)
                .semantics {
                    contentDescription = if (isListening) "Stop listening" else "Start voice assistant microphone"
                }
                .testTag("main_mic_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when {
                    isListening -> Icons.Rounded.Stop
                    activationStage == WakeActivationStage.WAKE_DETECTED -> Icons.Rounded.AutoAwesome
                    activationStage == WakeActivationStage.SUCCEEDED && !isSpeaking -> Icons.Rounded.Check
                    activationStage == WakeActivationStage.FAILED && !isSpeaking -> Icons.Rounded.ErrorOutline
                    isSpeaking -> Icons.Rounded.GraphicEq
                    isWakeArmed -> Icons.Rounded.Hearing
                    else -> Icons.Rounded.Mic
                },
                contentDescription = null,
                tint = Color(0xFF04101B),
                modifier = Modifier.size(44.dp)
            )
        }
    }
}

/**
 * Genuine audio-activity waveform driven strictly by real microphone RMS samples.
 * Never fabricates random oscillation when audio amplitude is zero.
 */
@Composable
fun DynamicVoiceWaveform(
    isActive: Boolean,
    rmsNormalized: Float,
    lowPowerMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val barCount = 21
    val history = remember {
        mutableStateListOf<Float>().apply {
            repeat(barCount) { add(0f) }
        }
    }

    LaunchedEffect(isActive, rmsNormalized) {
        val sample = if (isActive) rmsNormalized.coerceIn(0f, 1f) else 0f
        if (history.size >= barCount) {
            history.removeAt(0)
        }
        history.add(sample)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
    ) {
        val spacing = size.width / barCount
        val barWidth = (spacing * 0.45f).coerceAtLeast(3.dp.toPx())
        val centerY = size.height / 2f
        val minBarHeight = 3.dp.toPx()

        for (i in 0 until barCount) {
            val distanceFromCenter = abs(i - (barCount / 2)) / (barCount / 2f)
            val envelope = (1f - distanceFromCenter * 0.35f).coerceIn(0.45f, 1f)
            val sampleValue = if (isActive) {
                val raw = history.getOrElse(i) { 0f }
                if (lowPowerMotion) (raw * 0.7f) else raw
            } else {
                0f
            }

            val barHeight = (minBarHeight + (size.height - minBarHeight) * envelope * sampleValue)
                .coerceIn(minBarHeight, size.height)
            val left = i * spacing + (spacing - barWidth) / 2f
            val color = if (i % 2 == 0) cs.primary else cs.secondary

            drawRoundRect(
                color = color.copy(alpha = if (isActive && sampleValue > 0.02f) 0.92f else 0.28f),
                topLeft = Offset(left, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun LimitationBanner(
    text: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = AmberNotice.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, AmberNotice.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = "Platform note",
                tint = AmberNotice,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
