package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val JarvisDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Obsidian,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanGlow,
    secondary = EmeraldVerified,
    onSecondary = Obsidian,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = EmeraldVerified,
    tertiary = AmberCaution,
    onTertiary = Obsidian,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberCaution,
    error = CrimsonError,
    onError = Color.White,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonError,
    background = Obsidian,
    onBackground = IceWhite,
    surface = SlateGlass,
    onSurface = IceWhite,
    surfaceVariant = ElevatedSlate,
    onSurfaceVariant = SteelSecondary,
    outline = HairlineBorder,
    outlineVariant = SurfaceHighlight,
    surfaceContainerLowest = Obsidian,
    surfaceContainerLow = SlateGlass,
    surfaceContainer = ElevatedSlate,
    surfaceContainerHigh = SurfaceHighlight,
    surfaceContainerHighest = Color(0xFF21344F),
)

private val JarvisShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Immutable
data class JarvisExtendedColors(
    val deepNavy: Color = DeepNavy,
    val verified: Color = EmeraldVerified,
    val verifiedContainer: Color = EmeraldContainer,
    val caution: Color = AmberCaution,
    val cautionContainer: Color = AmberContainer,
    val danger: Color = CrimsonError,
    val dangerContainer: Color = CrimsonContainer,
    val thinking: Color = IndigoThinking,
    val steelTertiary: Color = SteelTertiary,
    val hairlineBorder: Color = HairlineBorder,
)

val LocalJarvisColors = staticCompositionLocalOf { JarvisExtendedColors() }

@Composable
fun JarvisV2Theme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalJarvisColors provides JarvisExtendedColors()) {
        MaterialTheme(
            colorScheme = JarvisDarkColorScheme,
            typography = JarvisTypography,
            shapes = JarvisShapes,
            content = content
        )
    }
}
