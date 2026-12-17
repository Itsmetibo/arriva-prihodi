package app.odhod.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Colours of the glass look. Glass is a translucent layer: [fill] is drawn over the [GlassBackdrop],
 * [borderTop]/[borderBottom] form the hairline "specular" edge (brighter at the top, as light falls from above),
 * and [chrome] tints the blurred floating bars.
 */
@Immutable
data class GlassColors(
    val dark: Boolean,
    val fill: Color,
    val borderTop: Color,
    val borderBottom: Color,
    val chrome: Color,
    val backdropTop: Color,
    val backdropBottom: Color,
    /** Soft colour glows on the backdrop (none in the pure-black theme). */
    val glows: List<Color>,
)

fun glassColors(scheme: ColorScheme, dark: Boolean, black: Boolean): GlassColors = when {
    black -> GlassColors(
        dark = true,
        fill = Color.White.copy(alpha = 0.06f),
        borderTop = Color.White.copy(alpha = 0.16f),
        borderBottom = Color.White.copy(alpha = 0.03f),
        chrome = Color(0xFF0A0A0A).copy(alpha = 0.72f),
        backdropTop = Color.Black,
        backdropBottom = Color.Black,
        glows = emptyList(),
    )
    dark -> GlassColors(
        dark = true,
        fill = Color.White.copy(alpha = 0.08f),
        borderTop = Color.White.copy(alpha = 0.22f),
        borderBottom = Color.White.copy(alpha = 0.04f),
        chrome = Color(0xFF151927).copy(alpha = 0.55f),
        backdropTop = lerp(Color(0xFF0C0F1A), scheme.primary, 0.10f),
        backdropBottom = Color(0xFF06070C),
        glows = listOf(
            scheme.primary.copy(alpha = 0.30f),
            scheme.tertiary.copy(alpha = 0.22f),
            scheme.secondary.copy(alpha = 0.12f),
        ),
    )
    else -> GlassColors(
        dark = false,
        fill = Color.White.copy(alpha = 0.66f),
        borderTop = Color.White.copy(alpha = 0.95f),
        borderBottom = Color.Black.copy(alpha = 0.06f),
        chrome = Color.White.copy(alpha = 0.62f),
        backdropTop = lerp(Color(0xFFF6F7FB), scheme.primary, 0.06f),
        backdropBottom = lerp(Color(0xFFE5E8F2), scheme.tertiary, 0.05f),
        glows = listOf(
            scheme.primary.copy(alpha = 0.18f),
            scheme.tertiary.copy(alpha = 0.14f),
            scheme.secondary.copy(alpha = 0.10f),
        ),
    )
}

val LocalGlass = staticCompositionLocalOf {
    glassColors(androidx.compose.material3.darkColorScheme(), dark = true, black = false)
}

/** Corner radius shared by glass cards; large enough to read as "concentric" with modern phone corners. */
val GlassShape: Shape = RoundedCornerShape(24.dp)

/** Static gradient backdrop with soft colour glows; deliberately not animated (battery). */
@Composable
fun GlassBackdrop(modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(Brush.verticalGradient(listOf(g.backdropTop, g.backdropBottom)))
                // Glow anchors: top-left, right-middle, bottom-left (fractions of width/height, radius in widths).
                val anchors = listOf(
                    Triple(0.10f, 0.06f, 0.85f),
                    Triple(1.00f, 0.42f, 0.75f),
                    Triple(0.15f, 0.92f, 0.90f),
                )
                g.glows.zip(anchors).forEach { (color, a) ->
                    val center = Offset(size.width * a.first, size.height * a.second)
                    val radius = size.width * a.third
                    drawCircle(
                        brush = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius),
                        radius = radius,
                        center = center,
                    )
                }
            },
    )
}

/**
 * A content surface: translucent fill and a hairline edge, without blur (the backdrop behind cards is
 * smooth, so blurring it would cost GPU time and look the same). [tint] keeps the meaning of the
 * container colours it replaces (error, highlight) while staying see-through.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tint: Color = Color.Unspecified,
    shape: Shape = GlassShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    val g = LocalGlass.current
    val fill = if (tint.isSpecified) tint.copy(alpha = if (g.dark) 0.34f else 0.72f) else g.fill
    val contentColor = if (tint.isSpecified) contentColorFor(tint) else MaterialTheme.colorScheme.onSurface
    val clickable = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Column(
            modifier = modifier
                .clip(shape)
                .background(fill)
                .border(1.dp, Brush.verticalGradient(listOf(g.borderTop, g.borderBottom)), shape)
                .then(clickable),
            content = content,
        )
    }
}

/** Material typography with Apple-style large, bold titles. */
val OdhodTypography: Typography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.4).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}
