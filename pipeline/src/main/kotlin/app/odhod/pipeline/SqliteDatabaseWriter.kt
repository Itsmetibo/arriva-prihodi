package app.odhod.pipeline

import app.odhod.core.model.TimetableSchema
import java.io.BufferedOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Instant
import java.util.zip.GZIPOutputStream

/**
 * Serializes a [CompiledTimetable] into a compact, read-optimized SQLite database (`odhod.db`)
 * with `PRAGMA page_size = 4096`, `VACUUM`, and `PRAGMA integrity_check`, then produces `odhod.db.gz`.
 */
object SqliteDatabaseWriter {
    internal fun writeDatabase(
        compiled: CompiledTimetable,
        dbPath: Path,
        builtAtUtc: Instant,
        sourceUrl: String,
        sourceSha256: String,
    ) {
        Files.deleteIfExists(dbPath)
        Files.createDirectories(dbPath.parent)

        DriverManager.getConnection("jdbc:sqlite:${dbPath.toAbsolutePath()}").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("PRAGMA page_size = 4096")
                stmt.execute("PRAGMA journal_mode = MEMORY")
                stmt.execute("PRAGMA synchronous = OFF")
                stmt.execute("PRAGMA temp_store = MEMORY")
                stmt.execute("PRAGMA foreign_keys = OFF")
            }
            conn.autoCommit = false
            conn.createStatement().use { stmt ->

                stmt.execute(
                    """
                    CREATE TABLE meta (
                        key TEXT PRIMARY KEY,
                        value TEXT NOT NULL
                    ) WITHOUT ROWID
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE station (
                        id INTEGER PRIMARY KEY,
                        name TEXT NOT NULL UNIQUE,
                        name_folded TEXT NOT NULL,
                        lat REAL NOT NULL,
                        lon REAL NOT NULL,
                        weekly_departures INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE stop (
                        id TEXT PRIMARY KEY,
                        idx INTEGER NOT NULL UNIQUE,
                        station_id INTEGER NOT NULL,
                        lat REAL NOT NULL,
                        lon REAL NOT NULL
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE route (
                        id TEXT PRIMARY KEY,
                        idx INTEGER NOT NULL UNIQUE,
                        short_name TEXT NOT NULL,
                        long_name TEXT NOT NULL,
                        color TEXT,
                        text_color TEXT,
                        network TEXT
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE pattern (
                        id INTEGER PRIMARY KEY,
                        route_id TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE pattern_stop (
                        pattern_id INTEGER NOT NULL,
                        seq INTEGER NOT NULL,
                        stop_id TEXT NOT NULL,
                        PRIMARY KEY (pattern_id, seq)
                    ) WITHOUT ROWID
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE pattern_direction (
                        pattern_id INTEGER PRIMARY KEY,
                        last_station_id INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE trip (
                        id TEXT PRIMARY KEY,
                        pattern_id INTEGER NOT NULL,
                        service_id TEXT NOT NULL,
                        sort_order INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE stop_time (
                        trip_id TEXT NOT NULL,
                        seq INTEGER NOT NULL,
                        arr_s INTEGER NOT NULL,
                        dep_s INTEGER NOT NULL,
                        PRIMARY KEY (trip_id, seq)
                    ) WITHOUT ROWID
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE service (
                        id TEXT PRIMARY KEY,
                        start_date TEXT NOT NULL,
                        bits BLOB NOT NULL
                    ) WITHOUT ROWID
                    """.trimIndent()
                )
                stmt.execute(
                    """
                    CREATE TABLE footpath (
                        from_stop TEXT NOT NULL,
                        to_stop TEXT NOT NULL,
                        meters INTEGER NOT NULL,
                        seconds INTEGER NOT NULL,
                        same_station INTEGER NOT NULL,
                        PRIMARY KEY (from_stop, to_stop)
                    ) WITHOUT ROWID
                    """.trimIndent()
                )
            }

            // Insert meta
            val metaEntries = linkedMapOf(
                "schema_version" to TimetableSchema.CURRENT_SCHEMA_VERSION.toString(),
                "feed_version" to compiled.feedVersion,
                "feed_start" to compiled.feedStart.toString(),
                "feed_end" to compiled.feedEnd.toString(),
                "built_at_utc" to builtAtUtc.toString(),
                "source_url" to sourceUrl,
                "source_sha256" to sourceSha256,
                "agency_name" to compiled.agencyName,
                "attribution" to TimetableSchema.DUJPP_ATTRIBUTION_SL,
                "routes" to compiled.routes.size.toString(),
                "trips" to compiled.trips.size.toString(),
                "stop_times" to compiled.stopTimeCount.toString(),
                "after_midnight_stop_times" to compiled.afterMidnightStopTimeCount.toString(),
                "stops" to compiled.stops.size.toString(),
                "stations" to compiled.stations.size.toString(),
                "services" to compiled.services.size.toString(),
                "patterns" to compiled.patterns.size.toString(),
                "pattern_splits" to compiled.patternSplits.toString(),
                "footpaths" to compiled.footpaths.size.toString(),
                "max_station_spread_m" to compiled.maxStationSpreadMeters.toString(),
            )
            conn.prepareStatement("INSERT INTO meta(key, value) VALUES (?, ?)").use { ps ->
                for ((k, v) in metaEntries) {
                    ps.setString(1, k)
                    ps.setString(2, v)
                    ps.addBatch()
                }
                ps.executeBatch()
            }

            // Insert stations
            conn.prepareStatement(
                "INSERT INTO station(id, name, name_folded, lat, lon, weekly_departures) VALUES (?, ?, ?, ?, ?, ?)"
            ).use { ps ->
                for (st in compiled.stations) {
                    ps.setInt(1, st.id)
                    ps.setString(2, st.name)
                    ps.setString(3, st.nameFolded)
                    ps.setDouble(4, st.lat)
                    ps.setDouble(5, st.lon)
                    ps.setInt(6, st.weeklyDepartures)
                    ps.addBatch()
                }
                ps.executeBatch()
            }

            // Insert stops
            conn.prepareStatement(
                "INSERT INTO stop(id, idx, station_id, lat, lon) VALUES (?, ?, ?, ?, ?)"
            ).use { ps ->
                for (s in compiled.stops) {
                    ps.setString(1, s.id)
                    ps.setInt(2, s.idx)
                    ps.setInt(3, s.stationId)
                    ps.setDouble(4, s.lat)
                    ps.setDouble(5, s.lon)
                    ps.addBatch()
                }
                ps.executeBatch()
            }

            // Insert routes
            conn.prepareStatement(
                "INSERT INTO route(id, idx, short_name, long_name, color, text_color, network) VALUES (?, ?, ?, ?, ?, ?, ?)"
            ).use { ps ->
                for (r in compiled.routes) {
                    ps.setString(1, r.id)
                    ps.setInt(2, r.idx)
                    ps.setString(3, r.shortName)
                    ps.setString(4, r.longName)
                    ps.setString(5, r.color)
                    ps.setString(6, r.textColor)
                    ps.setString(7, r.network)
                    ps.addBatch()
                }
                ps.executeBatch()
            }

            // Insert patterns, pattern_direction, pattern_stop
            conn.prepareStatement("INSERT INTO pattern(id, route_id) VALUES (?, ?)").use { ps ->
                for (p in compiled.patterns) {
                    ps.setInt(1, p.id)
                    ps.setString(2, p.routeId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            conn.prepareStatement("INSERT INTO pattern_direction(pattern_id, last_station_id) VALUES (?, ?)").use { ps ->
                for (p in compiled.patterns) {
                    ps.setInt(1, p.id)
                    ps.setInt(2, p.lastStationId)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            conn.prepareStatement("INSERT INTO pattern_stop(pattern_id, seq, stop_id) VALUES (?, ?, ?)").use { ps ->
                var batch = 0
                for (p in compiled.patterns) {
                    p.stopIds.forEachIndexed { seq, stopId ->
                        ps.setInt(1, p.id)
                        ps.setInt(2, seq)
                        ps.setString(3, stopId)
                        ps.addBatch()
                        if (++batch >= 5_000) {
                            ps.executeBatch()
                            batch = 0
                        }
                    }
                }
                if (batch > 0) ps.executeBatch()
            }

            // Insert trips & stop_times
            conn.prepareStatement("INSERT INTO trip(id, pattern_id, service_id, sort_order) VALUES (?, ?, ?, ?)").use { ps ->
                var batch = 0
                for (t in compiled.trips) {
                    ps.setString(1, t.id)
                    ps.setInt(2, t.patternId)
                    ps.setString(3, t.serviceId)
                    ps.setInt(4, t.sortOrder)
                    ps.addBatch()
                    if (++batch >= 5_000) {
                        ps.executeBatch()
                        batch = 0
                    }
                }
                if (batch > 0) ps.executeBatch()
            }
            conn.prepareStatement("INSERT INTO stop_time(trip_id, seq, arr_s, dep_s) VALUES (?, ?, ?, ?)").use { ps ->
                var batch = 0
                for (t in compiled.trips) {
                    for (st in t.stopTimes) {
                        ps.setString(1, t.id)
                        ps.setInt(2, st.seq)
                        ps.setInt(3, st.arrS)
                        ps.setInt(4, st.depS)
                        ps.addBatch()
                        if (++batch >= 10_000) {
                            ps.executeBatch()
                            batch = 0
                        }
                    }
                }
                if (batch > 0) ps.executeBatch()
            }

            // Insert services
            conn.prepareStatement("INSERT INTO service(id, start_date, bits) VALUES (?, ?, ?)").use { ps ->
                for (s in compiled.services) {
                    ps.setString(1, s.id)
                    ps.setString(2, s.startDate.toString())
                    ps.setBytes(3, s.bits)
                    ps.addBatch()
                }
                ps.executeBatch()
            }

            // Insert footpaths
            conn.prepareStatement(
                "INSERT INTO footpath(from_stop, to_stop, meters, seconds, same_station) VALUES (?, ?, ?, ?, ?)"
            ).use { ps ->
                var batch = 0
                for (f in compiled.footpaths) {
                    ps.setString(1, f.fromStop)
                    ps.setString(2, f.toStop)
                    ps.setInt(3, f.meters)
                    ps.setInt(4, f.seconds)
                    ps.setInt(5, if (f.sameStation) 1 else 0)
                    ps.addBatch()
                    if (++batch >= 10_000) {
                        ps.executeBatch()
                        batch = 0
                    }
                }
                if (batch > 0) ps.executeBatch()
            }

            // Secondary indexes for fast read-only queries on Android
            conn.createStatement().use { stmt ->
                stmt.execute("CREATE INDEX idx_station_folded ON station(name_folded)")
                stmt.execute("CREATE INDEX idx_stop_station ON stop(station_id)")
                stmt.execute("CREATE INDEX idx_trip_pattern_order ON trip(pattern_id, sort_order)")
            }

            conn.commit()
            conn.autoCommit = true

            // Compact, verify page_size and integrity
            conn.createStatement().use { stmt ->
                stmt.execute("VACUUM")
                stmt.execute("PRAGMA journal_mode = DELETE")
                stmt.executeQuery("PRAGMA page_size").use { rs ->
                    val pageSize = if (rs.next()) rs.getInt(1) else -1
                    if (pageSize != 4096) {
                        throw PipelineGateException("Expected SQLite page_size=4096 after VACUUM, got $pageSize")
                    }
                }
                stmt.executeQuery("PRAGMA integrity_check").use { rs ->
                    val check = if (rs.next()) rs.getString(1) else "missing"
                    if (check != "ok") {
                        throw PipelineGateException("SQLite PRAGMA integrity_check failed: $check")
                    }
                }
            }
        }
    }

    internal fun gzipFile(source: Path, destination: Path) {
        Files.deleteIfExists(destination)
        Files.newInputStream(source).use { input ->
            GZIPOutputStream(BufferedOutputStream(Files.newOutputStream(destination), 64 * 1024)).use { gzip ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    gzip.write(buf, 0, n)
                }
            }
        }
    }
}
