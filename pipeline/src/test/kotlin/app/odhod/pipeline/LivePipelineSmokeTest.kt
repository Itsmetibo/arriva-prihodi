package app.odhod.pipeline

import app.odhod.core.model.LjubljanaTime
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Live smoke test against the real DUJPP GTFS feed (`https://dujpp.si/gtfs/dujpp-ijpp.zip`).
 *
 * Tagged `@Tag("live")` so CI unit tests skip it; run explicitly via:
 * `.\gradlew.bat :pipeline:liveSmokeTest`
 */
@Tag("live")
class LivePipelineSmokeTest {
    @Test
    fun `real DUJPP feed passes all safety gates and returns Kranj AP to Ljubljana AP departures`() {
        val repoRoot = Path.of("..").toAbsolutePath().normalize()
        val config = PipelineConfig(
            outputDir = repoRoot.resolve("pipeline/build/out"),
            cacheDir = repoRoot.resolve("data-cache"),
        )
        val result = PipelineRunner().run(config)

        assertTrue(result.routes >= 300, "routes=${result.routes}")
        assertTrue(result.trips >= 4_000, "trips=${result.trips}")
        assertTrue(result.stopTimes >= 80_000, "stopTimes=${result.stopTimes}")
        assertTrue(result.dbGzBytes <= 5L * 1024 * 1024, "odhod.db.gz=${result.dbGzBytes} exceeds 5 MB target")
        assertTrue(result.smokeResult.directTripCount >= 30, "smoke=${result.smokeResult.directTripCount}")

        // Find next weekday in Europe/Ljubljana and print Kranj AP -> Ljubljana AP direct trips
        var nextWeekday: LocalDate = LjubljanaTime.today().plusDays(1)
        while (nextWeekday.dayOfWeek == DayOfWeek.SATURDAY || nextWeekday.dayOfWeek == DayOfWeek.SUNDAY) {
            nextWeekday = nextWeekday.plusDays(1)
        }
        val weekdayTrips = SafetyGates.queryDirectTripsOnDate(
            dbPath = result.dbPath,
            date = nextWeekday,
            fromStation = "Kranj AP",
            toStation = "Ljubljana AP",
        )

        println("=== LIVE SMOKE TEST STATS ===")
        println("feed_version=${result.feedVersion} (${result.feedStart}..${result.feedEnd})")
        println("routes=${result.routes} trips=${result.trips} stop_times=${result.stopTimes} after_midnight=${result.afterMidnightStopTimes}")
        println("stops=${result.stops} stations=${result.stations} services=${result.services} patterns=${result.finalPatterns} (splits=${result.patternSplits})")
        println("footpaths=${result.footpaths} (same_station=${result.sameStationFootpaths}, omitted_far=${result.omittedFarSameStationPairs}, max_spread_m=${result.maxStationSpreadMeters})")
        println("db=${result.dbBytes} bytes, db.gz=${result.dbGzBytes} bytes (${"%.2f".format(result.dbGzBytes / (1024.0 * 1024.0))} MB)")
        println("Kranj AP -> Ljubljana AP on next weekday $nextWeekday: ${weekdayTrips.size} direct trips")
        weekdayTrips.take(5).forEach { t ->
            println("  ${t.routeShortName} ${LjubljanaTime.formatGtfsTimeSeconds(t.depSeconds)} -> ${LjubljanaTime.formatGtfsTimeSeconds(t.arrSeconds)} (${t.tripId})")
        }
        assertTrue(weekdayTrips.isNotEmpty(), "Expected direct trips on next weekday $nextWeekday")
    }
}
