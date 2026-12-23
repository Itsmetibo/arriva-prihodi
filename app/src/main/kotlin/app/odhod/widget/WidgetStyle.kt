package app.odhod.widget

import app.odhod.data.user.MultiWidgetConfigEntity
import app.odhod.data.user.StationWidgetConfigEntity
import app.odhod.data.user.WidgetConfigEntity
import kotlin.math.roundToInt

/**
 * Visual looks supported by every Odhod widget:
 * - [MATERIAL_YOU]: dynamic Android 12+ Pixel/wallpaper colour tokens (falls back to Odhod palette on API 26–30).
 * - [FROSTED]: airy translucent frost panel (~42 % tint) with luminous top sheen and crisp frost edge.
 * - [GLASS]: classic tinted glass panel (~55–60 % tint) with top sheen and hairline edge.
 * - [SYSTEM] / [LIGHT] / [DARK] / [BLACK]: solid or custom-opacity flat panels with 6 non-turquoise accents.
 */
enum class WidgetLook { MATERIAL_YOU, FROSTED, GLASS, SYSTEM, LIGHT, DARK, BLACK }

/**
 * Which panel drawable the widget uses when translucent. Android cannot blur the live wallpaper behind
 * an AppWidget, so Frosted and Glass use layered translucent tint + vertical frost sheen + hairline rim.
 */
enum class GlassBackground { DARK, LIGHT, FROSTED_DARK, FROSTED_LIGHT }

data class WidgetStyle(
    val look: WidgetLook = WidgetLook.SYSTEM,
    val bgAlphaPercent: Int = 100,
    val accentIndex: Int = 0,
    val largeText: Boolean = false,
)

/** Background opacity choices for solid looks: filled, 75 %, 50 %, see-through. */
val WIDGET_BG_ALPHAS: List<Int> = listOf(100, 75, 50, 0)

/** Accent swatches (ARGB). Deliberately no turquoise/teal (hue 160°–200°): no Arriva branding. */
val WIDGET_ACCENTS: List<Long> = listOf(
    0xFF3F51B5, // indigo
    0xFFFFA000, // amber
    0xFF2E7D32, // green
    0xFFC62828, // red
    0xFF7B1FA2, // purple
    0xFFD81B60, // pink
)

/** Colours (ARGB) the widget is drawn with. */
data class WidgetPalette(
    val bg: Long,
    val text: Long,
    val muted: Long,
    val accent: Long,
    val chipBg: Long,
    val chipText: Long = accent,
    /** Non-null for Glass and Frosted looks: draw this layered panel instead of flat [bg]. */
    val glass: GlassBackground? = null,
    /** True for [WidgetLook.MATERIAL_YOU]: Glance resolves dynamic system wallpaper colours at runtime. */
    val useDynamicMaterialColors: Boolean = false,
)

fun WidgetConfigEntity.style(): WidgetStyle = WidgetStyle(
    look = runCatching { WidgetLook.valueOf(look) }.getOrDefault(WidgetLook.SYSTEM),
    bgAlphaPercent = bgAlphaPercent,
    accentIndex = accentIndex,
    largeText = largeText,
)

fun StationWidgetConfigEntity.style(): WidgetStyle = WidgetStyle(
    look = runCatching { WidgetLook.valueOf(look) }.getOrDefault(WidgetLook.MATERIAL_YOU),
    bgAlphaPercent = bgAlphaPercent,
    accentIndex = accentIndex,
    largeText = largeText,
)

fun MultiWidgetConfigEntity.style(): WidgetStyle = WidgetStyle(
    look = runCatching { WidgetLook.valueOf(look) }.getOrDefault(WidgetLook.MATERIAL_YOU),
    bgAlphaPercent = bgAlphaPercent,
    accentIndex = accentIndex,
    largeText = largeText,
)

fun resolvePalette(style: WidgetStyle, systemDark: Boolean): WidgetPalette {
    if (style.look == WidgetLook.MATERIAL_YOU) return materialYouPalette(systemDark)
    if (style.look == WidgetLook.FROSTED) return frostedPalette(style, systemDark)
    if (style.look == WidgetLook.GLASS) return glassPalette(style, systemDark)

    val look = when (style.look) {
        WidgetLook.SYSTEM -> if (systemDark) WidgetLook.DARK else WidgetLook.LIGHT
        else -> style.look
    }
    val baseAccent = WIDGET_ACCENTS.getOrElse(style.accentIndex) { WIDGET_ACCENTS[0] }
    val alphaPercent = style.bgAlphaPercent.coerceIn(0, 100)
    val alphaByte = (255 * alphaPercent / 100f).roundToInt().toLong()
    return when (look) {
        WidgetLook.LIGHT -> {
            val accent = darkenForLightBg(baseAccent)
            WidgetPalette(
                bg = (alphaByte shl 24) or 0xF7F8FC,
                text = 0xFF191C22,
                muted = 0xFF565E71,
                accent = accent,
                chipBg = blend(baseAccent, 0xFFFFFFFF, 0.85f),
                chipText = accent,
            )
        }
        else -> {
            val bgRgb = if (look == WidgetLook.BLACK) 0x000000L else 0x1E1F24L
            val accent = blend(baseAccent, 0xFFFFFFFF, 0.40f)
            WidgetPalette(
                bg = (alphaByte shl 24) or bgRgb,
                text = if (look == WidgetLook.BLACK) 0xFFF0F0F0 else 0xFFE3E2E9,
                muted = 0xFFA9ADBA,
                accent = accent,
                chipBg = blend(baseAccent, 0xFF000000 or bgRgb, 0.70f),
                chipText = accent,
            )
        }
    }
}

private fun materialYouPalette(systemDark: Boolean): WidgetPalette = if (systemDark) {
    WidgetPalette(
        bg = 0xFF1E2028,
        text = 0xFFE3E2E9,
        muted = 0xFFA9ADBA,
        accent = 0xFFB3C5FF,
        chipBg = 0xFF273966,
        chipText = 0xFFDCE4FF,
        glass = null,
        useDynamicMaterialColors = true,
    )
} else {
    WidgetPalette(
        bg = 0xFFF2F3FA,
        text = 0xFF191C22,
        muted = 0xFF565E71,
        accent = 0xFF2C3E6B,
        chipBg = 0xFFDCE4FF,
        chipText = 0xFF0E1D42,
        glass = null,
        useDynamicMaterialColors = true,
    )
}

private fun frostedPalette(style: WidgetStyle, systemDark: Boolean): WidgetPalette {
    val baseAccent = WIDGET_ACCENTS.getOrElse(style.accentIndex) { WIDGET_ACCENTS[0] }
    return if (systemDark) {
        val accent = blend(baseAccent, 0xFFFFFFFF, 0.65f)
        WidgetPalette(
            bg = 0x00000000,
            text = 0xFFFFFFFF,
            muted = 0xD9FFFFFF,
            accent = accent,
            chipBg = 0x40FFFFFF,
            chipText = 0xFFFFFFFF,
            glass = GlassBackground.FROSTED_DARK,
        )
    } else {
        val accent = darkenForLightBg(baseAccent)
        WidgetPalette(
            bg = 0x00000000,
            text = 0xFF11131A,
            muted = 0xFF313747,
            accent = accent,
            chipBg = (0xBF000000) or (blend(baseAccent, 0xFFFFFFFF, 0.82f) and 0xFFFFFF),
            chipText = accent,
            glass = GlassBackground.FROSTED_LIGHT,
        )
    }
}

private fun glassPalette(style: WidgetStyle, systemDark: Boolean): WidgetPalette {
    val baseAccent = WIDGET_ACCENTS.getOrElse(style.accentIndex) { WIDGET_ACCENTS[0] }
    return if (systemDark) {
        val accent = blend(baseAccent, 0xFFFFFFFF, 0.60f)
        WidgetPalette(
            bg = 0x00000000,
            text = 0xFFFFFFFF,
            muted = 0xCCFFFFFF,
            accent = accent,
            chipBg = 0x33FFFFFF,
            chipText = accent,
            glass = GlassBackground.DARK,
        )
    } else {
        val accent = darkenForLightBg(baseAccent)
        WidgetPalette(
            bg = 0x00000000,
            text = 0xFF14161C,
            muted = 0xFF3F4555,
            accent = accent,
            chipBg = (0xCC000000) or (blend(baseAccent, 0xFFFFFFFF, 0.80f) and 0xFFFFFF),
            chipText = accent,
            glass = GlassBackground.LIGHT,
        )
    }
}

/** Amber is too pale as text on a light background; deepen it a little. Others are already dark enough. */
private fun darkenForLightBg(argb: Long): Long =
    if (argb == 0xFFFFA000) blend(argb, 0xFF000000, 0.30f) else argb

/** Mixes [from] toward [to] by [amount] (0 = from, 1 = to). Result is opaque. */
private fun blend(from: Long, to: Long, amount: Float): Long {
    fun ch(c: Long, shift: Int) = ((c shr shift) and 0xFF).toInt()
    fun mix(shift: Int) = (ch(from, shift) + (ch(to, shift) - ch(from, shift)) * amount).roundToInt().coerceIn(0, 255).toLong()
    return 0xFF000000 or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
}
