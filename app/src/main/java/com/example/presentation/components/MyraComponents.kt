/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.DaylightGlacierMid
import com.example.ui.theme.DaylightSnow
import com.example.ui.theme.myraColors

@Composable
fun rememberFloatingScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.955f,
    hoveredScale: Float = 1.02f
): Float {
    val pressed by interactionSource.collectIsPressedAsState()
    val hovered by interactionSource.collectIsHoveredAsState()
    val target = when {
        !enabled -> 1f
        pressed -> pressedScale
        hovered -> hoveredScale
        else -> 1f
    }
    val scale by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "floatingScale"
    )
    return scale
}

@Composable
fun MyraBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val myra = MaterialTheme.myraColors

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (myra.isDark) {
                    bg
                } else {
                    DaylightSnow
                }
            )
    ) {
        if (!myra.isDark) {
            // Barely-perceptible warm paper top-to-bottom depth (no glowing AI blobs)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.45f),
                            Color.Transparent,
                            DaylightGlacierMid.copy(alpha = 0.35f)
                        )
                    )
                )
            }
        }
        content()
    }
}

@Composable
fun MyraProfileAvatarChip(
    photoUrl: String?,
    displayName: String,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    val initials = displayName.trim()
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }

    IconButton(
        onClick = onClick,
        modifier = modifier.size(48.dp)
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .border(
                    width = 1.6.dp,
                    brush = Brush.linearGradient(listOf(myra.accentSecondary, myra.accentPrimary)),
                    shape = CircleShape
                )
                .padding(2.dp),
            contentAlignment = Alignment.Center
        ) {
            if (!photoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = photoUrl,
                    contentDescription = "Open profile for $displayName",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (initials.isNotBlank()) {
                            Text(
                                text = initials,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = myra.accentPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = "Open profile",
                                tint = myra.accentPrimary,
                                modifier = Modifier.size(size * 0.65f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Crisp elevated circular header + centered "MYRA ⌄" selector bar matching the Glacier Light UI aesthetic.
 */
@Composable
fun MyraScreenHeaderBar(
    title: String = "MYRA",
    subtitle: String? = null,
    showDropdownChevron: Boolean = true,
    onTitleClick: (() -> Unit)? = null,
    leftIcon: ImageVector = Icons.Rounded.Menu,
    leftContentDescription: String = "Open menu",
    onLeftClick: () -> Unit,
    leftTestTag: String? = null,
    rightIcon: ImageVector = Icons.Rounded.EditNote,
    rightContentDescription: String = "New conversation",
    onRightClick: (() -> Unit)? = null,
    rightTestTag: String? = null,
    titleTestTag: String? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val myra = MaterialTheme.myraColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        MyraFloatingCircleButton(
            onClick = onLeftClick,
            icon = leftIcon,
            contentDescription = leftContentDescription,
            size = 48.dp,
            restingElevation = 0.dp,
            modifier = if (leftTestTag != null) Modifier.testTag(leftTestTag) else Modifier
        )

        val titleInteraction = remember { MutableInteractionSource() }
        val titleScale = rememberFloatingScale(titleInteraction, enabled = onTitleClick != null, pressedScale = 0.97f)
        Surface(
            onClick = { onTitleClick?.invoke() },
            enabled = onTitleClick != null,
            interactionSource = titleInteraction,
            shape = RoundedCornerShape(12.dp),
            color = if (onTitleClick != null) {
                MaterialTheme.colorScheme.surface
            } else {
                Color.Transparent
            },
            border = if (onTitleClick != null) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            } else null,
            shadowElevation = 0.dp,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(horizontal = 8.dp)
                .graphicsLayer {
                    scaleX = titleScale
                    scaleY = titleScale
                }
                .then(if (titleTestTag != null) Modifier.testTag(titleTestTag) else Modifier)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (showDropdownChevron) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = myra.accentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = myra.accentPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (onRightClick != null) {
                MyraFloatingCircleButton(
                    onClick = onRightClick,
                    icon = rightIcon,
                    contentDescription = rightContentDescription,
                    size = 48.dp,
                    restingElevation = if (myra.isDark) 4.dp else 6.dp,
                    modifier = if (rightTestTag != null) Modifier.testTag(rightTestTag) else Modifier
                )
            } else if (trailingContent == null) {
                Spacer(modifier = Modifier.size(48.dp))
            }
            trailingContent?.invoke()
        }
    }
}

/**
 * Minimal geometric MYRA brand mark — clean rounded ink tile with crisp hairline M glyph.
 */
@Composable
fun MyraSparkleOrbBadge(
    size: Dp = 36.dp,
    tintPrimary: Color = MaterialTheme.myraColors.accentPrimary,
    tintLight: Color = MaterialTheme.myraColors.orbCoreLight,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.myraColors.isDark
    val tileColor = if (isDark) Color(0xFF222228) else Color(0xFF18181B)
    val strokeColor = if (isDark) tintLight else Color.White

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(tileColor)
            .border(
                width = 1.dp,
                color = if (isDark) tintPrimary.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.08f),
                shape = RoundedCornerShape(size * 0.28f)
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize(0.56f)) {
            val w = this.size.width
            val h = this.size.height
            val stroke = (w * 0.14f).coerceAtLeast(1.6.dp.toPx())
            val mPath = Path().apply {
                moveTo(w * 0.10f, h * 0.84f)
                lineTo(w * 0.10f, h * 0.20f)
                lineTo(w * 0.50f, h * 0.62f)
                lineTo(w * 0.90f, h * 0.20f)
                lineTo(w * 0.90f, h * 0.84f)
            }
            drawPath(
                path = mPath,
                color = strokeColor,
                style = Stroke(width = stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            )
        }
    }
}

@Composable
fun MyraGlassCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val myra = MaterialTheme.myraColors
    val borderColor = if (highlighted) {
        myra.accentPrimary.copy(alpha = if (myra.isDark) 0.48f else 0.36f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val shape = RoundedCornerShape(16.dp)
    val containerColor = if (myra.isDark) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val elevation = if (myra.isDark) 0.dp else 0.5.dp
    val borderStroke = BorderStroke(1.dp, borderColor)

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = borderStroke,
            tonalElevation = 0.dp,
            shadowElevation = elevation
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = borderStroke,
            tonalElevation = 0.dp,
            shadowElevation = elevation
        ) {
            Column(modifier = Modifier.padding(16.dp), content = content)
        }
    }
}

@Composable
fun MyraPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    val myra = MaterialTheme.myraColors
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberFloatingScale(interactionSource, enabled = enabled, pressedScale = 0.975f)
    val bgColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant
        myra.isDark -> myra.accentPrimary
        else -> MaterialTheme.colorScheme.onBackground
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        myra.isDark -> myra.onGradientButton
        else -> Color.White
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        shadowElevation = 0.dp,
        border = if (!enabled) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = modifier
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MyraFloatingButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    containerColor: Color = MaterialTheme.myraColors.accentPrimary,
    contentColor: Color = Color.White,
    isLoading: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberFloatingScale(interactionSource, enabled = enabled && !isLoading, pressedScale = 0.975f)
    val effectiveContainer by animateColorAsState(
        targetValue = if (enabled) containerColor else MaterialTheme.colorScheme.surfaceVariant,
        label = "floatingBtnColor"
    )

    Surface(
        onClick = onClick,
        enabled = enabled && !isLoading,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(12.dp),
        color = effectiveContainer,
        shadowElevation = 0.dp,
        border = if (!enabled) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = contentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MyraFloatingOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    accentColor: Color = MaterialTheme.myraColors.accentPrimary,
    isLoading: Boolean = false
) {
    val myra = MaterialTheme.myraColors
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberFloatingScale(interactionSource, enabled = enabled && !isLoading, pressedScale = 0.975f)
    val containerColor = if (myra.isDark) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        onClick = onClick,
        enabled = enabled && !isLoading,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = accentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MyraFloatingCircleButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 52.dp,
    iconSize: Dp = 22.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    containerBrush: Brush? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    restingElevation: Dp = 6.dp,
    pulseHalo: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = rememberFloatingScale(interactionSource, enabled = enabled, pressedScale = 0.94f)
    val animatedBg by animateColorAsState(
        targetValue = if (enabled) containerColor else MaterialTheme.colorScheme.surfaceVariant,
        label = "floatingCircleBg"
    )

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = if (containerBrush != null) Color.Transparent else animatedBg,
        border = if (containerBrush == null) BorderStroke(1.dp, borderColor) else null,
        shadowElevation = if (restingElevation > 0.dp && enabled) 1.dp else 0.dp,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (containerBrush != null && enabled) {
                        Modifier.background(containerBrush)
                    } else if (containerBrush != null) {
                        Modifier.background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                    MaterialTheme.colorScheme.surfaceVariant
                                )
                            )
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
fun MyraFloatingChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    accentColor: Color = MaterialTheme.myraColors.accentPrimary
) {
    val myra = MaterialTheme.myraColors
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberFloatingScale(interactionSource, pressedScale = 0.96f)
    val selectedBg = if (myra.isDark) {
        MaterialTheme.colorScheme.onBackground
    } else {
        MaterialTheme.colorScheme.onBackground
    }
    val selectedText = if (myra.isDark) Color(0xFF0E0E10) else Color.White
    val unselectedBg = if (myra.isDark) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val bgColor by animateColorAsState(
        targetValue = if (selected) selectedBg else unselectedBg,
        label = "floatingChipBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) selectedBg else MaterialTheme.colorScheme.outlineVariant,
        label = "floatingChipBorder"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) selectedText else MaterialTheme.colorScheme.onSurface,
        label = "floatingChipText"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                AnimatedVisibility(
                    visible = selected,
                    enter = fadeIn(tween(180)) + expandHorizontally(tween(180)),
                    exit = fadeOut(tween(150)) + shrinkHorizontally(tween(150))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = textColor,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MyraFloatingActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    accentColor: Color = MaterialTheme.myraColors.accentPrimary,
    highlighted: Boolean = false
) {
    val myra = MaterialTheme.myraColors
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberFloatingScale(interactionSource, pressedScale = 0.96f)
    val crispAccent = if (myra.isDark) {
        lerp(accentColor, Color.White, 0.14f)
    } else {
        accentColor
    }
    val bg = if (highlighted) {
        accentColor.copy(alpha = if (myra.isDark) 0.16f else 0.09f)
    } else {
        if (myra.isDark) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface
    }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(
            1.dp,
            if (highlighted) accentColor.copy(alpha = 0.42f) else MaterialTheme.colorScheme.outlineVariant
        ),
        shadowElevation = 0.dp,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = crispAccent,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (highlighted) crispAccent else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = crispAccent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun MyraLogoBadge(
    size: Dp = 76.dp,
    pulse: Boolean = true
) {
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_myra_logo),
            contentDescription = "MYRA logo",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.24f))
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outline,
                    RoundedCornerShape(size * 0.24f)
                )
        )
    }
}

@Composable
fun OfflineBanner(isOnline: Boolean) {
    if (!isOnline) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            shape = CircleShape,
            shadowElevation = 3.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiOff,
                    contentDescription = "Offline status",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "You are offline. Reconnect to chat or sync with MYRA.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

@Composable
fun StatusBadgePill(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.myraColors.isDark
    val pillBg = accentColor.copy(alpha = if (isDark) 0.16f else 0.09f)
    val crispAccent = if (isDark) {
        lerp(accentColor, Color.White, 0.22f)
    } else {
        lerp(accentColor, Color(0xFF18181B), 0.22f)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = pillBg,
        shadowElevation = 0.dp,
        border = BorderStroke(0.75.dp, accentColor.copy(alpha = if (isDark) 0.35f else 0.24f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp
                ),
                color = crispAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
