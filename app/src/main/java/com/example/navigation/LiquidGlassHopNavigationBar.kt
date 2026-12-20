/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.presentation.components.rememberFloatingScale
import com.example.ui.theme.myraColors
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
data class LiquidGlassNavItem(
    val id: String,
    val label: String,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector,
    val testTag: String
)

/**
 * Liquid Glass "02 Hop" floating navigation bar:
 * - Translucent glass pill with a continuous specular rim and a smooth concave U-cradle
 *   cutout on the top edge tracking the active destination.
 * - Floating luminous circular orb that arcs upward in a parabolic hop when switching tabs
 *   and nests cleanly back into the concave cradle on arrival.
 */
@Composable
fun LiquidGlassHopNavigationBar(
    items: List<LiquidGlassNavItem>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    val safeSelectedIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val myra = MaterialTheme.myraColors
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current

    val headroom = 22.dp
    val barHeight = 60.dp
    val totalHeight = headroom + barHeight
    val cornerRadius = 22.dp
    val orbDiameter = 40.dp
    val orbRadius = orbDiameter / 2f
    val innerHorizontalPad = 12.dp

    val animatedIndex = remember { Animatable(safeSelectedIndex.toFloat()) }
    val hopProgress = remember { Animatable(0f) }
    var lastObservedIndex by remember { mutableIntStateOf(safeSelectedIndex) }

    LaunchedEffect(safeSelectedIndex) {
        if (lastObservedIndex != safeSelectedIndex) {
            lastObservedIndex = safeSelectedIndex
            hopProgress.snapTo(0f)
            launch {
                animatedIndex.animateTo(
                    targetValue = safeSelectedIndex.toFloat(),
                    animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing)
                )
            }
            launch {
                hopProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 400, easing = LinearEasing)
                )
                hopProgress.snapTo(0f)
            }
        } else {
            animatedIndex.snapTo(safeSelectedIndex.toFloat())
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .height(totalHeight)
        ) {
            val totalWidthPx = with(density) { maxWidth.toPx() }
            val headroomPx = with(density) { headroom.toPx() }
            val barHeightPx = with(density) { barHeight.toPx() }
            val cornerRPx = with(density) { cornerRadius.toPx() }
            val orbRadiusPx = with(density) { orbRadius.toPx() }
            val innerPadPx = with(density) { innerHorizontalPad.toPx() }
            val hopLiftPx = with(density) { 24.dp.toPx() }
            val maxNotchDepthPx = with(density) { 23.dp.toPx() }

            val usableWidthPx = (totalWidthPx - innerPadPx * 2f).coerceAtLeast(1f)
            val slotWidthPx = usableWidthPx / items.size.toFloat()

            val hopArc = sin(hopProgress.value * PI).toFloat().coerceIn(0f, 1f)
            val rawCenterX = innerPadPx + (animatedIndex.value + 0.5f) * slotWidthPx
            val notchHalfWPx = (slotWidthPx * 0.45f)
                .coerceAtLeast(with(density) { 26.dp.toPx() })
                .coerceAtMost(with(density) { 33.dp.toPx() })

            val clampedNotchCenterX = rawCenterX.coerceIn(
                minimumValue = cornerRPx + notchHalfWPx * 0.85f,
                maximumValue = (totalWidthPx - cornerRPx - notchHalfWPx * 0.85f).coerceAtLeast(cornerRPx + 1f)
            )
            val activeNotchDepthPx = maxNotchDepthPx * (1f - 0.18f * hopArc)

            val barSurfaceTop = if (myra.isDark) {
                colorScheme.surface.copy(alpha = 0.88f)
            } else {
                colorScheme.surface.copy(alpha = 0.94f)
            }
            val barSurfaceBottom = if (myra.isDark) {
                colorScheme.surfaceVariant.copy(alpha = 0.78f)
            } else {
                colorScheme.surfaceContainerHigh.copy(alpha = 0.86f)
            }
            val rimTopColor = if (myra.isDark) {
                Color.White.copy(alpha = 0.34f)
            } else {
                Color.White.copy(alpha = 0.92f)
            }
            val rimBottomColor = if (myra.isDark) {
                Color.White.copy(alpha = 0.10f)
            } else {
                colorScheme.outlineVariant.copy(alpha = 0.70f)
            }
            val shadowTint = if (myra.isDark) {
                Color.Black.copy(alpha = 0.42f)
            } else {
                colorScheme.primary.copy(alpha = 0.14f)
            }
            val accentGlow = myra.accentPrimary.copy(alpha = if (myra.isDark) 0.24f else 0.18f)

            Canvas(modifier = Modifier.fillMaxSize()) {
                val barTop = headroomPx
                val barBottom = headroomPx + barHeightPx
                val w = size.width

                val notchLeft = (clampedNotchCenterX - notchHalfWPx).coerceAtLeast(cornerRPx + 2f)
                val notchRight = (clampedNotchCenterX + notchHalfWPx).coerceAtMost(w - cornerRPx - 2f)
                val notchMid = (notchLeft + notchRight) * 0.5f
                val leftSpan = (notchMid - notchLeft).coerceAtLeast(1f)
                val rightSpan = (notchRight - notchMid).coerceAtLeast(1f)

                val glassPath = Path().apply {
                    moveTo(cornerRPx, barTop)
                    lineTo(notchLeft, barTop)

                    // Smooth concave U-cradle descent
                    cubicTo(
                        notchLeft + leftSpan * 0.32f, barTop,
                        notchMid - leftSpan * 0.52f, barTop + activeNotchDepthPx,
                        notchMid, barTop + activeNotchDepthPx
                    )
                    // Symmetric ascent back to liquid-glass rim
                    cubicTo(
                        notchMid + rightSpan * 0.52f, barTop + activeNotchDepthPx,
                        notchRight - rightSpan * 0.32f, barTop,
                        notchRight, barTop
                    )

                    lineTo(w - cornerRPx, barTop)
                    arcTo(
                        rect = Rect(w - cornerRPx * 2f, barTop, w, barTop + cornerRPx * 2f),
                        startAngleDegrees = -90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(w, barBottom - cornerRPx)
                    arcTo(
                        rect = Rect(w - cornerRPx * 2f, barBottom - cornerRPx * 2f, w, barBottom),
                        startAngleDegrees = 0f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(cornerRPx, barBottom)
                    arcTo(
                        rect = Rect(0f, barBottom - cornerRPx * 2f, cornerRPx * 2f, barBottom),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    lineTo(0f, barTop + cornerRPx)
                    arcTo(
                        rect = Rect(0f, barTop, cornerRPx * 2f, barTop + cornerRPx * 2f),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false
                    )
                    close()
                }

                // Soft floating drop shadow under the glass bar
                val shadowPath = Path().apply {
                    addPath(glassPath, offset = Offset(0f, 3.dp.toPx()))
                }
                drawPath(path = shadowPath, color = shadowTint)

                // Frosted Liquid Glass body fill
                drawPath(
                    path = glassPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(barSurfaceTop, barSurfaceBottom),
                        startY = barTop,
                        endY = barBottom
                    )
                )

                // Subtle top specular glass sheen
                drawPath(
                    path = glassPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (myra.isDark) 0.10f else 0.35f),
                            Color.Transparent
                        ),
                        startY = barTop,
                        endY = barTop + barHeightPx * 0.45f
                    )
                )

                // Subtle recessed accent tint in the active notch cradle
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentGlow.copy(alpha = if (myra.isDark) 0.14f else 0.08f), Color.Transparent),
                        center = Offset(notchMid, barTop + activeNotchDepthPx * 0.55f),
                        radius = notchHalfWPx * 1.15f
                    ),
                    center = Offset(notchMid, barTop + activeNotchDepthPx * 0.55f),
                    radius = notchHalfWPx * 1.15f
                )

                // Continuous thin gleaming glass rim around pill + concave notch
                drawPath(
                    path = glassPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            rimTopColor,
                            colorScheme.outline.copy(alpha = if (myra.isDark) 0.42f else 0.34f),
                            rimBottomColor
                        ),
                        startY = barTop,
                        endY = barBottom
                    ),
                    style = Stroke(
                        width = 1.25.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            // Tab touch targets & inactive icons inside the glass dock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = innerHorizontalPad)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = index == safeSelectedIndex
                    val interactionSource = remember { MutableInteractionSource() }
                    val pressScale = rememberFloatingScale(interactionSource, pressedScale = 0.90f)
                    val iconAlpha = if (isSelected) 0f else 0.78f

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(barHeight)
                            .clip(CircleShape)
                            .selectable(
                                selected = isSelected,
                                interactionSource = interactionSource,
                                indication = ripple(bounded = false, radius = 26.dp),
                                role = Role.Tab,
                                onClick = { onSelectIndex(index) }
                            )
                            .semantics {
                                contentDescription = item.label
                            }
                            .testTag(item.testTag),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!isSelected) {
                            Icon(
                                imageVector = item.inactiveIcon,
                                contentDescription = null,
                                tint = colorScheme.onSurfaceVariant.copy(alpha = iconAlpha),
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        scaleX = pressScale
                                        scaleY = pressScale
                                    }
                            )
                        }
                    }
                }
            }

            // Floating Luminous Hop Orb
            val restingOrbCenterY = headroomPx - with(density) { 1.5.dp.toPx() }
            val currentOrbCenterY = restingOrbCenterY - hopArc * hopLiftPx
            val currentOrbScale = 1f + 0.10f * hopArc
            val orbCenterX = rawCenterX.coerceIn(orbRadiusPx, (totalWidthPx - orbRadiusPx).coerceAtLeast(orbRadiusPx))
            val orbTopLeftX = (orbCenterX - orbRadiusPx).roundToInt()
            val orbTopLeftY = (currentOrbCenterY - orbRadiusPx).roundToInt()

            val activeTab = items[safeSelectedIndex]
            val orbIconTint = if (myra.isDark) myra.onGradientButton else Color.White

            Box(
                modifier = Modifier
                    .offset { IntOffset(orbTopLeftX, orbTopLeftY) }
                    .size(orbDiameter)
                    .graphicsLayer {
                        scaleX = currentOrbScale
                        scaleY = currentOrbScale
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension * 0.5f
                    val center = Offset(r, r)

                    // Outer luminous halo during rest and hop
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                myra.accentPrimary.copy(alpha = 0.40f + 0.18f * hopArc),
                                Color.Transparent
                            ),
                            center = center,
                            radius = r * (1.42f + 0.20f * hopArc)
                        ),
                        radius = r * (1.42f + 0.20f * hopArc),
                        center = center
                    )

                    // Main luminous glass orb
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(myra.accentSecondary, myra.accentPrimary),
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height)
                        ),
                        radius = r,
                        center = center
                    )

                    // Top-left inner specular glass highlight
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.42f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.32f, size.height * 0.26f),
                            radius = r * 0.75f
                        ),
                        radius = r,
                        center = center
                    )

                    // Crisp glass edge ring
                    drawCircle(
                        color = Color.White.copy(alpha = if (myra.isDark) 0.52f else 0.68f),
                        radius = r - 0.75.dp.toPx(),
                        center = center,
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }

                AnimatedContent(
                    targetState = activeTab.activeIcon,
                    transitionSpec = {
                        (fadeIn(tween(150)) + scaleIn(initialScale = 0.80f, animationSpec = tween(150)))
                            .togetherWith(fadeOut(tween(110)) + scaleOut(targetScale = 0.80f, animationSpec = tween(110)))
                    },
                    label = "hopOrbActiveIcon"
                ) { icon ->
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = orbIconTint,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }
    }
}
