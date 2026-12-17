package app.odhod.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant

class QolFormatTest {
    private val t = Instant.parse("2026-12-17T04:00:00Z")

    @Test fun minutesUntil_sameInstant_isZero() = assertEquals(0, minutesUntil(t, t))
    @Test fun minutesUntil_floorsToWholeMinutes() = assertEquals(12, minutesUntil(t, t + Duration.ofSeconds(750)))
    @Test fun minutesUntil_anHourAway_isHidden() = assertNull(minutesUntil(t, t + Duration.ofMinutes(60)))
    @Test fun minutesUntil_alreadyLeft_isHidden() = assertNull(minutesUntil(t, t - Duration.ofMinutes(2)))
    @Test fun minutesUntil_justLeftWithinAMinute_isZero() = assertEquals(0, minutesUntil(t, t - Duration.ofSeconds(30)))

    @Test fun searchStart_addsAllowedOffset() = assertEquals(t + Duration.ofMinutes(10), searchStart(t, 10))
    @Test fun searchStart_invalidOffset_isNow() = assertEquals(t, searchStart(t, 7))
}
