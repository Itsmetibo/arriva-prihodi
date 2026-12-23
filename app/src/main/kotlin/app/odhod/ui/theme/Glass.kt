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
import app.odhod.data.settings.AppStyle

/**
 * Colours of the translucent surface styles (Glass and Frosted).
 * [fill] is drawn over [GlassBackdrop], [borderTop]/[borderBottom] form the specular hairline edge,
 * [sheenTop] adds a soft frosted top highlight (stronger in Frosted), and [chrome] tints floating bars.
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
    /** Soft colour glows on the backdrop (none in the pure-black or Material You theme). */
    val glows: List<Color>,
    val sheenTop: Color = Color.Transparent,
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
        chrome = Color(0xFF151927).copy(alpha = 0.38f),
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
        fill = Color.White.copy(alpha = 0.72f),
        borderTop = Color.White.copy(alpha = 0.95f),
        borderBottom = Color.Black.copy(alpha = 0.09f),
        chrome = Color.White.copy(alpha = 0.50f),
        backdropTop = lerp(Color(0xFFF6F7FB), scheme.primary, 0.06f),
        backdropBottom = lerp(Color(0xFFE5E8F2), scheme.tertiary, 0.05f),
        glows = listOf(
            scheme.primary.copy(alpha = 0.18f),
            scheme.tertiary.copy(alpha = 0.14f),
            scheme.secondary.copy(alpha = 0.10f),
        ),
    )
}

/**
 * Deeper frosted/translucent surface palette: richer luminous aurora behind cards, milkier translucent
 * fills so the backdrop softly shows through, and a brighter top specular sheen + hairline rim.
 */
fun frostedColors(scheme: ColorScheme, dark: Boolean, black: Boolean): GlassColors = when {
    black -> GlassColors(
        dark = true,
        fill = Color.White.copy(alpha = 0.10f),
        borderTop = Color.White.copy(alpha = 0.28f),
        borderBottom = Color.White.copy(alpha = 0.06f),
        chrome = Color(0xFF101218).copy(alpha = 0.64f),
        backdropTop = Color.Black,
        backdropBottom = Color.Black,
        glows = emptyList(),
        sheenTop = Color.White.copy(alpha = 0.08f),
    )
    dark -> GlassColors(
        dark = true,
        fill = lerp(Color.White, scheme.primaryContainer, 0.16f).copy(alpha = 0.13f),
        borderTop = Color.White.copy(alpha = 0.34f),
        borderBottom = Color.White.copy(alpha = 0.07f),
        chrome = lerp(Color(0xFF1A2033), scheme.primary, 0.14f).copy(alpha = 0.44f),
        backdropTop = lerp(Color(0xFF101528), scheme.primary, 0.22f),
        backdropBottom = lerp(Color(0xFF090C16), scheme.tertiary, 0.14f),
        glows = listOf(
            scheme.primary.copy(alpha = 0.42f),
            scheme.tertiary.copy(alpha = 0.34f),
            scheme.secondary.copy(alpha = 0.20f),
        ),
        sheenTop = Color.White.copy(alpha = 0.12f),
    )
    else -> GlassColors(
        dark = false,
        fill = Color.White.copy(alpha = 0.56f),
        borderTop = Color.White.copy(alpha = 0.98f),
        borderBottom = scheme.primary.copy(alpha = 0.14f),
        chrome = Color.White.copy(alpha = 0.46f),
        backdropTop = lerp(Color(0xFFEBEFF9), scheme.primary, 0.14f),
        backdropBottom = lerp(Color(0xFFDCE2F2), scheme.tertiary, 0.12f),
        glows = listOf(
            scheme.primary.copy(alpha = 0.28f),
            scheme.tertiary.copy(alpha = 0.24f),
            scheme.secondary.copy(alpha = 0.18f),
        ),
        sheenTop = Color.White.copy(alpha = 0.42f),
    )
}

/** Pure Material You / Pixel OS colours (flat tonal surfaces, no glows or translucency). */
fun materialYouGlassFallback(scheme: ColorScheme, dark: Boolean, black: Boolean): GlassColors = GlassColors(
    dark = dark,
    fill = if (black) Color(0xFF121212) else scheme.surfaceContainerLow,
    borderTop = if (black) Color.White.copy(alpha = 0.12f) else Color.Transparent,
    borderBottom = if (black) Color.White.copy(alpha = 0.08f) else Color.Transparent,
    chrome = if (black) Color(0xFF0E0E0E) else scheme.surfaceContainer,
    backdropTop = if (black) Color.Black else scheme.surface,
    backdropBottom = if (black) Color.Black else scheme.surface,
    glows = emptyList(),
)

val LocalGlass = staticCompositionLocalOf {
    glassColors(androidx.compose.material3.darkColorScheme(), dark = true, black = false)
}

val LocalAppStyle = staticCompositionLocalOf { AppStyle.GLASS }

/** True when real-time GPU blur (Haze RenderEffect) should be used on translucent chrome. */
val LocalBlurEnabled = staticCompositionLocalOf { true }

/** Corner radius shared by cards across Glass, Frosted, and Material You Expressive. */
val GlassShape: Shape = RoundedCornerShape(24.dp)

/**
 * Static backdrop adapted to [LocalAppStyle]:
 * - [AppStyle.MATERIAL_YOU]: crisp flat Material 3 `surface` (zero extra overdraw).
 * - [AppStyle.GLASS] / [AppStyle.FROSTED]: static gradient canvas with soft theme-derived colour glows.
 */
@Composable
fun GlassBackdrop(modifier: Modifier = Modifier) {
    val style = LocalAppStyle.current
    val g = LocalGlass.current
    if (style == AppStyle.MATERIAL_YOU) {
        Box(modifier = modifier.fillMaxSize().background(g.backdropTop))
        return
    }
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
 * Content surface adapting seamlessly to [LocalAppStyle]:
 * - [AppStyle.MATERIAL_YOU]: solid Material 3 Expressive tonal container (`surfaceContainerLow` or full [tint]).
 * - [AppStyle.GLASS]: translucent fill with hairline specular edge.
 * - [AppStyle.FROSTED]: milkier translucent frost fill + soft vertical top sheen + crisp frosted rim.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tint: Color = Color.Unspecified,
    shape: Shape = GlassShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalAppStyle.current
    val g = LocalGlass.current
    val clickable = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    if (style == AppStyle.MATERIAL_YOU) {
        val container = if (tint.isSpecified) tint else g.fill
        val contentColor = if (tint.isSpecified) contentColorFor(tint) else MaterialTheme.colorScheme.onSurface
        val borderMod = if (g.borderTop.alpha > 0f) {
            Modifier.border(1.dp, g.borderTop, shape)
        } else {
            Modifier
        }
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Column(
                modifier = modifier
                    .clip(shape)
                    .background(container)
                    .then(borderMod)
                    .then(clickable),
                content = content,
            )
        }
        return
    }

    val tintAlpha = when (style) {
        AppStyle.FROSTED -> if (g.dark) 0.42f else 0.62f
        else -> if (g.dark) 0.34f else 0.72f
    }
    val fill = if (tint.isSpecified) tint.copy(alpha = tintAlpha) else g.fill
    val contentColor = if (tint.isSpecified) contentColorFor(tint) else MaterialTheme.colorScheme.onSurface
    val sheenMod = if (g.sheenTop.alpha > 0f) {
        Modifier.background(Brush.verticalGradient(0f to g.sheenTop, 0.45f to Color.Transparent))
    } else {
        Modifier
    }
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Column(
            modifier = modifier
                .clip(shape)
                .background(fill)
                .then(sheenMod)
                .border(1.dp, Brush.verticalGradient(listOf(g.borderTop, g.borderBottom)), shape)
                .then(clickable),
            content = content,
        )
    }
}

/** Typography for Glass & Frosted: large bold titles. */
val OdhodTypography: Typography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.4).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Typography for Material You / Pixel OS: clean Material 3 Expressive hierarchy. */
val PixelTypography: Typography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.25).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Medium),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}
