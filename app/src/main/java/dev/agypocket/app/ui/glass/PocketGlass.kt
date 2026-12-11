package dev.agypocket.app.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.agypocket.app.ui.theme.PocketLayout

/**
 * An Android, regular-material-inspired control surface. Deliberately only a near-opaque
 * tonal wash and a lit edge: no realtime blur, render capture or motion is required.
 * Use on one enclosing surface per toolbar/composer (never on individual content cards).
 */
@Composable
fun Modifier.pocketGlass(
    shape: Shape = RoundedCornerShape(PocketLayout.GlassCorner),
    elevation: Dp = 6.dp,
    solid: Boolean = false,
): Modifier {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.35f
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val opaque = solid || largeText
    val through = if (opaque) 1f else 0.94f
    val tone = if (dark) Color(0xFF222940) else Color(0xFFFFFFFF)
    val top = lerp(colors.surface, tone, if (dark) 0.55f else 0.72f)
    val bottom = lerp(colors.surface, colors.primaryContainer, if (dark) 0.24f else 0.12f)
    val fill = Brush.verticalGradient(
        0f to top.copy(alpha = through),
        0.26f to lerp(top, bottom, 0.28f).copy(alpha = through),
        1f to bottom.copy(alpha = through),
    )
    val rim = Brush.verticalGradient(
        0f to if (dark) Color(0xFF8292BD).copy(alpha = 0.48f) else Color.White,
        0.32f to colors.outlineVariant.copy(alpha = if (dark) 0.63f else 0.56f),
        1f to colors.outlineVariant.copy(alpha = if (dark) 0.82f else 0.94f),
    )
    return this
        .shadow(elevation = elevation, shape = shape, clip = false)
        .clip(shape)
        .background(fill)
        .border(1.dp, rim, shape)
}

/** Restrained canvas light, not a background image or glass over the reading layer. */
@Composable
fun Modifier.pocketCanvas(): Modifier {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.35f
    val largeText = LocalDensity.current.fontScale >= 1.3f
    return this.drawWithCache {
        val wash = if (largeText) null else Brush.radialGradient(
            colors = listOf(
                colors.primary.copy(alpha = if (dark) 0.075f else 0.055f),
                Color.Transparent,
            ),
            center = Offset(size.width * 0.42f, size.height * 0.08f),
            radius = (size.maxDimension * 0.74f).coerceAtLeast(1f),
        )
        onDrawBehind {
            drawRect(colors.background)
            wash?.let { drawRect(it) }
        }
    }
}