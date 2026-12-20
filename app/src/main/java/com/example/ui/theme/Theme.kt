/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.domain.model.ThemeMode

@Immutable
data class MyraSemanticColors(
    val isDark: Boolean,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentTertiary: Color,
    val orbCoreLight: Color,
    val orbCoreDeep: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val onGradientButton: Color,
    val codeBlockSurface: Color,
    val codeBlockHeader: Color,
    val codeBlockText: Color
)

private val LightSemanticColors = MyraSemanticColors(
    isDark = false,
    accentPrimary = SkyAzure,
    accentSecondary = TealAccent,
    accentTertiary = PlumAccent,
    orbCoreLight = Color(0xFFCEE1E8),
    orbCoreDeep = Color(0xFF176682),
    success = LightSuccess,
    warning = LightWarning,
    danger = LightDanger,
    onGradientButton = Color.White,
    codeBlockSurface = Color(0xFF18181B),
    codeBlockHeader = Color(0xFF27272A),
    codeBlockText = Color(0xFFF4F4F5)
)

private val DarkSemanticColors = MyraSemanticColors(
    isDark = true,
    accentPrimary = Color(0xFF5FB3CC),
    accentSecondary = Color(0xFF66B3A6),
    accentTertiary = Color(0xFFD99452),
    orbCoreLight = Color(0xFF8CD0E3),
    orbCoreDeep = Color(0xFF1D5D73),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    danger = Color(0xFFFB7185),
    onGradientButton = Color(0xFF0E0E10),
    codeBlockSurface = Color(0xFF121215),
    codeBlockHeader = Color(0xFF1E1E24),
    codeBlockText = Color(0xFFE4E4E7)
)

val LocalMyraSemanticColors = staticCompositionLocalOf { LightSemanticColors }

val MaterialTheme.myraColors: MyraSemanticColors
    @Composable get() = LocalMyraSemanticColors.current

private val MyraDarkColorScheme = darkColorScheme(
    primary = Color(0xFF5FB3CC),
    onPrimary = Color(0xFF081B22),
    primaryContainer = Color(0xFF142E38),
    onPrimaryContainer = Color(0xFFD7EEF5),
    secondary = Color(0xFF66B3A6),
    onSecondary = Color(0xFF081E1A),
    secondaryContainer = Color(0xFF152C28),
    onSecondaryContainer = Color(0xFFD4EEE9),
    tertiary = Color(0xFFD99452),
    onTertiary = Color(0xFF211306),
    background = VoidObsidian,
    onBackground = TextStarlight,
    surface = DeepNebula,
    onSurface = TextStarlight,
    surfaceVariant = CosmicSurface,
    onSurfaceVariant = TextNebulaMuted,
    surfaceContainerLow = DeepNebula,
    surfaceContainer = CosmicSurface,
    surfaceContainerHigh = CosmicSurfaceVariant,
    outline = CosmicBorder,
    outlineVariant = Color(0xFF26262E),
    error = Color(0xFFFB7185),
    onError = Color(0xFF2B0010),
    errorContainer = Color(0xFF3F131D),
    onErrorContainer = Color(0xFFFFD9E2)
)

private val MyraLightColorScheme = lightColorScheme(
    primary = SkyAzure,
    onPrimary = Color.White,
    primaryContainer = SkyAzureSoft,
    onPrimaryContainer = Color(0xFF0A394C),
    secondary = TealAccent,
    onSecondary = Color.White,
    secondaryContainer = TealAccentSoft,
    onSecondaryContainer = Color(0xFF0D443E),
    tertiary = PlumAccent,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6ECE2),
    onTertiaryContainer = Color(0xFF4A2A0D),
    background = DaylightSnow,
    onBackground = LightTextPrimary,
    surface = DaylightCard,
    onSurface = LightTextPrimary,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = DaylightCard,
    surfaceContainerLow = DaylightSurfaceSoft,
    surfaceContainer = DaylightCard,
    surfaceContainerHigh = DaylightSurfaceVariant,
    outline = DaylightBorder,
    outlineVariant = DaylightOutlineSubtle,
    error = LightDanger,
    onError = Color.White,
    errorContainer = Color(0xFFFCE7EC),
    onErrorContainer = Color(0xFF7F1D3A)
)

val MyraShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MyraTheme(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) MyraDarkColorScheme else MyraLightColorScheme
    val semanticColors = if (useDark) DarkSemanticColors else LightSemanticColors
    CompositionLocalProvider(LocalMyraSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MyraTypography,
            shapes = MyraShapes,
            content = content
        )
    }
}
