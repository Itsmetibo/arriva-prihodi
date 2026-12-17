package app.odhod.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeRevealTest {
    @Test
    fun atRest_revealsNothing() = assertEquals(0f, revealedSwipeWidthPx(0f), 0f)

    @Test
    fun swipedLeft_revealsExactlyTheGap() = assertEquals(120f, revealedSwipeWidthPx(-120f), 0f)

    @Test
    fun overshootRight_revealsNothing() = assertEquals(0f, revealedSwipeWidthPx(15f), 0f)
}
