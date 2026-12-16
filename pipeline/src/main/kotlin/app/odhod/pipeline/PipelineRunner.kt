package app.odhod.pipeline

import app.odhod.core.model.LastRunInfo
import app.odhod.core.model.TimetableManifest
import app.odhod.core.model.TimetableSchema
import app.odhod.core.model.TimetableStats
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * End-to-end orchestrator for `:pipeline`.
 *
 * Stages all build outputs in a temporary directory and moves them into `config.outputDir`
 * ONLY after every safety gate passes, so a failed run never leaves bad artifacts where an
 * uploader could pick them up.
 */
class PipelineRunner(
    private val downloader: GtfsDownloader = GtfsDownloader(),
    private val clock: Clock = Clock.systemUTC(),
) {
    private val json = Json { prettyPrint = true }

    fun run(config: PipelineConfig): PipelineRunResult {
        val builtAtUtc: Instant = clock.instant().truncatedTo(ChronoUnit.SECONDS)

        val (source, sourceSha256, sourceUrl) = openInput(config)
        val compiled = source.use { TimetableCompiler.compile(it, config.today) }

        val outputDir = config.outputDir.toAbsolutePath()
        Files.createDirectories(outputDir)
        val stagingDir = outputDir.resolve(".staging-${UUID.randomUUID()}")
        Files.createDirectories(stagingDir)

        try {
            val stagedDb = stagingDir.resolve(TimetableSchema.DB_FILE_NAME)
            val stagedDbGz = stagingDir.resolve(TimetableSchema.DB_GZ_FILE_NAME)
            val stagedManifest = stagingDir.resolve(TimetableSchema.MANIFEST_FILE_NAME)
            val stagedLastRun = stagingDir.resolve(TimetableSchema.LAST_RUN_FILE_NAME)

            SqliteDatabaseWriter.writeDatabase(
                compiled = compiled,
                dbPath = stagedDb,
                builtAtUtc = builtAtUtc,
                sourceUrl = sourceUrl,
                sourceSha256 = sourceSha256,
            )
            SqliteDatabaseWriter.gzipFile(stagedDb, stagedDbGz)

            val dbBytes = Files.size(stagedDb)
            val dbGzBytes = Files.size(stagedDbGz)
            val dbGzSha256 = sha256File(stagedDbGz)

            // Run ALL safety gates BEFORE moving anything into outputDir
            val smokeResult = SafetyGates.verifyAll(
                compiled = compiled,
                dbPath = stagedDb,
                dbGzBytes = dbGzBytes,
                config = config,
            )

            val stats = TimetableStats(
                routes = compiled.routes.size,
                trips = compiled.trips.size,
                stops = compiled.stops.size,
                stations = compiled.stations.size,
            )
            val manifest = TimetableManifest(
                schemaVersion = TimetableSchema.CURRENT_SCHEMA_VERSION,
                feedVersion = compiled.feedVersion,
                builtAtUtc = builtAtUtc.toString(),
                feedStart = compiled.feedStart.toString(),
                feedEnd = compiled.feedEnd.toString(),
                dbFile = TimetableSchema.DB_GZ_FILE_NAME,
                sha256 = dbGzSha256,
                sizeBytes = dbGzBytes,
                stats = stats,
            )
            val lastRun = LastRunInfo(
                schemaVersion = TimetableSchema.CURRENT_SCHEMA_VERSION,
                feedVersion = compiled.feedVersion,
                builtAtUtc = builtAtUtc.toString(),
                lastCheckedAtUtc = builtAtUtc.toString(),
                feedStart = compiled.feedStart.toString(),
                feedEnd = compiled.feedEnd.toString(),
                sourceSha256 = sourceSha256,
                sha256 = dbGzSha256,
                sizeBytes = dbGzBytes,
                stats = stats,
            )

            Files.writeString(stagedManifest, json.encodeToString(manifest) + "\n", StandardCharsets.UTF_8)
            Files.writeString(stagedLastRun, json.encodeToString(lastRun) + "\n", StandardCharsets.UTF_8)

            // Move verified outputs into final outputDir
            val finalDb = outputDir.resolve(TimetableSchema.DB_FILE_NAME)
            val finalDbGz = outputDir.resolve(TimetableSchema.DB_GZ_FILE_NAME)
            val finalManifest = outputDir.resolve(TimetableSchema.MANIFEST_FILE_NAME)
            val finalLastRun = outputDir.resolve(TimetableSchema.LAST_RUN_FILE_NAME)

            Files.move(stagedDb, finalDb, StandardCopyOption.REPLACE_EXISTING)
            Files.move(stagedDbGz, finalDbGz, StandardCopyOption.REPLACE_EXISTING)
            Files.move(stagedManifest, finalManifest, StandardCopyOption.REPLACE_EXISTING)
            Files.move(stagedLastRun, finalLastRun, StandardCopyOption.REPLACE_EXISTING)

            return PipelineRunResult(
                dbPath = finalDb,
                dbGzPath = finalDbGz,
                manifestPath = finalManifest,
                lastRunPath = finalLastRun,
                feedVersion = compiled.feedVersion,
                feedStart = compiled.feedStart,
                feedEnd = compiled.feedEnd,
                routes = compiled.routes.size,
                trips = compiled.trips.size,
                stopTimes = compiled.stopTimeCount,
                afterMidnightStopTimes = compiled.afterMidnightStopTimeCount,
                stops = compiled.stops.size,
                stations = compiled.stations.size,
                services = compiled.services.size,
                basePatterns = compiled.basePatternCount,
                finalPatterns = compiled.patterns.size,
                patternSplits = compiled.patternSplits,
                footpaths = compiled.footpaths.size,
                sameStationFootpaths = compiled.sameStationFootpathCount,
                omittedFarSameStationPairs = compiled.omittedFarSameStationPairs,
                maxStationSpreadMeters = compiled.maxStationSpreadMeters,
                dbBytes = dbBytes,
                dbGzBytes = dbGzBytes,
                dbGzSha256 = dbGzSha256,
                sourceSha256 = sourceSha256,
                smokeResult = smokeResult,
            )
        } finally {
            deleteRecursivelyQuietly(stagingDir)
        }
    }

    private fun openInput(config: PipelineConfig): Triple<GtfsSource, String, String> {
        config.inputDir?.let { dir ->
            require(Files.isDirectory(dir)) { "Input directory does not exist: $dir" }
            return Triple(DirectoryGtfsSource(dir), "dir:${dir.toAbsolutePath()}", config.sourceUrl)
        }
        config.inputZip?.let { zip ->
            require(Files.isRegularFile(zip)) { "Input zip does not exist: $zip" }
            return Triple(ZipGtfsSource(zip), sha256File(zip), config.sourceUrl)
        }
        val downloaded = downloader.download(config.sourceUrl, config.cacheDir)
        println(
            "[pipeline] GTFS zip ready at ${downloaded.zipPath.toAbsolutePath()} " +
                "(304_cached=${downloaded.fromCache304}, sha256=${downloaded.sha256})"
        )
        return Triple(ZipGtfsSource(downloaded.zipPath), downloaded.sha256, config.sourceUrl)
    }

    private fun deleteRecursivelyQuietly(dir: Path) {
        if (!Files.exists(dir)) return
        runCatching {
            Files.walk(dir).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}
