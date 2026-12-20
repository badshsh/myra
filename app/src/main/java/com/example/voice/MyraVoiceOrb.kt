package com.example.voice

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.OrbState
import com.example.ui.theme.myraColors
import com.example.voice.wakeword.WakeListenerState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val TWO_PI = (2.0 * PI).toFloat()

/**
 * Fluid, shader-inspired Voice Orb UI modeled after modern realtime voice agent orbs.
 * Renders multi-layer counter-drifting aurora plasma inside an organic morphing glass sphere,
 * surrounded by reactive audio ripples, Fresnel rim highlights, and state-driven motion.
 */
@Composable
fun MyraVoiceOrb(
    orbState: OrbState,
    audioLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 220.dp,
    showLabel: Boolean = true,
    wakeListenerState: WakeListenerState = WakeListenerState.OFF
) {
    val myra = MaterialTheme.myraColors
    val isDark = myra.isDark

    val primaryTint by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> when (wakeListenerState) {
                WakeListenerState.VERIFIED -> myra.success
                WakeListenerState.ARMED -> myra.accentSecondary
                WakeListenerState.BOOT_STANDBY, WakeListenerState.BLOCKED_NO_MIC -> myra.warning
                else -> myra.accentPrimary
            }
            OrbState.CONNECTING -> myra.accentSecondary
            OrbState.LISTENING -> myra.success
            OrbState.THINKING -> myra.accentTertiary
            OrbState.SPEAKING -> myra.accentPrimary
            OrbState.INTERRUPTED -> myra.warning
            OrbState.ERROR -> myra.danger
        },
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "orbPrimaryTint"
    )
    val secondaryTint by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> when (wakeListenerState) {
                WakeListenerState.VERIFIED -> myra.accentPrimary
                WakeListenerState.ARMED -> myra.success
                WakeListenerState.BOOT_STANDBY, WakeListenerState.BLOCKED_NO_MIC -> myra.accentSecondary
                else -> myra.orbCoreLight
            }
            OrbState.CONNECTING -> myra.accentPrimary
            OrbState.LISTENING -> myra.accentPrimary
            OrbState.THINKING -> myra.accentSecondary
            OrbState.SPEAKING -> myra.accentTertiary
            OrbState.INTERRUPTED -> myra.accentTertiary
            OrbState.ERROR -> myra.warning
        },
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "orbSecondaryTint"
    )
    val tertiaryTint by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> when (wakeListenerState) {
                WakeListenerState.VERIFIED -> myra.orbCoreLight
                WakeListenerState.ARMED -> myra.accentPrimary
                else -> myra.accentSecondary
            }
            OrbState.CONNECTING -> myra.orbCoreLight
            OrbState.LISTENING -> myra.orbCoreLight
            OrbState.THINKING -> myra.accentPrimary
            OrbState.SPEAKING -> myra.orbCoreLight
            OrbState.INTERRUPTED -> myra.danger
            OrbState.ERROR -> myra.accentTertiary
        },
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "orbTertiaryTint"
    )
    val deepTint by animateColorAsState(
        targetValue = when (orbState) {
            OrbState.ERROR -> lerp(myra.danger, Color.Black, if (isDark) 0.58f else 0.30f)
            OrbState.INTERRUPTED -> lerp(myra.warning, Color.Black, if (isDark) 0.62f else 0.34f)
            OrbState.LISTENING -> lerp(myra.success, myra.orbCoreDeep, if (isDark) 0.52f else 0.35f)
            OrbState.THINKING -> lerp(myra.accentTertiary, Color.Black, if (isDark) 0.55f else 0.28f)
            else -> lerp(myra.orbCoreDeep, primaryTint, 0.35f)
        },
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        label = "orbDeepTint"
    )

    val reactiveLevel by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 340f, dampingRatio = 0.68f),
        label = "reactiveLevel"
    )
    val stateEnergy by animateFloatAsState(
        targetValue = when (orbState) {
            OrbState.IDLE -> when (wakeListenerState) {
                WakeListenerState.VERIFIED -> 0.34f
                WakeListenerState.ARMED -> 0.26f
                else -> 0.14f
            }
            OrbState.CONNECTING -> 0.62f
            OrbState.LISTENING -> 0.72f
            OrbState.THINKING -> 0.80f
            OrbState.SPEAKING -> 0.94f
            OrbState.INTERRUPTED -> 0.58f
            OrbState.ERROR -> 0.48f
        },
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "orbStateEnergy"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orbShaderMotion")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = TWO_PI,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (orbState) {
                    OrbState.SPEAKING -> 1700
                    OrbState.THINKING -> 1900
                    OrbState.CONNECTING -> 1600
                    OrbState.LISTENING -> 2400
                    OrbState.INTERRUPTED -> 2100
                    OrbState.ERROR -> 2600
                    OrbState.IDLE -> 5400
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbPhase"
    )
    val driftPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = TWO_PI,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (orbState) {
                    OrbState.THINKING, OrbState.CONNECTING -> 3800
                    OrbState.SPEAKING -> 4200
                    else -> 8800
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbDriftPhase"
    )
    val rotationDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (orbState) {
                    OrbState.CONNECTING -> 2100
                    OrbState.THINKING -> 2600
                    OrbState.SPEAKING -> 5600
                    else -> 12000
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbRotation"
    )
    val rippleProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (orbState) {
                    OrbState.SPEAKING -> 1500
                    OrbState.LISTENING -> 1900
                    OrbState.CONNECTING -> 1700
                    else -> 3200
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbRipple"
    )
    val breath by infiniteTransition.animateFloat(
        initialValue = 0.965f,
        targetValue = 1.035f,
        animationSpec = infiniteRepeatable(
            animation = tween(2300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbBreath"
    )

    val isWakeStandbyActive = orbState == OrbState.IDLE &&
        (wakeListenerState == WakeListenerState.ARMED || wakeListenerState == WakeListenerState.VERIFIED)
    val orbAccessibilityDescription = when {
        orbState == OrbState.IDLE && wakeListenerState == WakeListenerState.ARMED ->
            "MYRA Voice Orb: Wake Word Armed"
        orbState == OrbState.IDLE && wakeListenerState == WakeListenerState.VERIFIED ->
            "MYRA Voice Orb: Wake Word Verified"
        orbState == OrbState.IDLE && wakeListenerState == WakeListenerState.BOOT_STANDBY ->
            "MYRA Voice Orb: Ready to Arm Wake Word"
        orbState == OrbState.IDLE && wakeListenerState == WakeListenerState.BLOCKED_NO_MIC ->
            "MYRA Voice Orb: Microphone Permission Required"
        else -> "MYRA Voice Orb: ${orbState.label}"
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .semantics { contentDescription = orbAccessibilityDescription }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick
            )
            .testTag("myra_voice_orb"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = this.size.minDimension
            val halfDim = minDim / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)

            val levelBoost = 1f + reactiveLevel * 0.16f + (stateEnergy * 0.045f)
            val baseRadius = halfDim * 0.56f
            val coreRadius = (baseRadius * breath * levelBoost).coerceAtMost(halfDim * 0.72f)

            // 1. Wide multi-stop atmospheric glow behind the orb
            val glowAlpha = (if (isDark) 0.36f else 0.24f) + reactiveLevel * 0.22f + stateEnergy * 0.10f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to primaryTint.copy(alpha = glowAlpha.coerceAtMost(0.68f)),
                        0.42f to secondaryTint.copy(alpha = (glowAlpha * 0.62f).coerceAtMost(0.42f)),
                        0.74f to tertiaryTint.copy(alpha = (glowAlpha * 0.24f).coerceAtMost(0.20f)),
                        1.0f to Color.Transparent
                    ),
                    center = center,
                    radius = halfDim
                ),
                radius = halfDim,
                center = center
            )

            // 2. Soft expanding sonar pulse ripples when live or wake-armed
            val showRipples = orbState == OrbState.LISTENING ||
                orbState == OrbState.SPEAKING ||
                orbState == OrbState.CONNECTING ||
                orbState == OrbState.INTERRUPTED ||
                isWakeStandbyActive
            if (showRipples) {
                val rippleCount = if (orbState == OrbState.SPEAKING || orbState == OrbState.LISTENING) 2 else 1
                repeat(rippleCount) { idx ->
                    val t = (rippleProgress + idx * 0.5f) % 1f
                    val easedT = 1f - (1f - t) * (1f - t)
                    val maxExpand = (halfDim - coreRadius) * (0.78f + reactiveLevel * 0.18f)
                    val ringRadius = coreRadius * 1.02f + easedT * maxExpand
                    val ringAlpha = (1f - easedT) * (if (isWakeStandbyActive) 0.28f else 0.42f + reactiveLevel * 0.22f)
                    drawCircle(
                        color = lerp(primaryTint, secondaryTint, easedT).copy(alpha = ringAlpha.coerceIn(0f, 0.7f)),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = (1.6f + (1f - easedT) * 1.4f).dp.toPx())
                    )
                }
            }

            // 3. Organic outer harmonic energy contour ring
            val waveAmplitude = when (orbState) {
                OrbState.SPEAKING -> (3.2.dp.toPx() + reactiveLevel * 10.dp.toPx())
                OrbState.LISTENING -> (2.4.dp.toPx() + reactiveLevel * 8.5.dp.toPx())
                OrbState.THINKING -> 4.2.dp.toPx()
                OrbState.CONNECTING -> 2.8.dp.toPx()
                OrbState.INTERRUPTED -> 6.5.dp.toPx()
                OrbState.ERROR -> 3.0.dp.toPx()
                OrbState.IDLE -> if (isWakeStandbyActive) 1.8.dp.toPx() else (0.9.dp.toPx() + reactiveLevel * 4.dp.toPx())
            }
            val waveRingRadius = coreRadius * (1.13f + reactiveLevel * 0.08f)
            val outerWavePath = buildOrganicOrbPath(
                center = center,
                baseRadius = waveRingRadius.coerceAtMost(halfDim * 0.94f),
                amplitude = waveAmplitude.coerceAtMost(halfDim * 0.11f),
                phase = phase * 1.4f,
                driftPhase = driftPhase,
                harmonicA = 3f,
                harmonicB = 5f
            )
            drawPath(
                path = outerWavePath,
                brush = Brush.sweepGradient(
                    colors = listOf(
                        primaryTint.copy(alpha = 0.22f + stateEnergy * 0.48f),
                        secondaryTint.copy(alpha = 0.35f + stateEnergy * 0.45f),
                        Color.White.copy(alpha = 0.30f + reactiveLevel * 0.45f),
                        tertiaryTint.copy(alpha = 0.28f + stateEnergy * 0.40f),
                        primaryTint.copy(alpha = 0.22f + stateEnergy * 0.48f)
                    ),
                    center = center
                ),
                style = Stroke(width = (1.5f + reactiveLevel * 1.6f).dp.toPx())
            )

            // 4. Orbital rotating processing arcs for CONNECTING / THINKING
            if (orbState == OrbState.CONNECTING || orbState == OrbState.THINKING) {
                val arcRadius = coreRadius * 1.24f
                val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                rotate(degrees = rotationDeg * 1.35f, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                secondaryTint.copy(alpha = 0.85f),
                                Color.White.copy(alpha = 0.92f),
                                Color.Transparent
                            ),
                            center = center
                        ),
                        startAngle = 0f,
                        sweepAngle = 115f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                rotate(degrees = -rotationDeg * 0.9f, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                primaryTint.copy(alpha = 0.72f),
                                tertiaryTint.copy(alpha = 0.82f),
                                Color.Transparent
                            ),
                            center = center
                        ),
                        startAngle = 180f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            // 5. Organic morphing sphere silhouette (liquid voice-orb boundary)
            val morphAmount = when (orbState) {
                OrbState.SPEAKING -> coreRadius * (0.042f + reactiveLevel * 0.055f)
                OrbState.LISTENING -> coreRadius * (0.028f + reactiveLevel * 0.042f)
                OrbState.THINKING -> coreRadius * 0.036f
                OrbState.INTERRUPTED -> coreRadius * 0.048f
                OrbState.CONNECTING -> coreRadius * 0.024f
                OrbState.ERROR -> coreRadius * 0.020f
                OrbState.IDLE -> coreRadius * (0.014f + reactiveLevel * 0.028f)
            }
            val spherePath = buildOrganicOrbPath(
                center = center,
                baseRadius = coreRadius,
                amplitude = morphAmount,
                phase = phase,
                driftPhase = driftPhase,
                harmonicA = 2f,
                harmonicB = 3f
            )

            // 6. Clipped volumetric sphere interior (base + counter-drifting aurora lobes + caustics)
            clipPath(spherePath) {
                // Base spherical shading
                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = if (isDark) {
                            arrayOf(
                                0.0f to lerp(secondaryTint, Color.White, 0.25f),
                                0.34f to primaryTint.copy(alpha = 0.92f),
                                0.72f to deepTint.copy(alpha = 0.98f),
                                1.0f to lerp(deepTint, Color.Black, 0.45f)
                            )
                        } else {
                            arrayOf(
                                0.0f to Color.White.copy(alpha = 0.98f),
                                0.38f to secondaryTint.copy(alpha = 0.78f),
                                0.76f to primaryTint.copy(alpha = 0.86f),
                                1.0f to deepTint.copy(alpha = 0.94f)
                            )
                        },
                        center = Offset(
                            center.x - coreRadius * 0.22f,
                            center.y - coreRadius * 0.26f
                        ),
                        radius = coreRadius * 1.48f
                    ),
                    topLeft = Offset(center.x - coreRadius * 1.2f, center.y - coreRadius * 1.2f),
                    size = Size(coreRadius * 2.4f, coreRadius * 2.4f)
                )

                val blend = if (isDark) BlendMode.Screen else BlendMode.SrcOver
                val lobeOrbit = coreRadius * (0.34f + stateEnergy * 0.14f + reactiveLevel * 0.10f)

                // Lobe A — Primary luminous plasma swirl
                val lobeACenter = Offset(
                    center.x + cos(phase) * lobeOrbit,
                    center.y + sin(phase * 1.05f + driftPhase * 0.3f) * lobeOrbit * 0.85f
                )
                drawAuroraLobe(
                    center = lobeACenter,
                    radius = coreRadius * (0.86f + reactiveLevel * 0.16f),
                    innerColor = primaryTint.copy(alpha = if (isDark) 0.78f else 0.56f),
                    midColor = secondaryTint.copy(alpha = if (isDark) 0.38f else 0.28f),
                    blendMode = blend
                )

                // Lobe B — Counter-drifting tertiary iridescence
                val lobeBCenter = Offset(
                    center.x + cos(-driftPhase + 2.1f) * lobeOrbit * 0.92f,
                    center.y + sin(-phase * 0.9f + 1.4f) * lobeOrbit
                )
                drawAuroraLobe(
                    center = lobeBCenter,
                    radius = coreRadius * (0.80f + reactiveLevel * 0.14f),
                    innerColor = tertiaryTint.copy(alpha = if (isDark) 0.74f else 0.46f),
                    midColor = primaryTint.copy(alpha = if (isDark) 0.34f else 0.22f),
                    blendMode = blend
                )

                // Lobe C — Soft rising pearl highlight mist
                val lobeCCenter = Offset(
                    center.x + sin(driftPhase * 1.2f + 0.8f) * lobeOrbit * 0.65f,
                    center.y + cos(phase * 1.3f - 0.5f) * lobeOrbit * 0.72f
                )
                drawAuroraLobe(
                    center = lobeCCenter,
                    radius = coreRadius * (0.68f + reactiveLevel * 0.18f),
                    innerColor = Color.White.copy(alpha = if (isDark) 0.42f else 0.62f),
                    midColor = secondaryTint.copy(alpha = if (isDark) 0.28f else 0.26f),
                    blendMode = blend
                )

                // Lobe D — Deep subsurface contrast anchor for authentic 3D volume
                val lobeDCenter = Offset(
                    center.x + cos(driftPhase + 4.2f) * lobeOrbit * 0.7f,
                    center.y + sin(driftPhase + 3.6f) * lobeOrbit * 0.75f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            deepTint.copy(alpha = if (isDark) 0.68f else 0.38f),
                            Color.Transparent
                        ),
                        center = lobeDCenter,
                        radius = coreRadius * 0.85f
                    ),
                    radius = coreRadius * 0.85f,
                    center = lobeDCenter
                )

                // Fluid internal caustic wave ribbons across the sphere
                drawCausticRibbon(
                    center = center,
                    radius = coreRadius,
                    phase = phase,
                    amplitude = coreRadius * (0.14f + reactiveLevel * 0.16f + stateEnergy * 0.06f),
                    verticalOffset = -coreRadius * 0.06f,
                    colorStart = Color.White.copy(alpha = 0.06f),
                    colorMid = Color.White.copy(alpha = if (isDark) 0.58f else 0.68f),
                    strokeWidth = (1.8f + reactiveLevel * 1.4f).dp.toPx()
                )
                drawCausticRibbon(
                    center = center,
                    radius = coreRadius,
                    phase = -phase * 1.15f + 1.8f,
                    amplitude = coreRadius * (0.11f + reactiveLevel * 0.13f + stateEnergy * 0.05f),
                    verticalOffset = coreRadius * 0.10f,
                    colorStart = secondaryTint.copy(alpha = 0.08f),
                    colorMid = lerp(secondaryTint, Color.White, 0.65f).copy(alpha = 0.52f),
                    strokeWidth = (1.3f + reactiveLevel * 1.0f).dp.toPx()
                )

                // Rotating internal sheen arc for refractive depth
                rotate(degrees = rotationDeg * 0.6f, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.58f),
                                secondaryTint.copy(alpha = 0.36f),
                                Color.Transparent
                            ),
                            center = center
                        ),
                        startAngle = 15f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(center.x - coreRadius * 0.88f, center.y - coreRadius * 0.88f),
                        size = Size(coreRadius * 1.76f, coreRadius * 1.76f),
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Soft bottom-right bounce reflection
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (isDark) 0.22f else 0.42f),
                            secondaryTint.copy(alpha = 0.16f),
                            Color.Transparent
                        ),
                        center = Offset(center.x + coreRadius * 0.42f, center.y + coreRadius * 0.44f),
                        radius = coreRadius * 0.64f
                    ),
                    radius = coreRadius * 0.64f,
                    center = Offset(center.x + coreRadius * 0.42f, center.y + coreRadius * 0.44f)
                )

                // Top-left crisp glass specular highlight sheen
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (isDark) 0.46f else 0.72f),
                            Color.White.copy(alpha = 0.12f),
                            Color.Transparent
                        ),
                        center = Offset(center.x - coreRadius * 0.34f, center.y - coreRadius * 0.38f),
                        radius = coreRadius * 0.55f
                    ),
                    radius = coreRadius * 0.55f,
                    center = Offset(center.x - coreRadius * 0.34f, center.y - coreRadius * 0.38f)
                )
            }

            // 7. Outer luminous Fresnel rim stroke matching organic contour
            drawPath(
                path = spherePath,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.88f),
                        secondaryTint.copy(alpha = 0.34f),
                        primaryTint.copy(alpha = 0.52f),
                        Color.White.copy(alpha = 0.66f)
                    ),
                    start = Offset(center.x - coreRadius, center.y - coreRadius),
                    end = Offset(center.x + coreRadius, center.y + coreRadius)
                ),
                style = Stroke(width = 1.75.dp.toPx())
            )

            // 8. Center voice equalizer bars (live states) or luminous core AI sparkle (idle/standby)
            val emblemCenterY = if (showLabel) center.y - coreRadius * 0.16f else center.y
            val isVoiceWaveActive = orbState == OrbState.LISTENING ||
                orbState == OrbState.SPEAKING ||
                orbState == OrbState.THINKING ||
                orbState == OrbState.CONNECTING

            if (isVoiceWaveActive) {
                drawCenterEqualizer(
                    center = Offset(center.x, emblemCenterY),
                    coreRadius = coreRadius,
                    phase = phase,
                    reactiveLevel = reactiveLevel,
                    orbState = orbState
                )
            } else {
                drawCenterSparkle(
                    center = Offset(center.x, emblemCenterY),
                    starRadius = coreRadius * (if (showLabel) 0.24f else 0.28f) * (0.95f + 0.07f * sin(phase)),
                    glowColor = Color.White
                )
            }
        }

        if (showLabel) {
            val labelSizeSp = (size.value * 0.088f).coerceIn(10.5f, 17f).sp
            Text(
                text = "MYRA",
                style = TextStyle(
                    color = Color.White,
                    fontSize = labelSizeSp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.8.sp,
                    shadow = Shadow(
                        color = deepTint.copy(alpha = 0.88f),
                        offset = Offset(0f, 1.5f),
                        blurRadius = 12f
                    )
                ),
                modifier = Modifier.padding(top = size * 0.25f)
            )
        }
    }
}

private fun buildOrganicOrbPath(
    center: Offset,
    baseRadius: Float,
    amplitude: Float,
    phase: Float,
    driftPhase: Float,
    harmonicA: Float,
    harmonicB: Float,
    points: Int = 88
): Path {
    val path = Path()
    for (i in 0..points) {
        val angle = (i.toFloat() / points) * TWO_PI
        val wave = sin(angle * harmonicA + phase) * 0.56f +
            cos(angle * harmonicB - driftPhase * 1.2f) * 0.30f +
            sin(angle * (harmonicA + harmonicB) + phase * 0.7f) * 0.14f
        val r = baseRadius + wave * amplitude
        val px = center.x + r * cos(angle)
        val py = center.y + r * sin(angle)
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    return path
}

private fun DrawScope.drawAuroraLobe(
    center: Offset,
    radius: Float,
    innerColor: Color,
    midColor: Color,
    blendMode: BlendMode
) {
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to innerColor,
                0.52f to midColor,
                1.0f to Color.Transparent
            ),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center,
        blendMode = blendMode
    )
}

private fun DrawScope.drawCausticRibbon(
    center: Offset,
    radius: Float,
    phase: Float,
    amplitude: Float,
    verticalOffset: Float,
    colorStart: Color,
    colorMid: Color,
    strokeWidth: Float
) {
    val steps = 32
    val ribbonPath = Path()
    val span = radius * 2.15f
    val startX = center.x - span / 2f
    for (i in 0..steps) {
        val t = i.toFloat() / steps
        val x = startX + t * span
        val envelope = sin(t * PI.toFloat())
        val y = center.y + verticalOffset + sin(t * TWO_PI * 1.35f + phase) * amplitude * envelope
        if (i == 0) ribbonPath.moveTo(x, y) else ribbonPath.lineTo(x, y)
    }
    drawPath(
        path = ribbonPath,
        brush = Brush.horizontalGradient(
            colorStops = arrayOf(
                0.0f to colorStart,
                0.5f to colorMid,
                1.0f to colorStart
            ),
            startX = startX,
            endX = startX + span
        ),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawCenterEqualizer(
    center: Offset,
    coreRadius: Float,
    phase: Float,
    reactiveLevel: Float,
    orbState: OrbState
) {
    val barCount = 5
    val barWidth = (coreRadius * 0.085f).coerceAtLeast(3.dp.toPx())
    val gap = barWidth * 0.92f
    val totalWidth = barCount * barWidth + (barCount - 1) * gap
    val startX = center.x - totalWidth / 2f
    val maxBarHeight = coreRadius * when (orbState) {
        OrbState.SPEAKING -> 0.56f
        OrbState.LISTENING -> 0.48f
        OrbState.THINKING -> 0.36f
        else -> 0.30f
    }
    val minBarHeight = barWidth * 1.1f

    // Subtle soft luminous backdrop behind equalizer
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = 0.28f), Color.Transparent),
            center = center,
            radius = coreRadius * 0.52f
        ),
        radius = coreRadius * 0.52f,
        center = center
    )

    for (i in 0 until barCount) {
        val centerWeight = 1f - (kotlin.math.abs(i - 2) / 2.6f)
        val wave = (sin(phase * (if (orbState == OrbState.SPEAKING) 2.6f else 1.8f) + i * 0.95f) * 0.5f + 0.5f)
        val energy = when (orbState) {
            OrbState.SPEAKING -> (0.28f + wave * 0.45f + reactiveLevel * 0.52f).coerceIn(0.2f, 1f)
            OrbState.LISTENING -> (0.22f + wave * 0.34f + reactiveLevel * 0.62f).coerceIn(0.18f, 1f)
            OrbState.THINKING -> (0.24f + wave * 0.58f).coerceIn(0.2f, 0.9f)
            else -> (0.18f + wave * 0.42f).coerceIn(0.16f, 0.72f)
        }
        val h = (minBarHeight + (maxBarHeight - minBarHeight) * energy * centerWeight)
            .coerceAtLeast(minBarHeight)
        val x = startX + i * (barWidth + gap)
        val y = center.y - h / 2f
        drawRoundRect(
            color = Color.White.copy(alpha = 0.94f),
            topLeft = Offset(x, y),
            size = Size(barWidth, h),
            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
        )
    }
}

private fun DrawScope.drawCenterSparkle(
    center: Offset,
    starRadius: Float,
    glowColor: Color
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(glowColor.copy(alpha = 0.58f), Color.Transparent),
            center = center,
            radius = starRadius * 1.9f
        ),
        radius = starRadius * 1.9f,
        center = center
    )
    val sparklePath = Path().apply {
        moveTo(center.x, center.y - starRadius)
        quadraticTo(center.x, center.y, center.x + starRadius, center.y)
        quadraticTo(center.x, center.y, center.x, center.y + starRadius)
        quadraticTo(center.x, center.y, center.x - starRadius, center.y)
        quadraticTo(center.x, center.y, center.x, center.y - starRadius)
        close()
    }
    drawPath(path = sparklePath, color = glowColor)

    val miniCx = center.x + starRadius * 0.74f
    val miniCy = center.y - starRadius * 0.72f
    val miniR = starRadius * 0.26f
    val miniSparkle = Path().apply {
        moveTo(miniCx, miniCy - miniR)
        quadraticTo(miniCx, miniCy, miniCx + miniR, miniCy)
        quadraticTo(miniCx, miniCy, miniCx, miniCy + miniR)
        quadraticTo(miniCx, miniCy, miniCx - miniR, miniCy)
        quadraticTo(miniCx, miniCy, miniCx, miniCy - miniR)
        close()
    }
    drawPath(path = miniSparkle, color = glowColor.copy(alpha = 0.92f))
}
