package de.optibooth.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.CropLandscape
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lens
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.JoinInner
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Timer3
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.automirrored.rounded.ViewQuilt
import androidx.compose.material.icons.rounded.ViewStream
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import de.optibooth.settings.CaptureMode

// Theme tokens (colors, color scheme, glass brush) and the capture-mode icon mapping.
// Shared components live next to it: BoothShutterControl.kt, BoothPills.kt, AfBracket.kt.

internal val GlassBg = Color(0xA6101218)
internal val GlassBorder = Color(0x2EFFFFFF)
internal val AccentChampagne = Color(0xFFE8CFA0)
internal val SurfaceDark = Color(0xFF0D0F13)
internal val SurfaceCard = Color(0xFF171A21)
internal val SurfaceElevated = Color(0xFF20242E)
internal val StatusGreen = Color(0xFF4ADE80)
internal val StatusRed = Color(0xFFF87171)
internal val TextSecondary = Color.White.copy(alpha = 0.74f)

private val BoothDarkColorScheme = darkColorScheme(
    primary = AccentChampagne,
    onPrimary = Color.Black,
    // selected chips, segmented buttons and menu entries, including their icons
    secondaryContainer = AccentChampagne,
    onSecondaryContainer = Color.Black,
    background = SurfaceDark,
    surface = SurfaceCard,
    surfaceVariant = SurfaceElevated,
    onBackground = Color.White,
    onSurface = Color.White,
    error = StatusRed
)

@Composable
internal fun BoothTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BoothDarkColorScheme,
        content = content
    )
}

internal fun glassBorderBrush(highlighted: Boolean = false, accent: Color = AccentChampagne): Brush {
    return if (highlighted) {
        Brush.verticalGradient(
            listOf(accent.copy(alpha = 0.72f), accent.copy(alpha = 0.25f))
        )
    } else {
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.06f))
        )
    }
}

internal fun captureModeIcon(mode: CaptureMode): ImageVector = when (mode) {
    CaptureMode.SINGLE -> Icons.Rounded.CropLandscape
    CaptureMode.BOOMERANG -> Icons.Rounded.AllInclusive
    CaptureMode.STRIP_3, CaptureMode.FILMSTRIP_3, CaptureMode.STRIP_DOUBLE -> Icons.Rounded.ViewStream
    CaptureMode.POLAROID_4 -> Icons.Rounded.PhotoLibrary
    CaptureMode.STORY_3 -> Icons.Rounded.Smartphone
    CaptureMode.HERO_POLAROIDS_4, CaptureMode.RECAP_HERO_4 -> Icons.AutoMirrored.Rounded.ViewQuilt
    CaptureMode.POLAROID_FAN_3 -> Icons.Rounded.Style
    CaptureMode.SHAPE_HEART, CaptureMode.MOSAIC_HEART -> Icons.Rounded.Favorite
    CaptureMode.SHAPE_TREE, CaptureMode.MOSAIC_TREE -> Icons.Rounded.Park
    CaptureMode.SHAPE_BAUBLE, CaptureMode.MOSAIC_BAUBLE -> Icons.Rounded.Lens
    CaptureMode.SHAPE_STAR, CaptureMode.MOSAIC_STAR -> Icons.Rounded.Star
    CaptureMode.SHAPE_RINGS -> Icons.Rounded.JoinInner
    CaptureMode.SHAPE_BALLOONS -> Icons.Rounded.Celebration
    CaptureMode.COUNTDOWN_3 -> Icons.Rounded.Timer3
    CaptureMode.COLLAGE_2, CaptureMode.COLLAGE_3, CaptureMode.COLLAGE_4, CaptureMode.COLLAGE_5, CaptureMode.GRID_4_GOLD,
    CaptureMode.NEW_YEAR_4, CaptureMode.RECAP_YEAR_6, CaptureMode.RECAP_GRID_9 -> Icons.Rounded.GridView
}
