package app.odhod.core.routing

import java.time.LocalDate

/**
 * Metadata read from the `meta` table of `odhod.db`.
 */
data class TimetableMetadata(
    val schemaVersion: Int,
    val feedVersion: String,
    val feedStart: LocalDate,
    val feedEnd: LocalDate,
    val builtAtUtc: String,
    val agencyName: String,
    val routes: Int,
    val trips: Int,
    val stops: Int,
    val stations: Int,
)

/**
 * Pure-Kotlin callback/streaming source interface for loading [TimetableGraph] from SQLite.
 *
 * Implemented by `JdbcTimetableSource` in the JVM CLI/tests and by Android's `SQLiteDatabase`
 * reader in `:app`, keeping `:core:routing` completely free of both Android and JDBC dependencies.
 */
interface TimetableSource {
    fun readMeta(): Map<String, String>
    fun forEachStation(action: (id: Int, name: String, nameFolded: String, lat: Double, lon: Double, weeklyDepartures: Int) -> Unit)
    fun forEachStop(action: (id: String, idx: Int, stationId: Int, lat: Double, lon: Double) -> Unit)
    fun forEachRoute(action: (id: String, idx: Int, shortName: String, longName: String, color: String?, textColor: String?, network: String?) -> Unit)
    fun forEachPattern(action: (id: Int, routeId: String, lastStationId: Int) -> Unit)
    fun forEachPatternStop(action: (patternId: Int, seq: Int, stopId: String) -> Unit)
    fun forEachService(action: (id: String, startDate: String, bits: ByteArray) -> Unit)
    fun forEachTrip(action: (id: String, patternId: Int, serviceId: String, sortOrder: Int) -> Unit)
    fun forEachStopTime(action: (tripId: String, seq: Int, arrS: Int, depS: Int) -> Unit)
    fun forEachFootpath(action: (fromStop: String, toStop: String, meters: Int, seconds: Int, sameStation: Boolean) -> Unit)
}
