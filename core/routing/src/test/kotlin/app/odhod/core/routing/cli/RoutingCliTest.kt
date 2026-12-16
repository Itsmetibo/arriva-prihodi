package app.odhod.core.routing.cli

import app.odhod.core.model.ServiceCalendarBitset
import app.odhod.core.model.StationNameFolding
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.LocalDate

class RoutingCliTest {
    @Test
    fun `CLI batch mode handles UTF-8 Slovenian station names and loads graph once`(@TempDir tempDir: Path) {
        val dbPath = tempDir.resolve("mini.db")
        createMiniDb(dbPath)

        val batchFile = tempDir.resolve("queries.txt")
        Files.writeString(
            batchFile,
            """
            # UTF-8 Slovenian names with č/š/ž and spaces
            Kranj AP;Ljubljana Šentvid;2026-12-17;06:00;180;3;3;400
            Unknown Stop;Ljubljana Šentvid;2026-12-17;06:00
            """.trimIndent() + "\n",
            StandardCharsets.UTF_8,
        )

        val origOut = System.out
        val baos = ByteArrayOutputStream()
        try {
            System.setOut(PrintStream(baos, true, StandardCharsets.UTF_8))
            main(arrayOf("--db", dbPath.toString(), "--batch", batchFile.toString()))
        } finally {
            System.setOut(origOut)
        }

        val lines = baos.toString(StandardCharsets.UTF_8).trim().lines()
        assertEquals(2, lines.size)

        val r0 = Json.decodeFromString<CliResultJson>(lines[0])
        assertNull(r0.error)
        assertEquals("Kranj AP", r0.query.from)
        assertEquals("Ljubljana Šentvid", r0.query.to)
        assertEquals(1, r0.journeys.size)
        assertEquals("2026-12-17T06:15:00+01:00", r0.journeys[0].departure)
        assertEquals("2026-12-17T06:40:00+01:00", r0.journeys[0].arrival)

        val r1 = Json.decodeFromString<CliResultJson>(lines[1])
        assertTrue(r1.error!!.contains("Unknown origin station"))
        assertTrue(r1.journeys.isEmpty())
    }

    private fun createMiniDb(dbPath: Path) {
        val start = LocalDate.of(2026, 12, 1)
        val end = LocalDate.of(2026, 12, 31)
        val bits = ServiceCalendarBitset.build(start, end) { true }

        DriverManager.getConnection("jdbc:sqlite:${dbPath.toAbsolutePath()}").use { conn ->
            conn.createStatement().use { st ->
                st.execute("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
                st.execute("CREATE TABLE station (id INTEGER PRIMARY KEY, name TEXT NOT NULL, name_folded TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, weekly_departures INTEGER NOT NULL)")
                st.execute("CREATE TABLE stop (id TEXT PRIMARY KEY, idx INTEGER NOT NULL, station_id INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL)")
                st.execute("CREATE TABLE route (id TEXT PRIMARY KEY, idx INTEGER NOT NULL, short_name TEXT NOT NULL, long_name TEXT NOT NULL, color TEXT, text_color TEXT, network TEXT)")
                st.execute("CREATE TABLE pattern (id INTEGER PRIMARY KEY, route_id TEXT NOT NULL)")
                st.execute("CREATE TABLE pattern_stop (pattern_id INTEGER NOT NULL, seq INTEGER NOT NULL, stop_id TEXT NOT NULL)")
                st.execute("CREATE TABLE pattern_direction (pattern_id INTEGER PRIMARY KEY, last_station_id INTEGER NOT NULL)")
                st.execute("CREATE TABLE trip (id TEXT PRIMARY KEY, pattern_id INTEGER NOT NULL, service_id TEXT NOT NULL, sort_order INTEGER NOT NULL)")
                st.execute("CREATE TABLE stop_time (trip_id TEXT NOT NULL, seq INTEGER NOT NULL, arr_s INTEGER NOT NULL, dep_s INTEGER NOT NULL)")
                st.execute("CREATE TABLE service (id TEXT PRIMARY KEY, start_date TEXT NOT NULL, bits BLOB NOT NULL)")
                st.execute("CREATE TABLE footpath (from_stop TEXT NOT NULL, to_stop TEXT NOT NULL, meters INTEGER NOT NULL, seconds INTEGER NOT NULL, same_station INTEGER NOT NULL)")

                st.execute("INSERT INTO meta VALUES ('schema_version','1'),('feed_version','test'),('feed_start','2026-12-01'),('feed_end','2026-12-31'),('built_at_utc','2026-12-16T00:00:00Z'),('agency_name','Arriva d.o.o.'),('routes','1'),('trips','1'),('stops','2'),('stations','2')")
                st.execute("INSERT INTO station VALUES (1,'Kranj AP','${StationNameFolding.fold("Kranj AP")}',46.2389,14.3556,100)")
                st.execute("INSERT INTO station VALUES (2,'Ljubljana Šentvid','${StationNameFolding.fold("Ljubljana Šentvid")}',46.1030,14.4690,80)")
                st.execute("INSERT INTO stop VALUES ('SK',0,1,46.2389,14.3556),('SV',1,2,46.1030,14.4690)")
                st.execute("INSERT INTO route VALUES ('R1',0,'A6330','Kranj - Ljubljana',NULL,NULL,'Gorenjska')")
                st.execute("INSERT INTO pattern VALUES (1,'R1')")
                st.execute("INSERT INTO pattern_direction VALUES (1,2)")
                st.execute("INSERT INTO pattern_stop VALUES (1,0,'SK'),(1,1,'SV')")
                st.execute("INSERT INTO trip VALUES ('T1',1,'S1',0)")
                st.execute("INSERT INTO stop_time VALUES ('T1',0,22500,22500),('T1',1,24000,24000)")
            }
            conn.prepareStatement("INSERT INTO service VALUES ('S1', '2026-12-01', ?)").use { ps ->
                ps.setBytes(1, bits)
                ps.executeUpdate()
            }
        }
    }
}
