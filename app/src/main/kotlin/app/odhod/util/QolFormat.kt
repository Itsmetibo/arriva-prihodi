package app.odhod.util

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
