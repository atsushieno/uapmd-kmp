package dev.atsushieno.uapmd.cmp.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Material 3 take on uapmd-app's "Metal" theme (SharedTheme.hpp), without its purple.
 * Nearly every role is a near-neutral steel grey. Colour is kept for meaning only:
 * `primaryContainer` for selection, `tertiary` for lit states (loop on), and the
 * stock `error` roles for record, mute and failures.
 */
internal val MetalDarkColors = darkColorScheme(
    primary = Color(0xFFA9B4BF),
    onPrimary = Color(0xFF15191E),
    primaryContainer = Color(0xFF3D5263),
    onPrimaryContainer = Color(0xFFD5E5F1),
    inversePrimary = Color(0xFF56616C),
    secondary = Color(0xFFA3ABB3),
    onSecondary = Color(0xFF1A1E22),
    secondaryContainer = Color(0xFF343A41),
    onSecondaryContainer = Color(0xFFD8DEE4),
    tertiary = Color(0xFF86B8CC),
    onTertiary = Color(0xFF0E2730),
    tertiaryContainer = Color(0xFF2C4A56),
    onTertiaryContainer = Color(0xFFC6E6F2),
    background = Color(0xFF0F1114),
    onBackground = Color(0xFFE2E5E8),
    surface = Color(0xFF0F1114),
    onSurface = Color(0xFFE2E5E8),
    surfaceVariant = Color(0xFF3A3F45),
    onSurfaceVariant = Color(0xFFBCC2C8),
    inverseSurface = Color(0xFFE2E5E8),
    inverseOnSurface = Color(0xFF2C3034),
    outline = Color(0xFF868D95),
    outlineVariant = Color(0xFF3A3F45),
    surfaceDim = Color(0xFF0F1114),
    surfaceBright = Color(0xFF34383D),
    surfaceContainerLowest = Color(0xFF0A0C0E),
    surfaceContainerLow = Color(0xFF171A1D),
    surfaceContainer = Color(0xFF1B1E22),
    surfaceContainerHigh = Color(0xFF25292D),
    surfaceContainerHighest = Color(0xFF303438),
)

internal val MetalLightColors = lightColorScheme(
    primary = Color(0xFF4F5963),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC6D7E5),
    onPrimaryContainer = Color(0xFF0E1D29),
    inversePrimary = Color(0xFFA9B4BF),
    secondary = Color(0xFF59616A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE1E6),
    onSecondaryContainer = Color(0xFF161C22),
    tertiary = Color(0xFF2F6B80),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC3E6F3),
    onTertiaryContainer = Color(0xFF00202A),
    background = Color(0xFFF3F4F6),
    onBackground = Color(0xFF1A1C1E),
    surface = Color(0xFFF3F4F6),
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFDDE2E7),
    onSurfaceVariant = Color(0xFF42474D),
    inverseSurface = Color(0xFF2E3133),
    inverseOnSurface = Color(0xFFF0F1F3),
    outline = Color(0xFF73787E),
    outlineVariant = Color(0xFFC2C7CD),
    surfaceDim = Color(0xFFD8DADD),
    surfaceBright = Color(0xFFF8F9FA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEEF0F2),
    surfaceContainer = Color(0xFFE8EAED),
    surfaceContainerHigh = Color(0xFFE2E5E8),
    surfaceContainerHighest = Color(0xFFDCDFE2),
)

/**
 * Tighter corners than Material's defaults, towards uapmd-app's 4px frame
 * rounding. This reaches menus, text fields, tooltips, dialogs and surfaces;
 * Material's `Button` takes its pill shape from a fixed token rather than from
 * [Shapes], so buttons are not affected here.
 */
internal val MetalShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

@Composable
fun UapmdTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) MetalDarkColors else MetalLightColors,
        shapes = MetalShapes,
        content = content
    )
}
