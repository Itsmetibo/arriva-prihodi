package app.odhod.core.routing

import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.model.RoutingOptions
import app.odhod.core.routing.cli.CliQueryEcho
import app.odhod.core.routing.cli.JdbcTimetableSource
import app.odhod.core.routing.cli.executeSingle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalTime
import kotlin.system.measureNanoTime

/**
 * JVM performance benchmark and real-network verification against `pipeline/build/out/odhod.db`.
 *
 * Run via `.\gradlew.bat :core:routing:benchmarkTest`.
 */
@Tag("benchmark")
class RoutingBenchmarkTest {
    private fun realDbPath(): Path =
        Path.of("..", "..", "pipeline", "build", "out", "odhod.db").toAbsolutePath().normalize()

    @Test
    fun `real odhod db meets load and query performance budgets and solves Kranj AP to Maribor AP`() {
        val db = realDbPath()
        assumeTrue(Files.isRegularFile(db), "Real odhod.db not present at $db; run :pipeline:run first")

        lateinit var graph: TimetableGraph
        val loadNs = measureNanoTime {
            graph = JdbcTimetableSource.loadGraph(db)
        }
        val loadMs = loadNs / 1_000_000.0
        val engine = RaptorEngine(graph)

        val kranj = requireNotNull(graph.stationInfoByName("Kranj AP"))
        val ljubljana = requireNotNull(graph.stationInfoByName("Ljubljana AP"))
        val maribor = requireNotNull(graph.stationInfoByName("Maribor AP"))
        val queryDate = LocalDate.of(2026, 12, 17)

        // Warm-up JVM JIT slightly (3 queries)
        repeat(3) {
            engine.search(OriginSpec.Station(kranj.id), ljubljana.id, queryDate, LocalTime.of(6, 0))
            engine.search(OriginSpec.Station(kranj.id), maribor.id, queryDate, LocalTime.of(6, 0))
        }

        // Measure direct search (median of 10 runs)
        val directTimesMs = DoubleArray(10)
        var directJourneys: List<Journey> = emptyList()
        for (i in directTimesMs.indices) {
            val ns = measureNanoTime {
                directJourneys = engine.search(
                    OriginSpec.Station(kranj.id),
                    ljubljana.id,
                    queryDate,
                    LocalTime.of(4, 0),
                    RoutingOptions(windowMinutes = 180, maxTransfers = 3),
                )
            }
            directTimesMs[i] = ns / 1_000_000.0
        }
        directTimesMs.sort()
        val directMedianMs = directTimesMs[directTimesMs.size / 2]

        // Measure 3-transfer cross-country search: Kranj AP -> Maribor AP (median of 10 runs)
        val multiTimesMs = DoubleArray(10)
        var mariborJourneys: List<Journey> = emptyList()
        for (i in multiTimesMs.indices) {
            val ns = measureNanoTime {
                mariborJourneys = engine.search(
                    OriginSpec.Station(kranj.id),
                    maribor.id,
                    queryDate,
                    LocalTime.of(5, 0),
                    RoutingOptions(windowMinutes = 240, maxTransfers = 3),
                )
            }
            multiTimesMs[i] = ns / 1_000_000.0
        }
        multiTimesMs.sort()
        val multiMedianMs = multiTimesMs[multiTimesMs.size / 2]

        // Autocomplete latency check (< 50 ms)
        var acResultsCount = 0
        val acMs = measureNanoTime {
            acResultsCount = graph.searchStations("sentvid").size
        } / 1_000_000.0

        // Holiday reduction check (2026-12-25 vs 2026-12-18, both Fridays)
        val normalFri = engine.search(OriginSpec.Station(kranj.id), ljubljana.id, LocalDate.of(2026, 12, 18), LocalTime.of(4, 0), RoutingOptions(windowMinutes = 1200))
        val holidayFri = engine.search(OriginSpec.Station(kranj.id), ljubljana.id, LocalDate.of(2026, 12, 25), LocalTime.of(4, 0), RoutingOptions(windowMinutes = 1200))

        println("=== ROUTING JVM BENCHMARK ===")
        println("Graph load:                    ${"%.1f".format(loadMs)} ms (budget < 1500 ms)")
        println("Direct Kranj->Ljubljana med:   ${"%.2f".format(directMedianMs)} ms (budget < 300 ms), journeys=${directJourneys.size}")
        println("3-xfer Kranj->Maribor med:     ${"%.2f".format(multiMedianMs)} ms (budget < 800 ms), journeys=${mariborJourneys.size}")
        println("Autocomplete 'sentvid':        ${"%.2f".format(acMs)} ms (budget < 50 ms), matches=$acResultsCount")
        println("Kranj->Ljubljana Fri 12-18:    ${normalFri.size} Pareto journeys; Christmas 12-25: ${holidayFri.size} Pareto journeys")
        mariborJourneys.take(3).forEachIndexed { idx, j ->
            val summary = j.legs.joinToString(" -> ") { leg ->
                when (leg) {
                    is JourneyLeg.Ride -> "${leg.route.shortName}(${leg.fromStationName} ${LjubljanaTime.formatTime24h(leg.departure)}->${leg.toStationName} ${LjubljanaTime.formatTime24h(leg.arrival)})"
                    is JourneyLeg.Walk -> "Walk(${leg.meters}m/${leg.seconds}s)"
                }
            }
            println("  Kranj->Maribor #$idx (${j.transfers} xfer): $summary")
        }

        // Assert budgets & functional invariants
        assertTrue(loadMs < 1_500.0, "Graph load ${loadMs} ms exceeded 1500 ms budget")
        assertTrue(directMedianMs < 300.0, "Direct search ${directMedianMs} ms exceeded 300 ms budget")
        assertTrue(multiMedianMs < 800.0, "3-transfer search ${multiMedianMs} ms exceeded 800 ms budget")
        assertTrue(acMs < 50.0, "Autocomplete ${acMs} ms exceeded 50 ms budget")
        assertTrue(directJourneys.isNotEmpty(), "Expected Kranj AP -> Ljubljana AP journeys")
        assertTrue(mariborJourneys.isNotEmpty(), "Expected Kranj AP -> Maribor AP all-Arriva multi-transfer journey")
        assertTrue(holidayFri.size < normalFri.size, "Expected fewer journeys on Christmas 2026-12-25 than 2026-12-18")

        // Verify Pareto invariant on real results
        for (list in listOf(directJourneys, mariborJourneys)) {
            for (i in list.indices) {
                for (j in list.indices) {
                    if (i == j) continue
                    val a = list[i]
                    val b = list[j]
                    val dominates = !a.departure.isBefore(b.departure) &&
                        !a.arrival.isAfter(b.arrival) &&
                        a.transfers <= b.transfers
                    assertFalse(dominates, "Dominated journey in real results: $a dominates $b")
                }
            }
        }

        // Verify CLI helper returns valid output
        val cliRes = executeSingle(
            graph,
            engine,
            CliQueryEcho("Kranj AP", "Maribor AP", "2026-12-17", "05:00", 240, 3, 3, 400),
        )
        assertEquals(null, cliRes.error)
        assertNotNull(cliRes.journeys.firstOrNull())
    }
}
