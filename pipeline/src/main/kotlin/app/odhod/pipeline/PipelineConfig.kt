package app.odhod.pipeline

import app.odhod.core.model.LjubljanaTime
import app.odhod.core.model.TimetableSchema
import java.nio.file.Path
import java.time.LocalDate

data class PipelineConfig(
    val outputDir: Path = Path.of("pipeline", "build", "out"),
    val cacheDir: Path = Path.of("data-cache"),
    val inputZip: Path? = null,
    val inputDir: Path? = null,
    val sourceUrl: String = TimetableSchema.DEFAULT_GTFS_URL,
    val today: LocalDate = LjubljanaTime.today(),
    val minRoutes: Int = 300,
    val minTrips: Int = 4_000,
    val minStopTimes: Int = 80_000,
    val minFeedEndDaysAhead: Long = 30L,
    val maxDbGzBytes: Long = 15L * 1024L * 1024L,
    val minSmokeTrips: Int = 30,
    val smokeFromStation: String = "Kranj AP",
    val smokeToStation: String = "Ljubljana AP",
)

class PipelineGateException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

data class SmokeTripSummary(
    val routeShortName: String,
    val tripId: String,
    val depSeconds: Int,
    val arrSeconds: Int,
)

data class SmokeQueryResult(
    val busiestDate: LocalDate,
    val busiestDateActiveTrips: Int,
    val fromStation: String,
    val toStation: String,
    val directTripCount: Int,
    val firstTrips: List<SmokeTripSummary>,
)

data class PipelineRunResult(
    val dbPath: Path,
    val dbGzPath: Path,
    val manifestPath: Path,
    val lastRunPath: Path,
    val feedVersion: String,
    val feedStart: LocalDate,
    val feedEnd: LocalDate,
    val routes: Int,
    val trips: Int,
    val stopTimes: Int,
    val afterMidnightStopTimes: Int,
    val stops: Int,
    val stations: Int,
    val services: Int,
    val basePatterns: Int,
    val finalPatterns: Int,
    val patternSplits: Int,
    val footpaths: Int,
    val sameStationFootpaths: Int,
    val omittedFarSameStationPairs: Int,
    val maxStationSpreadMeters: Int,
    val dbBytes: Long,
    val dbGzBytes: Long,
    val dbGzSha256: String,
    val sourceSha256: String,
    val smokeResult: SmokeQueryResult,
)
