package app.odhod.core.routing.cli

import app.odhod.core.routing.TimetableGraph
import app.odhod.core.routing.TimetableSource
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/**
 * JVM `sqlite-jdbc` implementation of [TimetableSource] (lives strictly in the `cli` source set
 * so `:app` never inherits `sqlite-jdbc`).
 */
class JdbcTimetableSource(private val dbPath: Path) : TimetableSource {
    private inline fun <T> withConnection(block: (Connection) -> T): T {
        val url = "jdbc:sqlite:${dbPath.toAbsolutePath()}?open_mode=1"
        return DriverManager.getConnection(url).use(block)
    }

    override fun readMeta(): Map<String, String> = withConnection { conn ->
        val out = LinkedHashMap<String, String>()
        conn.createStatement().use { st ->
            st.executeQuery("SELECT key, value FROM meta").use { rs ->
                while (rs.next()) out[rs.getString(1)] = rs.getString(2)
            }
        }
        out
    }

    override fun forEachStation(
        action: (id: Int, name: String, nameFolded: String, lat: Double, lon: Double, weeklyDepartures: Int) -> Unit,
    ) = withConnection { conn ->
        conn.createStatement().use { st ->
            st.executeQuery("SELECT id, name, name_folded, lat, lon, weekly_departures FROM station").use { rs ->
                while (rs.next()) {
                    action(
                        rs.getInt(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getDouble(4),
                        rs.getDouble(5),
                        rs.getInt(6),
                    )
                }
            }
        }
    }

    override fun forEachStop(action: (id: String, idx: Int, stationId: Int, lat: Double, lon: Double) -> Unit) =
        withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT id, idx, station_id, lat, lon FROM stop").use { rs ->
                    while (rs.next()) {
                        action(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getDouble(4), rs.getDouble(5))
                    }
                }
            }
        }

    override fun forEachRoute(
        action: (id: String, idx: Int, shortName: String, longName: String, color: String?, textColor: String?, network: String?) -> Unit,
    ) = withConnection { conn ->
        conn.createStatement().use { st ->
            st.executeQuery("SELECT id, idx, short_name, long_name, color, text_color, network FROM route").use { rs ->
                while (rs.next()) {
                    action(
                        rs.getString(1),
                        rs.getInt(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getString(7),
                    )
                }
            }
        }
    }

    override fun forEachPattern(action: (id: Int, routeId: String, lastStationId: Int) -> Unit) =
        withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery(
                    """
                    SELECT p.id, p.route_id, pd.last_station_id
                    FROM pattern p
                    JOIN pattern_direction pd ON pd.pattern_id = p.id
                    """.trimIndent()
                ).use { rs ->
                    while (rs.next()) action(rs.getInt(1), rs.getString(2), rs.getInt(3))
                }
            }
        }

    override fun forEachPatternStop(action: (patternId: Int, seq: Int, stopId: String) -> Unit) =
        withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT pattern_id, seq, stop_id FROM pattern_stop").use { rs ->
                    while (rs.next()) action(rs.getInt(1), rs.getInt(2), rs.getString(3))
                }
            }
        }

    override fun forEachService(action: (id: String, startDate: String, bits: ByteArray) -> Unit) =
        withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT id, start_date, bits FROM service").use { rs ->
                    while (rs.next()) action(rs.getString(1), rs.getString(2), rs.getBytes(3))
                }
            }
        }

    override fun forEachTrip(action: (id: String, patternId: Int, serviceId: String, sortOrder: Int) -> Unit) =
        withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT id, pattern_id, service_id, sort_order FROM trip").use { rs ->
                    while (rs.next()) action(rs.getString(1), rs.getInt(2), rs.getString(3), rs.getInt(4))
                }
            }
        }

    override fun forEachStopTime(action: (tripId: String, seq: Int, arrS: Int, depS: Int) -> Unit) =
        withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT trip_id, seq, arr_s, dep_s FROM stop_time").use { rs ->
                    while (rs.next()) action(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4))
                }
            }
        }

    override fun forEachFootpath(action: (fromStop: String, toStop: String, meters: Int, seconds: Int, sameStation: Boolean) -> Unit) =
        withConnection { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT from_stop, to_stop, meters, seconds, same_station FROM footpath").use { rs ->
                    while (rs.next()) {
                        action(
                            rs.getString(1),
                            rs.getString(2),
                            rs.getInt(3),
                            rs.getInt(4),
                            rs.getInt(5) != 0,
                        )
                    }
                }
            }
        }

    companion object {
        fun loadGraph(dbPath: Path): TimetableGraph = TimetableGraph.load(JdbcTimetableSource(dbPath))
    }
}
