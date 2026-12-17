package app.odhod.shortcuts

import org.junit.Assert.assertEquals
import org.junit.Test

class FavouriteShortcutsTest {
    @Test fun shortLabel_fitsAsIs() =
        assertEquals("Kranj AP → Ljubljana AP", shortcutShortLabel("Kranj AP", "Ljubljana AP"))

    @Test fun longLabel_truncatedTo25WithEllipsis() {
        val label = shortcutShortLabel("Ljubljana Bavarski dvor", "Škofja Loka AP")
        assertEquals(25, label.length)
        assertEquals("Ljubljana Bavarski dvor →…".take(24) + "…", label)
    }

    @Test fun onlyFirstThreeFavouritesBecomeShortcuts() =
        assertEquals(listOf(1L, 2L, 3L), shortcutFavouriteIds(listOf(1L, 2L, 3L, 4L, 5L)))
}
