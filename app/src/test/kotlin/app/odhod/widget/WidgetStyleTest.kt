package app.odhod.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStyleTest {
    private fun style(look: WidgetLook, alpha: Int = 100, accent: Int = 0) =
        WidgetStyle(look = look, bgAlphaPercent = alpha, accentIndex = accent, largeText = false)

    private fun alphaOf(argb: Long) = ((argb ushr 24) and 0xFF).toInt()
    private fun rgbOf(argb: Long) = argb and 0xFFFFFF

    @Test fun black_isPureBlackOpaque() =
        assertEquals(0xFF000000L, resolvePalette(style(WidgetLook.BLACK), systemDark = false).bg)

    @Test fun light_isLightBackground() =
        assertEquals(0xF7F8FCL, rgbOf(resolvePalette(style(WidgetLook.LIGHT), systemDark = true).bg))

    @Test fun alpha50_halfTransparentBackground() =
        assertEquals(128, alphaOf(resolvePalette(style(WidgetLook.DARK, alpha = 50), systemDark = false).bg))

    @Test fun seeThrough_fullyTransparentBackground() =
        assertEquals(0, alphaOf(resolvePalette(style(WidgetLook.BLACK, alpha = 0), systemDark = false).bg))

    @Test fun system_followsPhoneDarkMode() {
        assertEquals(
            resolvePalette(style(WidgetLook.DARK), systemDark = false),
            resolvePalette(style(WidgetLook.SYSTEM), systemDark = true),
        )
        assertEquals(
            resolvePalette(style(WidgetLook.LIGHT), systemDark = true),
            resolvePalette(style(WidgetLook.SYSTEM), systemDark = false),
        )
    }

    @Test fun darkLooks_useLightenedAccentAndLightText() {
        val light = resolvePalette(style(WidgetLook.LIGHT), systemDark = false)
        val black = resolvePalette(style(WidgetLook.BLACK), systemDark = false)
        assertNotEquals(light.accent, black.accent)
        assertTrue(rgbOf(black.text) > 0xC0C0C0L)
    }

    @Test fun accentIndexOutOfRange_clampsToFirst() =
        assertEquals(
            resolvePalette(style(WidgetLook.LIGHT, accent = 0), systemDark = false),
            resolvePalette(style(WidgetLook.LIGHT, accent = 99), systemDark = false),
        )

    @Test fun noTurquoiseAccent() {
        assertEquals(6, WIDGET_ACCENTS.size)
        WIDGET_ACCENTS.forEach { argb ->
            val hue = hueOf(argb)
            assertTrue("accent ${argb.toString(16)} hue $hue", hue < 160f || hue > 200f)
        }
    }

    @Test
    fun glassDark_usesWhiteTextOnDarkGlass() {
        val p = resolvePalette(WidgetStyle(look = WidgetLook.GLASS), systemDark = true)
        assertEquals(GlassBackground.DARK, p.glass)
        assertEquals(0xFFFFFFFF, p.text)
        assertTrue((p.muted ushr 24) < 0xFF)
    }

    @Test
    fun glassLight_usesDarkTextOnLightGlass() {
        val p = resolvePalette(WidgetStyle(look = WidgetLook.GLASS), systemDark = false)
        assertEquals(GlassBackground.LIGHT, p.glass)
        assertTrue(((p.text shr 16) and 0xFF) < 0x40)
    }

    @Test
    fun glass_ignoresTheBackgroundChoice() {
        val filled = resolvePalette(WidgetStyle(look = WidgetLook.GLASS, bgAlphaPercent = 100), systemDark = true)
        val clear = resolvePalette(WidgetStyle(look = WidgetLook.GLASS, bgAlphaPercent = 0), systemDark = true)
        assertEquals(filled, clear)
    }

    @Test
    fun frostedDarkAndLight_useFrostedPanelsWithHighContrast() {
        val dark = resolvePalette(WidgetStyle(look = WidgetLook.FROSTED), systemDark = true)
        assertEquals(GlassBackground.FROSTED_DARK, dark.glass)
        assertEquals(0xFFFFFFFF, dark.text)
        assertEquals(0xFFFFFFFF, dark.chipText)

        val light = resolvePalette(WidgetStyle(look = WidgetLook.FROSTED), systemDark = false)
        assertEquals(GlassBackground.FROSTED_LIGHT, light.glass)
        assertTrue(((light.text shr 16) and 0xFF) < 0x30)
    }

    @Test
    fun materialYou_enablesDynamicMaterialColorsWithoutGlassDrawable() {
        val dark = resolvePalette(WidgetStyle(look = WidgetLook.MATERIAL_YOU), systemDark = true)
        assertTrue(dark.useDynamicMaterialColors)
        assertEquals(null, dark.glass)

        val light = resolvePalette(WidgetStyle(look = WidgetLook.MATERIAL_YOU), systemDark = false)
        assertTrue(light.useDynamicMaterialColors)
        assertEquals(null, light.glass)
        assertNotEquals(dark.bg, light.bg)
    }

    @Test
    fun solidAndMaterialLooks_haveNoGlassBackground() {
        WidgetLook.entries.filter { it != WidgetLook.GLASS && it != WidgetLook.FROSTED }.forEach { look ->
            assertEquals(null, resolvePalette(WidgetStyle(look = look), systemDark = true).glass)
        }
    }

    private fun hueOf(argb: Long): Float {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        if (d == 0f) return 0f
        val h = when (max) {
            r -> ((g - b) / d) % 6
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        } * 60f
        return if (h < 0) h + 360f else h
    }
}
