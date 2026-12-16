package app.odhod.core.model

import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared walking-distance and walking-duration formulas used by both `:pipeline`
 * (precomputing footpaths) and `:core:routing` / `:app` ("My location" & nearby list).
 */
object GeoDistance {
    const val EARTH_RADIUS_METERS: Double = 6_371_000.0
    const val WALK_DETOUR_FACTOR: Double = 1.3
    const val WALK_SPEED_MPS: Double = 1.25 // 4.5 km/h
    const val MAX_CROSS_STATION_FOOTPATH_METERS: Int = 1_000
    const val MAX_SAME_STATION_FOOTPATH_METERS: Int = 1_500

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (lat1 == lat2 && lon1 == lon2) return 0.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val sinLat = sin(dLat / 2.0)
        val sinLon = sin(dLon / 2.0)
        val a = (sinLat * sinLat) + cos(rLat1) * cos(rLat2) * (sinLon * sinLon)
        val c = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Walking distance in metres: haversine * 1.3 detour factor, rounded to nearest metre.
     */
    fun walkingMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int =
        (haversineMeters(lat1, lon1, lat2, lon2) * WALK_DETOUR_FACTOR).roundToInt()

    /**
     * Walking time in seconds at 4.5 km/h (1.25 m/s), rounded up to whole minutes.
     * `0` metres -> `0` seconds; `1..75` m -> `60` s; `210` m -> `180` s.
     */
    fun walkingSeconds(walkingMeters: Int): Int {
        if (walkingMeters <= 0) return 0
        val minutes = ceil(walkingMeters / (WALK_SPEED_MPS * 60.0)).toInt()
        return minutes * 60
    }
}
