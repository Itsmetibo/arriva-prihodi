package app.odhod.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeColorsTest {
    @Test
    fun blackify_setsPureBlackBackgrounds() {
        val scheme = blackify(darkColorScheme(primary = Color(0xFFB3C5FF)))
        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.Black, scheme.surfaceContainer)
        assertEquals(Color(0xFFB3C5FF), scheme.primary)
    }
}
