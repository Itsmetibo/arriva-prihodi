package app.odhod.data.timetable

import android.database.CharArrayBuffer
import android.database.sqlite.SQLiteDatabase
import app.odhod.core.routing.TimetableSource

/**
 * Android [SQLiteDatabase] (`OPEN_READONLY`) implementation of `:core:routing`'s [TimetableSource].
 */
class AndroidSqliteTimetableSource(private val db: SQLiteDatabase) : TimetableSource {
    override fun readMeta(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        db.rawQuery("SELECT key, value FROM meta", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getString(1)
        }
        return out
    }

    override fun forEachStation(
        action: (id: Int, name: String, nameFolded: String, lat: Double, lon: Double, weeklyDepartures: Int) -> Unit,
    ) {
        db.rawQuery(
            "SELECT id, name, name_folded, lat, lon, weekly_departures FROM station",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                action(
                    c.getInt(0),
                    c.getString(1),
                    c.getString(2),
                    c.getDouble(3),
                    c.getDouble(4),
                    c.getInt(5),
                )
            }
        }
    }

    override fun forEachStop(action: (id: String, idx: Int, stationId: Int, lat: Double, lon: Double) -> Unit) {
        db.rawQuery("SELECT id, idx, station_id, lat, lon FROM stop", null).use { c ->
            while (c.moveToNext()) {
                action(c.getString(0), c.getInt(1), c.getInt(2), c.getDouble(3), c.getDouble(4))
            }
        }
    }

    override fun forEachRoute(
        action: (id: String, idx: Int, shortName: String, longName: String, color: String?, textColor: String?, network: String?) -> Unit,
    ) {
        db.rawQuery(
            "SELECT id, idx, short_name, long_name, color, text_color, network FROM route",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                action(
                    c.getString(0),
                    c.getInt(1),
                    c.getString(2),
                    c.getString(3),
                    if (c.isNull(4)) null else c.getString(4),
                    if (c.isNull(5)) null else c.getString(5),
                    if (c.isNull(6)) null else c.getString(6),
                )
            }
        }
    }

    override fun forEachPattern(action: (id: Int, routeId: String, lastStationId: Int) -> Unit) {
        db.rawQuery(
            """
            SELECT p.id, p.route_id, pd.last_station_id
            FROM pattern p
            JOIN pattern_direction pd ON pd.pattern_id = p.id
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) action(c.getInt(0), c.getString(1), c.getInt(2))
        }
    }

    override fun forEachPatternStop(action: (patternId: Int, seq: Int, stopId: String) -> Unit) {
        db.rawQuery("SELECT pattern_id, seq, stop_id FROM pattern_stop", null).use { c ->
            while (c.moveToNext()) action(c.getInt(0), c.getInt(1), c.getString(2))
        }
    }

    override fun forEachService(action: (id: String, startDate: String, bits: ByteArray) -> Unit) {
        db.rawQuery("SELECT id, start_date, bits FROM service", null).use { c ->
            while (c.moveToNext()) action(c.getString(0), c.getString(1), c.getBlob(2))
        }
    }

    override fun forEachTrip(action: (id: String, patternId: Int, serviceId: String, sortOrder: Int) -> Unit) {
        db.rawQuery("SELECT id, pattern_id, service_id, sort_order FROM trip", null).use { c ->
            while (c.moveToNext()) action(c.getString(0), c.getInt(1), c.getString(2), c.getInt(3))
        }
    }

    override fun forEachStopTime(action: (tripId: String, seq: Int, arrS: Int, depS: Int) -> Unit) {
        // stop_time is WITHOUT ROWID PRIMARY KEY (trip_id, seq), so rows arrive grouped by trip_id.
        // Reusing a CharArrayBuffer avoids allocating ~180k redundant String instances on cold start.
        val buf = CharArrayBuffer(32)
        var cachedTripId = ""
        db.rawQuery("SELECT trip_id, seq, arr_s, dep_s FROM stop_time", null).use { c ->
            while (c.moveToNext()) {
                c.copyStringToBuffer(0, buf)
                if (!matchesCached(buf, cachedTripId)) {
                    cachedTripId = String(buf.data, 0, buf.sizeCopied)
                }
                action(cachedTripId, c.getInt(1), c.getInt(2), c.getInt(3))
            }
        }
    }

    private fun matchesCached(buf: CharArrayBuffer, cached: String): Boolean {
        val len = buf.sizeCopied
        if (len != cached.length) return false
        val chars = buf.data
        for (i in 0 until len) {
            if (chars[i] != cached[i]) return false
        }
        return true
    }

    override fun forEachFootpath(
        action: (fromStop: String, toStop: String, meters: Int, seconds: Int, sameStation: Boolean) -> Unit,
    ) {
        db.rawQuery(
            "SELECT from_stop, to_stop, meters, seconds, same_station FROM footpath",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                action(c.getString(0), c.getString(1), c.getInt(2), c.getInt(3), c.getInt(4) != 0)
            }
        }
    }
}
