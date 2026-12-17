package app.odhod.util

import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import java.time.Duration
import java.time.Instant

/** Offsets offered by the "Search from" setting, in minutes. */
val SEARCH_OFFSET_CHOICES: List<Int> = listOf(0, 5, 10, 15)

/**
 * Whole minutes until [departure], for an "in 12 min" countdown.
 * Null when the bus left more than ~1 minute ago or is an hour or more away (no countdown shown).
 */
fun minutesUntil(now: Instant, departure: Instant): Int? {
    val seconds = Duration.between(now, departure).seconds
    if (seconds < -59 || seconds >= 3600) return null
    return (seconds / 60).toInt().coerceAtLeast(0)
}

/** Default search start: now plus the user's "Search from" offset (unknown offsets count as 0). */
fun searchStart(now: Instant, offsetMinutes: Int): Instant =
    now.plus(Duration.ofMinutes((if (offsetMinutes in SEARCH_OFFSET_CHOICES) offsetMinutes else 0).toLong()))

/** Plain-text journey summary for sharing. Uses only timetable facts (times, route names, stations). */
fun journeyShareText(
    journey: Journey,
    from: String,
    to: String,
    directLabel: String,
    transfersLabel: (Int) -> String,
): String {
    val routes = journey.legs.filterIsInstance<JourneyLeg.Ride>()
        .joinToString(", ") { it.route.shortName.ifBlank { it.route.longName } }
    val dep = LjubljanaTime.formatTime24h(journey.departure)
    val arr = LjubljanaTime.formatTime24h(journey.arrival)
    val changes = if (journey.transfers == 0) directLabel else transfersLabel(journey.transfers)
    return "$dep → $arr · $routes · $from → $to · $changes"
}
