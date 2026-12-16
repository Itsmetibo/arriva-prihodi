package app.odhod.pipeline

import app.odhod.core.model.ServiceCalendarBitset
import java.nio.file.Path
import java.sql.DriverManager
import java.time.LocalDate

/**
 * Verifies every safety gate against the compiled timetable AND the serialized SQLite DB
 * before outputs are published or moved into `--output-dir`.
 */
object SafetyGates {
    internal fun verifyAll(
        compiled: CompiledTimetable,
        dbPath: Path,
        dbGzBytes: Long,
        config: PipelineConfig,
    ): SmokeQueryResult {
        if (compiled.routes.size < config.minRoutes) {
            throw PipelineGateException(
                "Safety gate failed: routes=${compiled.routes.size} < minimum ${config.minRoutes}"
            )
        }
        if (compiled.trips.size < config.minTrips) {
            throw PipelineGateException(
                "Safety gate failed: trips=${compiled.trips.size} < minimum ${config.minTrips}"
            )
        }
        if (compiled.stopTimeCount < config.minStopTimes) {
            throw PipelineGateException(
                "Safety gate failed: stop_times=${compiled.stopTimeCount} < minimum ${config.minStopTimes}"
            )
        }
        val minFeedEnd = config.today.plusDays(config.minFeedEndDaysAhead)
        if (compiled.feedEnd.isBefore(minFeedEnd)) {
            throw PipelineGateException(
                "Safety gate failed: feed_end=${compiled.feedEnd} is before today+${config.minFeedEndDaysAhead}d ($minFeedEnd)"
            )
        }
        if (dbGzBytes > config.maxDbGzBytes) {
            throw PipelineGateException(
                "Safety gate failed: odhod.db.gz size=${dbGzBytes} bytes exceeds maximum ${config.maxDbGzBytes} bytes"
            )
        }

        val smokeResult = runBusiestDaySmokeQuery(
            dbPath = dbPath,
            today = config.today,
            fromStation = config.smokeFromStation,
            toStation = config.smokeToStation,
        )
        if (smokeResult.directTripCount < config.minSmokeTrips) {
            throw PipelineGateException(
                "Safety gate failed: smoke query ${config.smokeFromStation} -> ${config.smokeToStation} on " +
                    "busiest day ${smokeResult.busiestDate} (${smokeResult.busiestDateActiveTrips} active trips) " +
                    "returned ${smokeResult.directTripCount} direct trips < minimum ${config.minSmokeTrips}"
            )
        }
        return smokeResult
    }

    /**
     * Queries the built SQLite DB directly: finds the busiest day (most active Arriva trips)
     * in `[today, today + 6]` in Europe/Ljubljana dates, then counts direct trips from
     * [fromStation] to [toStation] on that day.
     */
    fun runBusiestDaySmokeQuery(
        dbPath: Path,
        today: LocalDate,
        fromStation: String = "Kranj AP",
        toStation: String = "Ljubljana AP",
    ): SmokeQueryResult {
        DriverManager.getConnection("jdbc:sqlite:${dbPath.toAbsolutePath()}").use { conn ->
            val meta = HashMap<String, String>()
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT key, value FROM meta").use { rs ->
                    while (rs.next()) meta[rs.getString(1)] = rs.getString(2)
                }
            }
            val feedStart = LocalDate.parse(meta.getValue("feed_start"))
            val feedEnd = LocalDate.parse(meta.getValue("feed_end"))
            val numDays = ServiceCalendarBitset.numDaysInclusive(feedStart, feedEnd)
            val startEpochDay = feedStart.toEpochDay()

            val services = HashMap<String, ByteArray>()
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT id, bits FROM service").use { rs ->
                    while (rs.next()) services[rs.getString(1)] = rs.getBytes(2)
                }
            }

            val tripCountByService = HashMap<String, Int>()
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT service_id, COUNT(*) FROM trip GROUP BY service_id").use { rs ->
                    while (rs.next()) tripCountByService[rs.getString(1)] = rs.getInt(2)
                }
            }

            // Pick busiest day in [today, today + 6] (tie-break: earliest date)
            var busiestDate = today
            var busiestTrips = -1
            for (offset in 0L until 7L) {
                val d = today.plusDays(offset)
                var activeTrips = 0
                for ((svcId, count) in tripCountByService) {
                    val bits = services[svcId] ?: continue
                    if (ServiceCalendarBitset.isActive(startEpochDay, numDays, bits, d)) {
                        activeTrips += count
                    }
                }
                if (activeTrips > busiestTrips) {
                    busiestTrips = activeTrips
                    busiestDate = d
                }
            }

            val directTrips = queryDirectTripsOnDate(
                conn = conn,
                services = services,
                startEpochDay = startEpochDay,
                numDays = numDays,
                date = busiestDate,
                fromStation = fromStation,
                toStation = toStation,
            )

            return SmokeQueryResult(
                busiestDate = busiestDate,
                busiestDateActiveTrips = busiestTrips,
                fromStation = fromStation,
                toStation = toStation,
                directTripCount = directTrips.size,
                firstTrips = directTrips.take(5),
            )
        }
    }

    /**
     * Queries direct Arriva trips from [fromStation] to [toStation] on a specific service [date].
     */
    fun queryDirectTripsOnDate(
        dbPath: Path,
        date: LocalDate,
        fromStation: String,
        toStation: String,
    ): List<SmokeTripSummary> {
        DriverManager.getConnection("jdbc:sqlite:${dbPath.toAbsolutePath()}").use { conn ->
            val meta = HashMap<String, String>()
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT key, value FROM meta").use { rs ->
                    while (rs.next()) meta[rs.getString(1)] = rs.getString(2)
                }
            }
            val feedStart = LocalDate.parse(meta.getValue("feed_start"))
            val feedEnd = LocalDate.parse(meta.getValue("feed_end"))
            val numDays = ServiceCalendarBitset.numDaysInclusive(feedStart, feedEnd)
            val services = HashMap<String, ByteArray>()
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT id, bits FROM service").use { rs ->
                    while (rs.next()) services[rs.getString(1)] = rs.getBytes(2)
                }
            }
            return queryDirectTripsOnDate(
                conn = conn,
                services = services,
                startEpochDay = feedStart.toEpochDay(),
                numDays = numDays,
                date = date,
                fromStation = fromStation,
                toStation = toStation,
            )
        }
    }

    private fun queryDirectTripsOnDate(
        conn: java.sql.Connection,
        services: Map<String, ByteArray>,
        startEpochDay: Long,
        numDays: Int,
        date: LocalDate,
        fromStation: String,
        toStation: String,
    ): List<SmokeTripSummary> {
        val activeServices = services.entries
            .filter { (_, bits) -> ServiceCalendarBitset.isActive(startEpochDay, numDays, bits, date) }
            .mapTo(HashSet()) { it.key }
        if (activeServices.isEmpty()) return emptyList()

        val sql = """
            SELECT r.short_name, t.id, t.service_id, st_from.dep_s, st_to.arr_s
            FROM pattern_stop ps_from
            JOIN stop s_from ON s_from.id = ps_from.stop_id
            JOIN station sta_from ON sta_from.id = s_from.station_id
            JOIN pattern_stop ps_to ON ps_to.pattern_id = ps_from.pattern_id AND ps_to.seq > ps_from.seq
            JOIN stop s_to ON s_to.id = ps_to.stop_id
            JOIN station sta_to ON sta_to.id = s_to.station_id
            JOIN pattern p ON p.id = ps_from.pattern_id
            JOIN route r ON r.id = p.route_id
            JOIN trip t ON t.pattern_id = p.id
            JOIN stop_time st_from ON st_from.trip_id = t.id AND st_from.seq = ps_from.seq
            JOIN stop_time st_to ON st_to.trip_id = t.id AND st_to.seq = ps_to.seq
            WHERE sta_from.name = ? AND sta_to.name = ?
        """.trimIndent()

        // Deduplicate by trip_id (keeping best/earliest boarding-alighting pair if a route loops through a station)
        val bestByTrip = HashMap<String, SmokeTripSummary>()
        conn.prepareStatement(sql).use { ps ->
            ps.setString(1, fromStation)
            ps.setString(2, toStation)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val svcId = rs.getString(3)
                    if (svcId !in activeServices) continue
                    val tripId = rs.getString(2)
                    val summary = SmokeTripSummary(
                        routeShortName = rs.getString(1),
                        tripId = tripId,
                        depSeconds = rs.getInt(4),
                        arrSeconds = rs.getInt(5),
                    )
                    val existing = bestByTrip[tripId]
                    if (existing == null || summary.arrSeconds < existing.arrSeconds) {
                        bestByTrip[tripId] = summary
                    }
                }
            }
        }
        return bestByTrip.values.sortedWith(compareBy({ it.depSeconds }, { it.arrSeconds }, { it.tripId }))
    }
}
