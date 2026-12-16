package app.odhod.core.model

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Canonical GTFS time and service-day math in Europe/Ljubljana.
 *
 * All timetable calculations and user-facing time displays MUST use these helpers
 * so device timezone settings and DST transitions (23 h spring / 25 h autumn) never
 * produce wrong instants.
 */
object LjubljanaTime {
    val ZONE: ZoneId = ZoneId.of("Europe/Ljubljana")

    private val HH_MM_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * GTFS service-day origin: "noon minus 12 hours" in Europe/Ljubljana.
     *
     * Never substitute a fixed 24 h offset from the previous day.
     */
    fun serviceDayStart(serviceDate: LocalDate): Instant =
        serviceDate.atTime(12, 0).atZone(ZONE).minusHours(12).toInstant()

    /**
     * Converts a GTFS time offset (seconds since [serviceDayStart], possibly >= 86,400)
     * on [serviceDate] into its exact UTC [Instant].
     */
    fun gtfsTimeToInstant(serviceDate: LocalDate, secondsSinceServiceDayStart: Int): Instant =
        serviceDayStart(serviceDate).plusSeconds(secondsSinceServiceDayStart.toLong())

    /**
     * Parses a GTFS `H:MM:SS` / `HH:MM:SS` string into seconds since service-day start.
     * Supports hours >= 24 (e.g. `25:30:00` -> `91800`). Never uses `LocalTime.parse`.
     */
    fun parseGtfsTimeSeconds(raw: String): Int {
        val trimmed = raw.trim()
        val firstColon = trimmed.indexOf(':')
        val secondColon = if (firstColon >= 0) trimmed.indexOf(':', firstColon + 1) else -1
        require(firstColon > 0 && secondColon > firstColon + 1 && trimmed.indexOf(':', secondColon + 1) == -1) {
            "Invalid GTFS time format: '$raw'"
        }
        val hours = trimmed.substring(0, firstColon).toIntOrNull()
            ?: throw IllegalArgumentException("Invalid GTFS hours in '$raw'")
        val minutes = trimmed.substring(firstColon + 1, secondColon).toIntOrNull()
            ?: throw IllegalArgumentException("Invalid GTFS minutes in '$raw'")
        val seconds = trimmed.substring(secondColon + 1).toIntOrNull()
            ?: throw IllegalArgumentException("Invalid GTFS seconds in '$raw'")
        require(hours >= 0 && minutes in 0..59 && seconds in 0..59) {
            "Out-of-range GTFS time components in '$raw'"
        }
        return hours * 3600 + minutes * 60 + seconds
    }

    fun formatGtfsTimeSeconds(seconds: Int): String {
        require(seconds >= 0) { "GTFS time seconds must be non-negative: $seconds" }
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return "%02d:%02d:%02d".format(h, m, s)
    }

    fun toLjubljanaZonedDateTime(instant: Instant): ZonedDateTime =
        ZonedDateTime.ofInstant(instant, ZONE)

    fun formatTime24h(instant: Instant): String =
        toLjubljanaZonedDateTime(instant).format(HH_MM_FORMATTER)

    fun formatIsoOffset(instant: Instant): String =
        toLjubljanaZonedDateTime(instant).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    fun localDateOf(instant: Instant): LocalDate =
        toLjubljanaZonedDateTime(instant).toLocalDate()

    fun today(clock: Clock = Clock.systemUTC()): LocalDate =
        LocalDate.now(clock.withZone(ZONE))
}
