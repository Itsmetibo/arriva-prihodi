package app.odhod.pipeline

import app.odhod.core.model.LjubljanaTime
import java.nio.file.Path
import java.time.LocalDate
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    try {
        val config = parseArgs(args)
        val startMs = System.currentTimeMillis()
        val result = PipelineRunner().run(config)
        val elapsedMs = System.currentTimeMillis() - startMs

        println("=== Odhod Pipeline Summary (${elapsedMs} ms) ===")
        println("feed_version:              ${result.feedVersion}")
        println("feed_range:                ${result.feedStart} .. ${result.feedEnd}")
        println("routes:                    ${result.routes}")
        println("trips:                     ${result.trips}")
        println("stop_times:                ${result.stopTimes} (after_midnight>=24:00: ${result.afterMidnightStopTimes})")
        println("stops:                     ${result.stops}")
        println("stations:                  ${result.stations} (max_spread_m: ${result.maxStationSpreadMeters})")
        println("services:                  ${result.services}")
        println("patterns:                  ${result.finalPatterns} (base: ${result.basePatterns}, fifo_splits: ${result.patternSplits})")
        println("footpaths:                 ${result.footpaths} (same_station: ${result.sameStationFootpaths}, omitted_far_same_station: ${result.omittedFarSameStationPairs})")
        println("odhod.db:                  ${result.dbBytes} bytes (${"%.2f".format(result.dbBytes / (1024.0 * 1024.0))} MB)")
        println("odhod.db.gz:               ${result.dbGzBytes} bytes (${"%.2f".format(result.dbGzBytes / (1024.0 * 1024.0))} MB)")
        println("odhod.db.gz sha256:        ${result.dbGzSha256}")
        println("source sha256:             ${result.sourceSha256}")
        println(
            "smoke (${result.smokeResult.fromStation} -> ${result.smokeResult.toStation}, " +
                "busiest=${result.smokeResult.busiestDate} [${result.smokeResult.busiestDateActiveTrips} trips]): " +
                "${result.smokeResult.directTripCount} direct trips"
        )
        for (t in result.smokeResult.firstTrips.take(3)) {
            println(
                "  - ${t.routeShortName} (${t.tripId}) " +
                    "${LjubljanaTime.formatGtfsTimeSeconds(t.depSeconds)} -> ${LjubljanaTime.formatGtfsTimeSeconds(t.arrSeconds)}"
            )
        }
        println("outputs:                   ${result.dbGzPath.parent}")
    } catch (e: PipelineGateException) {
        System.err.println("[pipeline] GATE FAILURE: ${e.message}")
        exitProcess(1)
    } catch (e: Throwable) {
        System.err.println("[pipeline] FATAL ERROR: ${e.message}")
        e.printStackTrace(System.err)
        exitProcess(2)
    }
}

internal fun parseArgs(args: Array<String>): PipelineConfig {
    var config = PipelineConfig()
    var i = 0
    fun nextValue(flag: String): String {
        if (i + 1 >= args.size) throw IllegalArgumentException("Missing value for $flag")
        return args[++i]
    }
    while (i < args.size) {
        when (val arg = args[i]) {
            "--output-dir" -> config = config.copy(outputDir = Path.of(nextValue(arg)))
            "--cache-dir" -> config = config.copy(cacheDir = Path.of(nextValue(arg)))
            "--input-zip" -> config = config.copy(inputZip = Path.of(nextValue(arg)))
            "--input-dir" -> config = config.copy(inputDir = Path.of(nextValue(arg)))
            "--url" -> config = config.copy(sourceUrl = nextValue(arg))
            "--today" -> config = config.copy(today = LocalDate.parse(nextValue(arg)))
            "--min-routes" -> config = config.copy(minRoutes = nextValue(arg).toInt())
            "--min-trips" -> config = config.copy(minTrips = nextValue(arg).toInt())
            "--min-stop-times" -> config = config.copy(minStopTimes = nextValue(arg).toInt())
            "--min-smoke-trips" -> config = config.copy(minSmokeTrips = nextValue(arg).toInt())
            "--max-db-gz-bytes" -> config = config.copy(maxDbGzBytes = nextValue(arg).toLong())
            else -> throw IllegalArgumentException("Unknown argument: $arg")
        }
        i++
    }
    return config
}
