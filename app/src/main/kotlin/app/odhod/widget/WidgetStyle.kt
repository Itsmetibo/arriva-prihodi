package app.odhod.widget

import app.odhod.data.user.WidgetConfigEntity
import kotlin.math.roundToInt

/** GLASS: a see-through tinted panel that follows the phone's light/dark mode. */
enum class WidgetLook { GLASS, SYSTEM, LIGHT, DARK, BLACK }

/**
 * Which glass panel drawable the widget uses. Android cannot blur the wallpaper behind a widget,
 * so "glass" is a tint with a hairline edge and a soft top sheen, not a real blur.
 */
enum class GlassBackground { DARK, LIGHT }

data class WidgetStyle(
    val look: WidgetLook = WidgetLook.SYSTEM,
    val bgAlphaPercent: Int = 100,
    val accentIndex: Int = 0,
    val largeText: Boolean = false,
)

/** Background opacity choices: filled, 75 %, 50 %, see-through. */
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
    /** Non-null for the Glass look: draw this panel instead of the flat [bg] colour. */
    val glass: GlassBackground? = null,
)

fun WidgetConfigEntity.style(): WidgetStyle = WidgetStyle(
    look = runCatching { WidgetLook.valueOf(look) }.getOrDefault(WidgetLook.SYSTEM),
    bgAlphaPercent = bgAlphaPercent,
    accentIndex = accentIndex,
    largeText = largeText,
)

fun resolvePalette(style: WidgetStyle, systemDark: Boolean): WidgetPalette {
    if (style.look == WidgetLook.GLASS) return glassPalette(style, systemDark)
    val look = when (style.look) {
        WidgetLook.SYSTEM -> if (systemDark) WidgetLook.DARK else WidgetLook.LIGHT
        else -> style.look
    }
    val baseAccent = WIDGET_ACCENTS.getOrElse(style.accentIndex) { WIDGET_ACCENTS[0] }
    val alphaPercent = style.bgAlphaPercent.coerceIn(0, 100)
    val alphaByte = (255 * alphaPercent / 100f).roundToInt().toLong()
    return when (look) {
        WidgetLook.LIGHT -> WidgetPalette(
            bg = (alphaByte shl 24) or 0xF7F8FC,
            text = 0xFF191C22,
            muted = 0xFF565E71,
            accent = darkenForLightBg(baseAccent),
            chipBg = blend(baseAccent, 0xFFFFFFFF, 0.85f),
        )
        else -> {
            val bgRgb = if (look == WidgetLook.BLACK) 0x000000L else 0x1E1F24L
            val accent = blend(baseAccent, 0xFFFFFFFF, 0.40f)
            WidgetPalette(
                bg = (alphaByte shl 24) or bgRgb,
                text = if (look == WidgetLook.BLACK) 0xFFF0F0F0 else 0xFFE3E2E9,
                muted = 0xFFA9ADBA,
                accent = accent,
                chipBg = blend(baseAccent, 0xFF000000 or bgRgb, 0.70f),
            )
        }
    }
}

private fun glassPalette(style: WidgetStyle, systemDark: Boolean): WidgetPalette {
    val baseAccent = WIDGET_ACCENTS.getOrElse(style.accentIndex) { WIDGET_ACCENTS[0] }
    return if (systemDark) {
        WidgetPalette(
            bg = 0x00000000,
            text = 0xFFFFFFFF,
            muted = 0xCCFFFFFF,
            accent = blend(baseAccent, 0xFFFFFFFF, 0.60f),
            chipBg = 0x33FFFFFF,
            glass = GlassBackground.DARK,
        )
    } else {
        WidgetPalette(
            bg = 0x00000000,
            text = 0xFF14161C,
            muted = 0xFF3F4555,
            accent = darkenForLightBg(baseAccent),
            chipBg = (0xCC000000) or (blend(baseAccent, 0xFFFFFFFF, 0.80f) and 0xFFFFFF),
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
