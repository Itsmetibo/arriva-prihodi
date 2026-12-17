package app.odhod.util

import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.RouteInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class QolFormatTest {
    private val t = Instant.parse("2026-12-17T04:00:00Z")

    @Test fun minutesUntil_sameInstant_isZero() = assertEquals(0, minutesUntil(t, t))
    @Test fun minutesUntil_floorsToWholeMinutes() = assertEquals(12, minutesUntil(t, t + Duration.ofSeconds(750)))
    @Test fun minutesUntil_anHourAway_isHidden() = assertNull(minutesUntil(t, t + Duration.ofMinutes(60)))
    @Test fun minutesUntil_alreadyLeft_isHidden() = assertNull(minutesUntil(t, t - Duration.ofMinutes(2)))
    @Test fun minutesUntil_justLeftWithinAMinute_isZero() = assertEquals(0, minutesUntil(t, t - Duration.ofSeconds(30)))

    @Test fun searchStart_addsAllowedOffset() = assertEquals(t + Duration.ofMinutes(10), searchStart(t, 10))
    @Test fun searchStart_invalidOffset_isNow() = assertEquals(t, searchStart(t, 7))

    @Test
    fun journeyShareText_directJourney() {
        val ride = JourneyLeg.Ride(
            route = RouteInfo("r", "A6330", "Kranj - Ljubljana", null, null, null),
            tripId = "493776",
            serviceDate = LocalDate.of(2026, 12, 17),
            lastStationName = "Ljubljana AP",
            fromStopId = "1", fromStationId = 1, fromStationName = "Kranj AP",
            toStopId = "2", toStationId = 2, toStationName = "Ljubljana AP",
            departure = Instant.parse("2026-12-17T04:25:00Z"),
            arrival = Instant.parse("2026-12-17T05:04:00Z"),
            intermediateStops = emptyList(),
        )
        val text = journeyShareText(
            journey = Journey(listOf(ride)),
            from = "Kranj AP",
            to = "Ljubljana AP",
            directLabel = "Direct",
            transfersLabel = { n -> "$n transfers" },
        )
        assertEquals("05:25 → 06:04 · A6330 · Kranj AP → Ljubljana AP · Direct", text)
    }
}
