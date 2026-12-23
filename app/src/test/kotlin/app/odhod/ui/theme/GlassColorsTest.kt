package app.odhod.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassColorsTest {
    private val dark = darkColorScheme(primary = Color(0xFFB3C5FF), secondary = Color(0xFFFFB964), tertiary = Color(0xFFCBBCE8))
    private val light = lightColorScheme(primary = Color(0xFF2C3E6B), secondary = Color(0xFF9C5700), tertiary = Color(0xFF5A4C72))

    @Test
    fun black_keepsPureBlackBackdropWithoutGlows() {
        val g = glassColors(blackify(dark), dark = true, black = true)
        assertEquals(Color.Black, g.backdropTop)
        assertEquals(Color.Black, g.backdropBottom)
        assertTrue(g.glows.isEmpty())
    }

    @Test
    fun dark_usesFaintFillAndTopLitHairline() {
        val g = glassColors(dark, dark = true, black = false)
        assertTrue(g.fill.alpha in 0.05f..0.12f)
        assertTrue(g.borderTop.alpha > g.borderBottom.alpha)
        assertEquals(3, g.glows.size)
    }

    @Test
    fun light_usesMostlyOpaqueFrostedFill() {
        val g = glassColors(light, dark = false, black = false)
        assertTrue(g.fill.alpha >= 0.55f)
        assertEquals(3, g.glows.size)
    }

    @Test
    fun glows_comeFromTheColourScheme() {
        val g = glassColors(dark, dark = true, black = false)
        assertEquals(dark.primary.copy(alpha = 1f), g.glows[0].copy(alpha = 1f))
    }

    @Test
    fun frosted_hasRicherSheenAndTranslucentFill() {
        val fDark = frostedColors(dark, dark = true, black = false)
        val fLight = frostedColors(light, dark = false, black = false)
        assertTrue(fDark.sheenTop.alpha > 0f)
        assertTrue(fLight.sheenTop.alpha > 0.25f)
        assertTrue(fLight.fill.alpha in 0.45f..0.65f)
        assertTrue(fDark.borderTop.alpha > glassColors(dark, dark = true, black = false).borderTop.alpha)
        val fBlack = frostedColors(blackify(dark), dark = true, black = true)
        assertTrue(fBlack.glows.isEmpty())
    }

    @Test
    fun materialYou_hasFlatBackdropWithNoGlows() {
        val mLight = materialYouGlassFallback(light, dark = false, black = false)
        val mBlack = materialYouGlassFallback(blackify(dark), dark = true, black = true)
        assertTrue(mLight.glows.isEmpty())
        assertEquals(light.surface, mLight.backdropTop)
        assertEquals(Color.Black, mBlack.backdropTop)
    }
}
