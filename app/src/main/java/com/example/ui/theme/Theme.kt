package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ArcadeDarkColorScheme = darkColorScheme(
    primary = ArcadeAmber,
    onPrimary = ObsidianArena,
    primaryContainer = ArcadeAmberDark,
    onPrimaryContainer = SolarGold,
    secondary = CrimsonStrike,
    onSecondary = TextPrimary,
    secondaryContainer = CrimsonStrikeDark,
    onSecondaryContainer = TextPrimary,
    tertiary = CobaltGuard,
    onTertiary = ObsidianArena,
    tertiaryContainer = CobaltGuardDark,
    onTertiaryContainer = TextPrimary,
    background = ObsidianArena,
    onBackground = TextPrimary,
    surface = CharcoalPanel,
    onSurface = TextPrimary,
    surfaceVariant = SteelSurface,
    onSurfaceVariant = TextSecondary,
    outline = SteelBorder,
    error = CrimsonStrike,
    onError = TextPrimary
)

private val ArcadeShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AnimalBattleTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ArcadeDarkColorScheme,
        typography = Typography,
        shapes = ArcadeShapes,
        content = content
    )
}
