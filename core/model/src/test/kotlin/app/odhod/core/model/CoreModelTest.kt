package app.odhod.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.TimeZone

class CoreModelTest {
    @Test
    fun `serviceDayStart matches Europe Ljubljana DST transitions`() {
        // Spring 2027-03-27 / 2027-03-28 (23 h gap)
        assertEquals(
            Instant.parse("2027-03-26T23:00:00Z"),
            LjubljanaTime.serviceDayStart(LocalDate.of(2027, 3, 27)),
        )
        assertEquals(
            Instant.parse("2027-03-27T22:00:00Z"),
            LjubljanaTime.serviceDayStart(LocalDate.of(2027, 3, 28)),
        )
        assertEquals(
            "2027-03-28T01:30:00+01:00",
            LjubljanaTime.formatIsoOffset(
                LjubljanaTime.gtfsTimeToInstant(
                    LocalDate.of(2027, 3, 27),
                    LjubljanaTime.parseGtfsTimeSeconds("25:30:00"),
                ),
            ),
        )
        assertEquals(
            "2027-03-28T03:30:00+02:00",
            LjubljanaTime.formatIsoOffset(
                LjubljanaTime.gtfsTimeToInstant(
                    LocalDate.of(2027, 3, 27),
                    LjubljanaTime.parseGtfsTimeSeconds("26:30:00"),
                ),
            ),
        )
        assertEquals(
            "2027-03-28T00:00:00+01:00",
            LjubljanaTime.formatIsoOffset(
                LjubljanaTime.gtfsTimeToInstant(
                    LocalDate.of(2027, 3, 28),
                    LjubljanaTime.parseGtfsTimeSeconds("01:00:00"),
                ),
            ),
        )
        assertEquals(
            "2027-03-28T08:00:00+02:00",
            LjubljanaTime.formatIsoOffset(
                LjubljanaTime.gtfsTimeToInstant(
                    LocalDate.of(2027, 3, 28),
                    LjubljanaTime.parseGtfsTimeSeconds("08:00:00"),
                ),
            ),
        )

        // Autumn 2027-10-30 / 2027-10-31 (25 h gap)
        assertEquals(
            Instant.parse("2027-10-29T22:00:00Z"),
            LjubljanaTime.serviceDayStart(LocalDate.of(2027, 10, 30)),
        )
        assertEquals(
            Instant.parse("2027-10-30T23:00:00Z"),
            LjubljanaTime.serviceDayStart(LocalDate.of(2027, 10, 31)),
        )
        assertEquals(
            "2027-10-31T00:30:00+02:00",
            LjubljanaTime.formatIsoOffset(
                LjubljanaTime.gtfsTimeToInstant(
                    LocalDate.of(2027, 10, 30),
                    LjubljanaTime.parseGtfsTimeSeconds("24:30:00"),
                ),
            ),
        )
        assertEquals(
            "2027-10-31T06:00:00+01:00",
            LjubljanaTime.formatIsoOffset(
                LjubljanaTime.gtfsTimeToInstant(
                    LocalDate.of(2027, 10, 31),
                    LjubljanaTime.parseGtfsTimeSeconds("06:00:00"),
                ),
            ),
        )
    }

    @Test
    fun `LjubljanaTime is independent of JVM default timezone`() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val instant = LjubljanaTime.gtfsTimeToInstant(LocalDate.of(2026, 12, 17), 4 * 3600 + 25 * 60)
            assertEquals("04:25", LjubljanaTime.formatTime24h(instant))
            assertEquals("2026-12-17T04:25:00+01:00", LjubljanaTime.formatIsoOffset(instant))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `parseGtfsTimeSeconds handles hours over 24 and rejects invalid strings`() {
        assertEquals(0, LjubljanaTime.parseGtfsTimeSeconds("0:00:00"))
        assertEquals(86400, LjubljanaTime.parseGtfsTimeSeconds("24:00:00"))
        assertEquals(91800, LjubljanaTime.parseGtfsTimeSeconds("25:30:00"))
        assertThrows(IllegalArgumentException::class.java) {
            LjubljanaTime.parseGtfsTimeSeconds("12:60:00")
        }
        assertThrows(IllegalArgumentException::class.java) {
            LjubljanaTime.parseGtfsTimeSeconds("bad")
        }
    }

    @Test
    fun `foldStationName strips Slovenian and Latin diacritics including uppercase`() {
        assertEquals("ljubljana sentvid", StationNameFolding.fold("Ljubljana Šentvid"))
        assertEquals("sentvid", StationNameFolding.fold("ŠENTVID"))
        assertEquals("crnomelj", StationNameFolding.fold("Črnomelj"))
        assertEquals("zalec", StationNameFolding.fold("Žalec"))
        assertEquals("dakovo", StationNameFolding.fold("Đakovo"))
        assertEquals("dakovo", StationNameFolding.fold("đakovo"))
        assertEquals("cuprija", StationNameFolding.fold("Ćuprija"))
        assertEquals("kranj zlato polje p+r", StationNameFolding.fold("Kranj Zlato polje P+R"))
    }

    @Test
    fun `walkingSeconds matches ceil of meters divided by 75 times 60`() {
        assertEquals(0, GeoDistance.walkingSeconds(0))
        assertEquals(60, GeoDistance.walkingSeconds(1))
        assertEquals(60, GeoDistance.walkingSeconds(75))
        assertEquals(120, GeoDistance.walkingSeconds(76))
        assertEquals(180, GeoDistance.walkingSeconds(210))
    }

    @Test
    fun `serviceCalendarBitset encodes LSB first with exact boundary handling`() {
        val start = LocalDate.of(2026, 12, 1)
        val end = LocalDate.of(2026, 12, 10)
        val activeDates = setOf(
            LocalDate.of(2026, 12, 1), // index 0 -> byte 0, bit 0 (0x01)
            LocalDate.of(2026, 12, 3), // index 2 -> byte 0, bit 2 (0x04)
            LocalDate.of(2026, 12, 9), // index 8 -> byte 1, bit 0 (0x01)
            LocalDate.of(2026, 12, 10), // index 9 -> byte 1, bit 1 (0x02)
        )
        val bits = ServiceCalendarBitset.build(start, end) { it in activeDates }
        assertEquals(2, bits.size)
        assertEquals(0x05.toByte(), bits[0])
        assertEquals(0x03.toByte(), bits[1])

        assertTrue(ServiceCalendarBitset.isActive(start, end, bits, LocalDate.of(2026, 12, 1)))
        assertFalse(ServiceCalendarBitset.isActive(start, end, bits, LocalDate.of(2026, 12, 2)))
        assertTrue(ServiceCalendarBitset.isActive(start, end, bits, LocalDate.of(2026, 12, 10)))
        assertFalse(ServiceCalendarBitset.isActive(start, end, bits, LocalDate.of(2026, 11, 30)))
        assertFalse(ServiceCalendarBitset.isActive(start, end, bits, LocalDate.of(2026, 12, 11)))
    }
}
