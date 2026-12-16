package app.odhod.core.routing

import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.model.RoutingOptions
import app.odhod.core.model.ServiceCalendarBitset
import app.odhod.core.model.StationNameFolding
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.TimeZone

/**
 * Hand-made pure-Kotlin network tests for [RaptorEngine] and [TimetableGraph].
 * Every test documents its exact expected journey(s) in a comment.
 */
class RaptorEngineTest {
    private class InMemoryTimetableBuilder(
        private val feedStart: LocalDate = LocalDate.of(2026, 12, 1),
        private val feedEnd: LocalDate = LocalDate.of(2027, 12, 31),
    ) {
        private data class St(val id: Int, val name: String, val lat: Double, val lon: Double, val wd: Int)
        private data class Stop(val id: String, val idx: Int, val stId: Int, val lat: Double, val lon: Double)
        private data class Route(val id: String, val idx: Int, val sn: String, val ln: String)
        private data class Pat(val id: Int, val routeId: String, val stopIds: List<String>, val lastStId: Int)
        private data class Trip(val id: String, val patId: Int, val svcId: String, val sortOrder: Int, val times: List<Pair<Int, Int>>)
        private data class Svc(val id: String, val bits: ByteArray)
        private data class Fp(val from: String, val to: String, val meters: Int, val seconds: Int, val same: Boolean)

        private val stations = ArrayList<St>()
        private val stops = ArrayList<Stop>()
        private val routes = ArrayList<Route>()
        private val patterns = ArrayList<Pat>()
        private val trips = ArrayList<Trip>()
        private val services = ArrayList<Svc>()
        private val footpaths = ArrayList<Fp>()
        private val stopToStation = HashMap<String, Int>()
        private val patTripCount = HashMap<Int, Int>()

        fun station(id: Int, name: String, lat: Double = 46.0, lon: Double = 14.5, wd: Int = 100): Int {
            stations.add(St(id, name, lat, lon, wd))
            return id
        }

        fun stop(id: String, stationId: Int, lat: Double = 46.0, lon: Double = 14.5): String {
            val idx = stops.size
            stops.add(Stop(id, idx, stationId, lat, lon))
            stopToStation[id] = stationId
            return id
        }

        fun route(id: String, shortName: String, longName: String = shortName): String {
            routes.add(Route(id, routes.size, shortName, longName))
            return id
        }

        fun service(id: String, predicate: (LocalDate) -> Boolean): String {
            services.add(Svc(id, ServiceCalendarBitset.build(feedStart, feedEnd, predicate)))
            return id
        }

        fun pattern(id: Int, routeId: String, stopIds: List<String>): Int {
            val lastSt = stopToStation.getValue(stopIds.last())
            patterns.add(Pat(id, routeId, stopIds, lastSt))
            return id
        }

        fun trip(id: String, patternId: Int, serviceId: String, vararg times: String) {
            val parsed = times.map { t ->
                val sec = LjubljanaTime.parseGtfsTimeSeconds(t)
                sec to sec
            }
            val order = patTripCount.merge(patternId, 1, Int::plus)!! - 1
            trips.add(Trip(id, patternId, serviceId, order, parsed))
        }

        fun tripArrDep(id: String, patternId: Int, serviceId: String, vararg arrDep: Pair<String, String>) {
            val parsed = arrDep.map { (a, d) ->
                LjubljanaTime.parseGtfsTimeSeconds(a) to LjubljanaTime.parseGtfsTimeSeconds(d)
            }
            val order = patTripCount.merge(patternId, 1, Int::plus)!! - 1
            trips.add(Trip(id, patternId, serviceId, order, parsed))
        }

        fun footpathBoth(u: String, v: String, meters: Int, seconds: Int, sameStation: Boolean) {
            footpaths.add(Fp(u, v, meters, seconds, sameStation))
            footpaths.add(Fp(v, u, meters, seconds, sameStation))
        }

        fun build(): TimetableGraph {
            val src = object : TimetableSource {
                override fun readMeta(): Map<String, String> = mapOf(
                    "schema_version" to "1",
                    "feed_version" to "test.1",
                    "feed_start" to feedStart.toString(),
                    "feed_end" to feedEnd.toString(),
                    "built_at_utc" to "2026-12-16T00:00:00Z",
                    "agency_name" to "Arriva d.o.o.",
                    "routes" to routes.size.toString(),
                    "trips" to trips.size.toString(),
                    "stops" to stops.size.toString(),
                    "stations" to stations.size.toString(),
                )

                override fun forEachStation(action: (Int, String, String, Double, Double, Int) -> Unit) {
                    stations.forEach { action(it.id, it.name, StationNameFolding.fold(it.name), it.lat, it.lon, it.wd) }
                }

                override fun forEachStop(action: (String, Int, Int, Double, Double) -> Unit) {
                    stops.forEach { action(it.id, it.idx, it.stId, it.lat, it.lon) }
                }

                override fun forEachRoute(action: (String, Int, String, String, String?, String?, String?) -> Unit) {
                    routes.forEach { action(it.id, it.idx, it.sn, it.ln, null, null, null) }
                }

                override fun forEachPattern(action: (Int, String, Int) -> Unit) {
                    patterns.forEach { action(it.id, it.routeId, it.lastStId) }
                }

                override fun forEachPatternStop(action: (Int, Int, String) -> Unit) {
                    patterns.forEach { p -> p.stopIds.forEachIndexed { seq, s -> action(p.id, seq, s) } }
                }

                override fun forEachService(action: (String, String, ByteArray) -> Unit) {
                    services.forEach { action(it.id, feedStart.toString(), it.bits) }
                }

                override fun forEachTrip(action: (String, Int, String, Int) -> Unit) {
                    trips.forEach { action(it.id, it.patId, it.svcId, it.sortOrder) }
                }

                override fun forEachStopTime(action: (String, Int, Int, Int) -> Unit) {
                    trips.forEach { t -> t.times.forEachIndexed { seq, (a, d) -> action(t.id, seq, a, d) } }
                }

                override fun forEachFootpath(action: (String, String, Int, Int, Boolean) -> Unit) {
                    footpaths.forEach { action(it.from, it.to, it.meters, it.seconds, it.same) }
                }
            }
            return TimetableGraph.load(src)
        }
    }

    private fun assertParetoAndSorted(journeys: List<Journey>) {
        for (i in 1 until journeys.size) {
            assertFalse(
                journeys[i].departure.isBefore(journeys[i - 1].departure),
                "Journeys not sorted by departure at index $i",
            )
        }
        for (i in journeys.indices) {
            for (j in journeys.indices) {
                if (i == j) continue
                val a = journeys[i]
                val b = journeys[j]
                val dominates = !a.departure.isBefore(b.departure) &&
                    !a.arrival.isAfter(b.arrival) &&
                    a.transfers <= b.transfers
                assertFalse(dominates, "Journey $i dominates journey $j")
            }
        }
    }

    @Test
    fun `direct trip returns single ride leg with intermediate stops and last-stop direction`() {
        // Expected: A -> C via R1 (T1) 08:00 -> 08:40, 0 transfers, intermediate stop B at 08:20, direction "C"
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B"); b.station(3, "C"); b.station(4, "D")
        b.stop("S1", 1); b.stop("S2", 2); b.stop("S3", 3); b.stop("S4", 4)
        b.route("R1", "A100")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("S1", "S2", "S3", "S4"))
        b.trip("T1", 1, "ALL", "08:00:00", "08:20:00", "08:40:00", "09:00:00")

        val engine = RaptorEngine(b.build())
        val res = engine.search(OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(7, 30))

        assertEquals(1, res.size)
        val j = res[0]
        assertEquals(0, j.transfers)
        assertEquals("2026-12-17T08:00:00+01:00", LjubljanaTime.formatIsoOffset(j.departure))
        assertEquals("2026-12-17T08:40:00+01:00", LjubljanaTime.formatIsoOffset(j.arrival))
        val ride = j.legs.single() as JourneyLeg.Ride
        assertEquals("T1", ride.tripId)
        assertEquals("A100", ride.route.shortName)
        assertEquals("D", ride.lastStationName) // factual last stop of pattern
        assertEquals(1, ride.intermediateStops.size)
        assertEquals("B", ride.intermediateStops[0].stationName)
        assertEquals("08:20", LjubljanaTime.formatTime24h(ride.intermediateStops[0].arrival))
    }

    @Test
    fun `1 transfer and 2 transfers find exact multi-leg chains`() {
        // Expected (A -> D):
        // 2-transfer chain: A 08:00 -> B 08:20 (T1), B 08:25 -> C 08:45 (T2), C 08:50 -> D 09:10 (T3)
        // Expected (A -> C): 1-transfer chain A -> B -> C arriving 08:45.
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B"); b.station(3, "C"); b.station(4, "D")
        b.stop("SA", 1); b.stop("SB", 2); b.stop("SC", 3); b.stop("SD", 4)
        b.route("R1", "L1"); b.route("R2", "L2"); b.route("R3", "L3")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SA", "SB"))
        b.pattern(2, "R2", listOf("SB", "SC"))
        b.pattern(3, "R3", listOf("SC", "SD"))
        b.trip("T1", 1, "ALL", "08:00:00", "08:20:00")
        b.trip("T2", 2, "ALL", "08:25:00", "08:45:00")
        b.trip("T3", 3, "ALL", "08:50:00", "09:10:00")

        val engine = RaptorEngine(b.build())
        val oneTransfer = engine.search(OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(7, 45))
        assertEquals(1, oneTransfer.size)
        assertEquals(1, oneTransfer[0].transfers)
        assertEquals("08:00", LjubljanaTime.formatTime24h(oneTransfer[0].departure))
        assertEquals("08:45", LjubljanaTime.formatTime24h(oneTransfer[0].arrival))

        val twoTransfers = engine.search(OriginSpec.Station(1), 4, LocalDate.of(2026, 12, 17), LocalTime.of(7, 45))
        assertEquals(1, twoTransfers.size)
        assertEquals(2, twoTransfers[0].transfers)
        assertEquals("08:00", LjubljanaTime.formatTime24h(twoTransfers[0].departure))
        assertEquals("09:10", LjubljanaTime.formatTime24h(twoTransfers[0].arrival))
        assertEquals(listOf("T1", "T2", "T3"), twoTransfers[0].legs.filterIsInstance<JourneyLeg.Ride>().map { it.tripId })

        // With maxTransfers = 1, A -> D is unreachable
        val limited = engine.search(
            OriginSpec.Station(1),
            4,
            LocalDate.of(2026, 12, 17),
            LocalTime.of(7, 45),
            RoutingOptions(maxTransfers = 1),
        )
        assertTrue(limited.isEmpty())
    }

    @Test
    fun `transfer missed by minTransferTime and caught at minTransferTime minus 1`() {
        // Bus 1 arrives at B at 08:20; Bus 2 departs B at 08:22 (2-minute gap).
        // Expected: minTransferMinutes=3 -> empty; minTransferMinutes=2 -> caught (08:00 -> 08:42, 1 transfer).
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B"); b.station(3, "C")
        b.stop("SA", 1); b.stop("SB", 2); b.stop("SC", 3)
        b.route("R1", "L1"); b.route("R2", "L2")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SA", "SB"))
        b.pattern(2, "R2", listOf("SB", "SC"))
        b.trip("T1", 1, "ALL", "08:00:00", "08:20:00")
        b.trip("T2", 2, "ALL", "08:22:00", "08:42:00")

        val engine = RaptorEngine(b.build())
        val missed = engine.search(
            OriginSpec.Station(1),
            3,
            LocalDate.of(2026, 12, 17),
            LocalTime.of(7, 50),
            RoutingOptions(minTransferMinutes = 3),
        )
        assertTrue(missed.isEmpty())

        val caught = engine.search(
            OriginSpec.Station(1),
            3,
            LocalDate.of(2026, 12, 17),
            LocalTime.of(7, 50),
            RoutingOptions(minTransferMinutes = 2),
        )
        assertEquals(1, caught.size)
        assertEquals("08:42", LjubljanaTime.formatTime24h(caught[0].arrival))
    }

    @Test
    fun `walking transfer between same-name stops is exempt from maxWalkMeters and applies additive minTransferTime`() {
        // Station B has two stops SB1 and SB2 (same_station=true, 450 m, 360 s = 6 min).
        // T1 arrives SB1 at 08:20. T2_TOO_TIGHT departs SB2 at 08:27 (walk 6m + 1m < 3m minTransfer).
        // T2_OK departs SB2 at 08:29 (08:20 + 6m walk + 3m minTransfer = 08:29 exact!).
        // Expected even with maxWalkMeters=200: A -> C via Ride(T1) + Walk(SB1->SB2, 450m, 360s) + Ride(T2_OK) arriving 08:50.
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B"); b.station(3, "C")
        b.stop("SA", 1); b.stop("SB1", 2); b.stop("SB2", 2); b.stop("SC", 3)
        b.route("R1", "L1"); b.route("R2", "L2")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SA", "SB1"))
        b.pattern(2, "R2", listOf("SB2", "SC"))
        b.trip("T1", 1, "ALL", "08:00:00", "08:20:00")
        b.trip("T2_TOO_TIGHT", 2, "ALL", "08:27:00", "08:47:00")
        b.trip("T2_OK", 2, "ALL", "08:29:00", "08:50:00")
        b.footpathBoth("SB1", "SB2", meters = 450, seconds = 360, sameStation = true)

        val engine = RaptorEngine(b.build())
        val res = engine.search(
            OriginSpec.Station(1),
            3,
            LocalDate.of(2026, 12, 17),
            LocalTime.of(7, 50),
            RoutingOptions(minTransferMinutes = 3, maxWalkMeters = 200), // 200 < 450, but sameStation exempt!
        )
        assertEquals(1, res.size)
        val j = res[0]
        assertEquals(1, j.transfers)
        assertEquals(3, j.legs.size)
        val walk = j.legs[1] as JourneyLeg.Walk
        assertTrue(walk.sameStation)
        assertEquals(450, walk.meters)
        assertEquals(360, walk.seconds)
        val secondRide = j.legs[2] as JourneyLeg.Ride
        assertEquals("T2_OK", secondRide.tripId)
        assertEquals("08:50", LjubljanaTime.formatTime24h(j.arrival))
    }

    @Test
    fun `cross-station walking transfer respects maxWalkMeters setting`() {
        // B1 (station 2) <-> B2 (station 4) is 350 m (same_station=false, 300 s = 5 min).
        // Expected: maxWalkMeters=400 finds journey arriving 08:50; maxWalkMeters=300 returns empty.
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B1"); b.station(3, "C"); b.station(4, "B2")
        b.stop("SA", 1); b.stop("SB1", 2); b.stop("SC", 3); b.stop("SB2", 4)
        b.route("R1", "L1"); b.route("R2", "L2")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SA", "SB1"))
        b.pattern(2, "R2", listOf("SB2", "SC"))
        b.trip("T1", 1, "ALL", "08:00:00", "08:20:00")
        b.trip("T2", 2, "ALL", "08:28:00", "08:50:00")
        b.footpathBoth("SB1", "SB2", meters = 350, seconds = 300, sameStation = false)

        val engine = RaptorEngine(b.build())
        val allowed = engine.search(
            OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(7, 50),
            RoutingOptions(maxWalkMeters = 400, minTransferMinutes = 3),
        )
        assertEquals(1, allowed.size)
        assertEquals("08:50", LjubljanaTime.formatTime24h(allowed[0].arrival))

        val blocked = engine.search(
            OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(7, 50),
            RoutingOptions(maxWalkMeters = 300, minTransferMinutes = 3),
        )
        assertTrue(blocked.isEmpty())
    }

    @Test
    fun `after-midnight trip from previous service day D-1 is found on date D`() {
        // Service runs ONLY on 2026-12-17. Trip departs 24:30:00 (= 2026-12-18 00:30+01:00), arrives 25:00:00 (= 01:00+01:00).
        // Expected: searching on 2026-12-18 from 00:15 returns this trip with serviceDate=2026-12-17 and exact instants.
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B")
        b.stop("SA", 1); b.stop("SB", 2)
        b.route("R1", "N1")
        b.service("ONLY_DEC17") { it == LocalDate.of(2026, 12, 17) }
        b.pattern(1, "R1", listOf("SA", "SB"))
        b.trip("T_NIGHT", 1, "ONLY_DEC17", "24:30:00", "25:00:00")

        val engine = RaptorEngine(b.build())
        val res = engine.search(OriginSpec.Station(1), 2, LocalDate.of(2026, 12, 18), LocalTime.of(0, 15))

        assertEquals(1, res.size)
        val ride = res[0].legs.single() as JourneyLeg.Ride
        assertEquals("T_NIGHT", ride.tripId)
        assertEquals(LocalDate.of(2026, 12, 17), ride.serviceDate)
        assertEquals("2026-12-18T00:30:00+01:00", LjubljanaTime.formatIsoOffset(ride.departure))
        assertEquals("2026-12-18T01:00:00+01:00", LjubljanaTime.formatIsoOffset(ride.arrival))
    }

    @Test
    fun `after-midnight trips on spring DST 2027-03-28 and autumn DST 2027-10-31 match reference instants`() {
        // Spring 2027-03-28 (23 h gap from 2027-03-27):
        //   - D-1 (2027-03-27) trip 25:30 -> 26:30 => 2027-03-28T01:30:00+01:00 -> 2027-03-28T03:30:00+02:00 (1 h real duration!)
        //   - D   (2027-03-28) trip 01:00 -> 08:00 => 2027-03-28T00:00:00+01:00 -> 2027-03-28T08:00:00+02:00
        // Autumn 2027-10-31 (25 h gap from 2027-10-30):
        //   - D-1 (2027-10-30) trip 24:30 -> 25:30 => 2027-10-31T00:30:00+02:00 -> 2027-10-31T01:30:00+02:00
        //   - D   (2027-10-31) trip 06:00 -> 07:00 => 2027-10-31T06:00:00+01:00 -> 2027-10-31T07:00:00+01:00
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B"); b.station(3, "C")
        b.stop("SA", 1); b.stop("SB", 2); b.stop("SC", 3)
        b.route("R1", "DST")
        b.service("MAR27") { it == LocalDate.of(2027, 3, 27) }
        b.service("MAR28") { it == LocalDate.of(2027, 3, 28) }
        b.service("OCT30") { it == LocalDate.of(2027, 10, 30) }
        b.service("OCT31") { it == LocalDate.of(2027, 10, 31) }
        b.pattern(1, "R1", listOf("SA", "SB"))
        b.pattern(2, "R1", listOf("SA", "SB"))
        b.pattern(3, "R1", listOf("SA", "SB"))
        b.pattern(4, "R1", listOf("SA", "SB"))
        b.pattern(5, "R1", listOf("SA", "SC"))
        b.trip("T_SPR_PREV", 1, "MAR27", "25:30:00", "26:30:00")
        b.trip("T_SPR_DAY", 2, "MAR28", "01:00:00", "08:00:00")
        b.trip("T_AUT_PREV", 3, "OCT30", "24:30:00", "25:30:00")
        b.trip("T_AUT_DAY", 4, "OCT31", "06:00:00", "07:00:00")
        b.trip("T_SPR_DAY_UNSHADOWED", 5, "MAR28", "01:00:00", "08:00:00")

        val engine = RaptorEngine(b.build())

        // Spring: query 2027-03-28 00:00 (window 180 min covers 00:00+01:00 .. 04:00+02:00)
        val springNight = engine.search(OriginSpec.Station(1), 2, LocalDate.of(2027, 3, 28), LocalTime.of(0, 0))
        // T_SPR_PREV (01:30+01 -> 03:30+02) dominates T_SPR_DAY (00:00+01 -> 08:00+02) on both dep & arr!
        assertEquals(1, springNight.size)
        val sprRide = springNight[0].legs.single() as JourneyLeg.Ride
        assertEquals("T_SPR_PREV", sprRide.tripId)
        assertEquals("2027-03-28T01:30:00+01:00", LjubljanaTime.formatIsoOffset(sprRide.departure))
        assertEquals("2027-03-28T03:30:00+02:00", LjubljanaTime.formatIsoOffset(sprRide.arrival))
        assertEquals(3600L, sprRide.arrival.epochSecond - sprRide.departure.epochSecond)

        // With narrow window [00:00, 00:30], T_SPR_DAY is still dominated by out-of-window T_SPR_PREV (S1),
        // while T_SPR_DAY_UNSHADOWED (to station C) confirms the exact DST-spanning 00:00+01 -> 08:00+02 instants.
        val sprShadowed = engine.search(
            OriginSpec.Station(1), 2, LocalDate.of(2027, 3, 28), LocalTime.of(0, 0),
            RoutingOptions(windowMinutes = 30),
        )
        assertTrue(sprShadowed.isEmpty())

        val sprDayOnly = engine.search(
            OriginSpec.Station(1), 3, LocalDate.of(2027, 3, 28), LocalTime.of(0, 0),
            RoutingOptions(windowMinutes = 30),
        )
        assertEquals(1, sprDayOnly.size)
        assertEquals("2027-03-28T00:00:00+01:00", LjubljanaTime.formatIsoOffset(sprDayOnly[0].departure))
        assertEquals("2027-03-28T08:00:00+02:00", LjubljanaTime.formatIsoOffset(sprDayOnly[0].arrival))

        // Autumn: query 2027-10-31 00:00 (finds T_AUT_PREV 00:30+02 -> 01:30+02)
        val autNight = engine.search(OriginSpec.Station(1), 2, LocalDate.of(2027, 10, 31), LocalTime.of(0, 0))
        assertEquals(1, autNight.size)
        assertEquals("2027-10-31T00:30:00+02:00", LjubljanaTime.formatIsoOffset(autNight[0].departure))
        assertEquals("2027-10-31T01:30:00+02:00", LjubljanaTime.formatIsoOffset(autNight[0].arrival))

        // Autumn morning: query 2027-10-31 05:30 (finds T_AUT_DAY 06:00+01 -> 07:00+01; naive +24h would give 05:00!)
        val autMorning = engine.search(OriginSpec.Station(1), 2, LocalDate.of(2027, 10, 31), LocalTime.of(5, 30))
        assertEquals(1, autMorning.size)
        assertEquals("2027-10-31T06:00:00+01:00", LjubljanaTime.formatIsoOffset(autMorning[0].departure))
        assertEquals("2027-10-31T07:00:00+01:00", LjubljanaTime.formatIsoOffset(autMorning[0].arrival))
    }

    @Test
    fun `overtaking pair split into FIFO patterns finds the faster express trip`() {
        // Same stops S1 -> S2 -> S3:
        //   T_SLOW: 06:00 -> 06:35 -> 06:55 (pattern 1)
        //   T_FAST: 06:10 -> 06:28 -> 06:40 (pattern 2 after FIFO split)
        // Expected: T_FAST (06:10 -> 06:40) strictly dominates T_SLOW (06:00 -> 06:55), so only T_FAST is returned.
        val b = InMemoryTimetableBuilder()
        b.station(1, "Kranj AP"); b.station(2, "Ljubljana Šentvid"); b.station(3, "Ljubljana AP")
        b.stop("S1", 1); b.stop("S2", 2); b.stop("S3", 3)
        b.route("R1", "A6330")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("S1", "S2", "S3"))
        b.pattern(2, "R1", listOf("S1", "S2", "S3"))
        b.trip("T_SLOW", 1, "ALL", "06:00:00", "06:35:00", "06:55:00")
        b.trip("T_FAST", 2, "ALL", "06:10:00", "06:28:00", "06:40:00")

        val engine = RaptorEngine(b.build())
        val res = engine.search(OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(5, 50))
        assertEquals(1, res.size)
        val ride = res[0].legs.single() as JourneyLeg.Ride
        assertEquals("T_FAST", ride.tripId)
        assertEquals("06:10", LjubljanaTime.formatTime24h(ride.departure))
        assertEquals("06:40", LjubljanaTime.formatTime24h(ride.arrival))
    }

    @Test
    fun `exception day with no service returns empty list`() {
        // Service runs Mon-Fri EXCEPT 2026-12-25 (holiday removal).
        // Expected: 2026-12-18 returns 1 trip; 2026-12-25 returns empty.
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B")
        b.stop("SA", 1); b.stop("SB", 2)
        b.route("R1", "L1")
        b.service("WD_NO_XMAS") { d ->
            d.dayOfWeek.value <= 5 && d != LocalDate.of(2026, 12, 25)
        }
        b.pattern(1, "R1", listOf("SA", "SB"))
        b.trip("T1", 1, "WD_NO_XMAS", "08:00:00", "08:30:00")

        val engine = RaptorEngine(b.build())
        assertEquals(1, engine.search(OriginSpec.Station(1), 2, LocalDate.of(2026, 12, 18), LocalTime.of(7, 30)).size)
        assertTrue(engine.search(OriginSpec.Station(1), 2, LocalDate.of(2026, 12, 25), LocalTime.of(7, 30)).isEmpty())
    }

    @Test
    fun `pareto pruning keeps both faster 2-transfer journey and slower direct journey while dropping dominated ones`() {
        // At 08:00:
        //   - Slower direct: A 08:00 -> D 09:30 (0 transfers) -> KEPT
        //   - Faster 2-transfer: A 08:00 -> B 08:20 -> C 08:45 -> D 09:05 (2 transfers) -> KEPT
        //   - Dominated 1-transfer: A 08:00 -> B 08:20 -> D 09:35 (1 transfer, slower than direct!) -> DROPPED
        //   - Later slower direct: A 08:30 -> D 09:50 (0 transfers, later dep!) -> KEPT
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B"); b.station(3, "C"); b.station(4, "D")
        b.stop("SA", 1); b.stop("SB", 2); b.stop("SC", 3); b.stop("SD", 4)
        b.route("R_DIR", "DIR"); b.route("R1", "L1"); b.route("R2", "L2"); b.route("R3", "L3"); b.route("R_DOM", "DOM")
        b.service("ALL") { true }
        b.pattern(1, "R_DIR", listOf("SA", "SD"))
        b.pattern(2, "R1", listOf("SA", "SB"))
        b.pattern(3, "R2", listOf("SB", "SC"))
        b.pattern(4, "R3", listOf("SC", "SD"))
        b.pattern(5, "R_DOM", listOf("SB", "SD"))

        b.trip("T_DIR_1", 1, "ALL", "08:00:00", "09:30:00")
        b.trip("T_DIR_2", 1, "ALL", "08:30:00", "09:50:00")
        b.trip("T_AB", 2, "ALL", "08:00:00", "08:20:00")
        b.trip("T_BC", 3, "ALL", "08:25:00", "08:45:00")
        b.trip("T_CD", 4, "ALL", "08:50:00", "09:05:00")
        b.trip("T_DOM", 5, "ALL", "08:25:00", "09:35:00")

        val engine = RaptorEngine(b.build())
        val res = engine.search(OriginSpec.Station(1), 4, LocalDate.of(2026, 12, 17), LocalTime.of(7, 45))

        assertParetoAndSorted(res)
        assertEquals(3, res.size)
        // Sorted by (dep, arr, transfers):
        // #0: 08:00 -> 09:05 (2 transfers)
        // #1: 08:00 -> 09:30 (0 transfers)
        // #2: 08:30 -> 09:50 (0 transfers)
        assertEquals("08:00", LjubljanaTime.formatTime24h(res[0].departure))
        assertEquals("09:05", LjubljanaTime.formatTime24h(res[0].arrival))
        assertEquals(2, res[0].transfers)

        assertEquals("08:00", LjubljanaTime.formatTime24h(res[1].departure))
        assertEquals("09:30", LjubljanaTime.formatTime24h(res[1].arrival))
        assertEquals(0, res[1].transfers)

        assertEquals("08:30", LjubljanaTime.formatTime24h(res[2].departure))
        assertEquals("09:50", LjubljanaTime.formatTime24h(res[2].arrival))
        assertEquals(0, res[2].transfers)
    }

    @Test
    fun `earlier and later windows shift cleanly across midnight and out-of-window trips never poison bounds`() {
        // Trips at 22:30->23:10 (T1), 23:30->24:10 (T2), and 00:40->01:00 on D+1 (T3, faster!).
        // Expected:
        //   - Window [22:00, 23:00] (60m): ONLY T1 (22:30->23:10); faster T2/T3 outside window must NOT prune T1!
        //   - Later window [23:00, 01:00] (120m): BOTH T2 (23:30->00:10) and T3 (00:40->01:00) found across midnight!
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B")
        b.stop("SA", 1); b.stop("SB", 2)
        b.route("R1", "L1")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SA", "SB"))
        b.pattern(2, "R1", listOf("SA", "SB"))
        b.trip("T1", 1, "ALL", "22:30:00", "23:10:00")
        b.trip("T2", 1, "ALL", "23:30:00", "24:10:00")
        b.trip("T3_NEXTDAY", 2, "ALL", "00:40:00", "01:00:00")

        val engine = RaptorEngine(b.build())
        val firstWin = engine.search(
            OriginSpec.Station(1), 2, LocalDate.of(2026, 12, 17), LocalTime.of(22, 0),
            RoutingOptions(windowMinutes = 60),
        )
        assertEquals(1, firstWin.size)
        assertEquals("T1", (firstWin[0].legs.single() as JourneyLeg.Ride).tripId)

        val laterStart = LjubljanaTime.gtfsTimeToInstant(LocalDate.of(2026, 12, 17), 23 * 3600)
        val laterWin = engine.searchFromInstant(
            OriginSpec.Station(1), 2, laterStart, RoutingOptions(windowMinutes = 120),
        )
        assertEquals(2, laterWin.size)
        assertEquals("2026-12-17T23:30:00+01:00", LjubljanaTime.formatIsoOffset(laterWin[0].departure))
        assertEquals("2026-12-18T00:10:00+01:00", LjubljanaTime.formatIsoOffset(laterWin[0].arrival))
        assertEquals("2026-12-18T00:40:00+01:00", LjubljanaTime.formatIsoOffset(laterWin[1].departure))
        assertEquals("2026-12-18T01:00:00+01:00", LjubljanaTime.formatIsoOffset(laterWin[1].arrival))
    }

    @Test
    fun `same-trip continuity through loop or intermediate stop is zero transfers`() {
        // Single trip visits A (08:00) -> X (08:15) -> B (08:30) -> X (08:45) -> C (09:00).
        // Expected: A -> C has 0 transfers (stays on T_LOOP) with 0 min dwell never blocked by minTransferTime.
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "X"); b.station(3, "B"); b.station(4, "C")
        b.stop("SA", 1); b.stop("SX", 2); b.stop("SB", 3); b.stop("SC", 4)
        b.route("R1", "LOOP")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SA", "SX", "SB", "SX", "SC"))
        b.trip("T_LOOP", 1, "ALL", "08:00:00", "08:15:00", "08:30:00", "08:45:00", "09:00:00")

        val engine = RaptorEngine(b.build())
        val res = engine.search(
            OriginSpec.Station(1), 4, LocalDate.of(2026, 12, 17), LocalTime.of(7, 45),
            RoutingOptions(maxTransfers = 0, minTransferMinutes = 10),
        )
        assertEquals(1, res.size)
        assertEquals(0, res[0].transfers)
        assertEquals("08:00", LjubljanaTime.formatTime24h(res[0].departure))
        assertEquals("09:00", LjubljanaTime.formatTime24h(res[0].arrival))
    }

    @Test
    fun `round 0 origin footpath finds departure at nearby stop 300m away when origin has none`() {
        // Phase 1 S2 test: Station A has NO bus routes, but Station X 300 m away (walk 4 min = 240 s)
        // has T1 departing 08:10 -> B 08:40.
        // Expected (maxWalk=400): Walk(A -> X, 08:06 -> 08:10, 300m, 240s) + Ride(T1, 08:10 -> 08:40), 0 transfers!
        // Expected (maxWalk=200): empty (300 m > 200 m).
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "X"); b.station(3, "B")
        b.stop("SA", 1); b.stop("SX", 2); b.stop("SB", 3)
        b.route("R1", "L1")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SX", "SB"))
        b.trip("T1", 1, "ALL", "08:10:00", "08:40:00")
        b.footpathBoth("SA", "SX", meters = 300, seconds = 240, sameStation = false)

        val engine = RaptorEngine(b.build())
        val found = engine.search(
            OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(8, 0),
            RoutingOptions(maxWalkMeters = 400, minTransferMinutes = 5), // no minTransfer on origin walk!
        )
        assertEquals(1, found.size)
        val j = found[0]
        assertEquals(0, j.transfers)
        assertEquals("08:06", LjubljanaTime.formatTime24h(j.departure))
        assertEquals("08:40", LjubljanaTime.formatTime24h(j.arrival))
        assertEquals(2, j.legs.size)
        val walk = j.legs[0] as JourneyLeg.Walk
        assertEquals(300, walk.meters)
        assertEquals(240, walk.seconds)
        assertEquals("08:06", LjubljanaTime.formatTime24h(walk.departure))
        assertEquals("08:10", LjubljanaTime.formatTime24h(walk.arrival))

        // At 08:07, 08:07 + 4 min walk = 08:11 > 08:10 -> missed!
        val missedLate = engine.search(
            OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(8, 7),
            RoutingOptions(maxWalkMeters = 400),
        )
        assertTrue(missedLate.isEmpty())

        // With maxWalk=200 < 300m -> empty!
        val blockedWalk = engine.search(
            OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(8, 0),
            RoutingOptions(maxWalkMeters = 200),
        )
        assertTrue(blockedWalk.isEmpty())
    }

    @Test
    fun `my location origin seeds stations within 1 km with walk time and does not chain footpaths`() {
        // User at (46.2389, 14.3556).
        // Station Near (46.2400, 14.3560, ~165 m walking -> 3 min = 180 s): has T_NEAR 08:10 -> Dest 08:40.
        // Station Chained (46.2500, 14.3560, > 1 km from user, linked by footpath from Near): must NOT be chained in round 0!
        val b = InMemoryTimetableBuilder()
        b.station(1, "Near", 46.2400, 14.3560)
        b.station(2, "Chained", 46.2500, 14.3560)
        b.station(3, "Dest", 46.0581, 14.5105)
        b.stop("SN", 1, 46.2400, 14.3560)
        b.stop("SC", 2, 46.2500, 14.3560)
        b.stop("SD", 3, 46.0581, 14.5105)
        b.route("R1", "L1"); b.route("R2", "L2")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SN", "SD"))
        b.pattern(2, "R2", listOf("SC", "SD"))
        b.trip("T_NEAR", 1, "ALL", "08:10:00", "08:40:00")
        b.trip("T_CHAINED", 2, "ALL", "08:05:00", "08:20:00")
        b.footpathBoth("SN", "SC", meters = 300, seconds = 240, sameStation = false)

        val engine = RaptorEngine(b.build())
        val res = engine.search(
            OriginSpec.Location(46.2389, 14.3556, label = "My location"),
            3,
            LocalDate.of(2026, 12, 17),
            LocalTime.of(8, 0),
        )
        assertEquals(1, res.size)
        val walk = res[0].legs[0] as JourneyLeg.Walk
        val ride = res[0].legs[1] as JourneyLeg.Ride
        assertEquals("T_NEAR", ride.tripId)
        assertEquals(null, walk.fromStopId)
        assertEquals("My location", walk.fromLabel)
        assertEquals(180, walk.seconds)
        assertEquals("08:07", LjubljanaTime.formatTime24h(res[0].departure))
    }

    @Test
    fun `device default timezone set to America New_York produces identical instants and Ljubljana times`() {
        val b = InMemoryTimetableBuilder()
        b.station(1, "Kranj AP"); b.station(2, "Ljubljana AP")
        b.stop("SK", 1); b.stop("SL", 2)
        b.route("R1", "A6330")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("SK", "SL"))
        b.trip("T1", 1, "ALL", "04:25:00", "05:04:00")

        val graph = b.build()
        val engine = RaptorEngine(graph)
        val originalTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Ljubljana"))
            val ljResult = engine.search(OriginSpec.Station(1), 2, LocalDate.of(2026, 12, 17), LocalTime.of(4, 0))

            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val nyResult = engine.search(OriginSpec.Station(1), 2, LocalDate.of(2026, 12, 17), LocalTime.of(4, 0))

            assertEquals(ljResult.size, nyResult.size)
            assertEquals(ljResult[0].departure, nyResult[0].departure)
            assertEquals(ljResult[0].arrival, nyResult[0].arrival)
            assertEquals("2026-12-17T04:25:00+01:00", LjubljanaTime.formatIsoOffset(nyResult[0].departure))
            assertEquals("2026-12-17T05:04:00+01:00", LjubljanaTime.formatIsoOffset(nyResult[0].arrival))
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    @Test
    fun `station autocomplete ignores diacritics and ranks favourites, prefix, then weekly departures`() {
        val b = InMemoryTimetableBuilder()
        b.station(1, "Ljubljana Šentvid", wd = 500)
        b.station(2, "Šentvid pri Stični", wd = 50)
        b.station(3, "Kranj AP", wd = 2000)
        b.station(4, "Kranj Zlato polje P+R", wd = 300)
        b.stop("S1", 1); b.stop("S2", 2); b.stop("S3", 3); b.stop("S4", 4)
        b.route("R1", "L1")
        b.service("ALL") { true }
        b.pattern(1, "R1", listOf("S3", "S1"))
        b.trip("T1", 1, "ALL", "08:00:00", "08:30:00")

        val graph = b.build()
        val sentvid = graph.searchStations("sentvid")
        assertEquals(listOf("Šentvid pri Stični", "Ljubljana Šentvid"), sentvid.map { it.name })

        // With Ljubljana Šentvid starred, it ranks first
        val starred = graph.searchStations("sentvid", favouriteStationIds = setOf(1))
        assertEquals("Ljubljana Šentvid", starred.first().name)

        // Prefix "kranj" ranks Kranj AP (2000 weekly departures) above Kranj Zlato polje P+R (300)
        val kranj = graph.searchStations("kranj")
        assertEquals(listOf("Kranj AP", "Kranj Zlato polje P+R"), kranj.map { it.name })
    }

    @Test
    fun `outside-window later departure drops dominated overnight transfer while preserving non-dominated journeys`() {
        // Phase 5 S1 regression test (mirrors Kranj Globus -> Ljubljana AP at 22:55):
        //   - T_EVENING: A (23:11) -> C (23:49), direct (0 transfers) -> KEPT
        //   - T_MIDNIGHT_FEEDER: A (00:07 on D+1) -> B (00:08)
        //   - T_MORNING_DIRECT: B (04:25 on D+1) -> A (04:26) -> C (05:04), direct from A (0 transfers)
        //   - Without outside-window dominance filtering, searching [22:55, 01:55] emits A 00:07 -> B 00:08
        //     + 4h wait + B 04:25 -> C 05:04 (1 transfer), which is strictly dominated by A 04:26 -> C 05:04 (0 transfers).
        //   - Expected:
        //     1) Window [22:55, 01:55] returns ONLY T_EVENING (23:11 -> 23:49); the 00:07 -> 05:04 journey is dropped.
        //     2) Window [04:00, 07:00] on D+1 returns ONLY the direct 04:26 -> 05:04 journey.
        //     3) Transfer-count protection: a 0-transfer in-window trip arriving 05:04 is NOT dominated by a
        //        post-window 1-transfer trip also arriving 05:04.
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B"); b.station(3, "C"); b.station(4, "D")
        b.stop("SA", 1); b.stop("SB", 2); b.stop("SC", 3); b.stop("SD", 4)
        b.route("R_EVE", "A6350"); b.route("R_FEED", "A6201"); b.route("R_MORN", "A6330")
        b.route("R_DIRECT_SLOW", "SLOW"); b.route("R_POST_1", "P1"); b.route("R_POST_2", "P2")
        b.service("ALL") { true }

        b.pattern(1, "R_EVE", listOf("SA", "SC"))
        b.pattern(2, "R_FEED", listOf("SA", "SB"))
        b.pattern(3, "R_MORN", listOf("SB", "SA", "SC"))
        // Separate target D for transfer-count protection check:
        // Direct in-window A 01:00 -> D 05:04 (0 transfers) vs post-window A 03:00 -> B 03:30 -> D 05:04 (1 transfer)
        b.pattern(4, "R_DIRECT_SLOW", listOf("SA", "SD"))
        b.pattern(5, "R_POST_1", listOf("SA", "SB"))
        b.pattern(6, "R_POST_2", listOf("SB", "SD"))

        b.trip("T_EVENING", 1, "ALL", "23:11:00", "23:49:00")
        b.trip("T_MIDNIGHT_FEEDER", 2, "ALL", "00:07:00", "00:08:00")
        b.trip("T_MORNING_DIRECT", 3, "ALL", "04:25:00", "04:26:00", "05:04:00")
        b.trip("T_DIRECT_SLOW", 4, "ALL", "01:00:00", "05:04:00")
        b.trip("T_POST_LEG1", 5, "ALL", "03:00:00", "03:30:00")
        b.trip("T_POST_LEG2", 6, "ALL", "03:40:00", "05:04:00")

        val engine = RaptorEngine(b.build())

        val lateNight = engine.search(
            OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 17), LocalTime.of(22, 55),
            RoutingOptions(windowMinutes = 180),
        )
        assertParetoAndSorted(lateNight)
        assertEquals(1, lateNight.size)
        assertEquals("T_EVENING", (lateNight[0].legs.single() as JourneyLeg.Ride).tripId)

        val morning = engine.search(
            OriginSpec.Station(1), 3, LocalDate.of(2026, 12, 18), LocalTime.of(4, 0),
            RoutingOptions(windowMinutes = 180),
        )
        assertParetoAndSorted(morning)
        assertEquals(1, morning.size)
        assertEquals(0, morning[0].transfers)
        assertEquals("04:26", LjubljanaTime.formatTime24h(morning[0].departure))
        assertEquals("05:04", LjubljanaTime.formatTime24h(morning[0].arrival))

        // 0-transfer in-window trip A 01:00 -> D 05:04 must NOT be pruned by post-window 1-transfer A 03:00 -> B -> D 05:04
        val keepDirect = engine.search(
            OriginSpec.Station(1), 4, LocalDate.of(2026, 12, 17), LocalTime.of(22, 55),
            RoutingOptions(windowMinutes = 180),
        )
        assertEquals(1, keepDirect.size)
        assertEquals(0, keepDirect[0].transfers)
        assertEquals("01:00", LjubljanaTime.formatTime24h(keepDirect[0].departure))
        assertEquals("05:04", LjubljanaTime.formatTime24h(keepDirect[0].arrival))
    }

    @Test
    fun `tripDepartureAtStop resolves exact Ljubljana departure and rejects missing or inactive trips`() {
        val b = InMemoryTimetableBuilder()
        b.station(1, "A"); b.station(2, "B"); b.station(3, "C")
        b.stop("SA", 1); b.stop("SB", 2); b.stop("SC", 3)
        b.route("R1", "A6330")
        b.service("DEC17") { it == LocalDate.of(2026, 12, 17) }
        b.pattern(1, "R1", listOf("SA", "SB", "SC"))
        b.trip("T1", 1, "DEC17", "04:25:00", "04:40:00", "05:04:00")

        val graph = b.build()
        val dec17 = LocalDate.of(2026, 12, 17)
        val depB = graph.tripDepartureAtStop("T1", dec17, "SB")
        assertEquals("2026-12-17T04:40:00+01:00", LjubljanaTime.formatIsoOffset(depB!!))
        assertEquals(null, graph.tripDepartureAtStop("T1", LocalDate.of(2026, 12, 18), "SB"))
        assertEquals(null, graph.tripDepartureAtStop("T1", dec17, "SC")) // terminal stop cannot be boarded
        assertEquals(null, graph.tripDepartureAtStop("T_MISSING", dec17, "SA"))
    }
}
