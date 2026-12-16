package app.odhod.pipeline

import app.odhod.core.model.GeoDistance
import app.odhod.core.model.ServiceCalendarBitset
import app.odhod.core.model.TimetableManifest
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PipelineTest {
    private val fixedClock: Clock = Clock.fixed(Instant.parse("2026-12-16T18:00:00Z"), ZoneOffset.UTC)
    private val testToday: LocalDate = LocalDate.of(2026, 12, 16)

    private fun resourceDir(name: String): Path {
        val url = requireNotNull(javaClass.classLoader.getResource(name)) {
            "Missing test resource directory: $name"
        }
        return Path.of(url.toURI())
    }

    private fun baseConfig(inputDir: Path, outputDir: Path): PipelineConfig = PipelineConfig(
        outputDir = outputDir,
        inputDir = inputDir,
        today = testToday,
        minRoutes = 2,
        minTrips = 6,
        minStopTimes = 18,
        minFeedEndDaysAhead = 30,
        maxDbGzBytes = 5L * 1024 * 1024,
        minSmokeTrips = 4,
        smokeFromStation = "Kranj AP",
        smokeToStation = "Ljubljana AP",
    )

    @Test
    fun `compiles Arriva-only subset with stations, folding, calendars, FIFO splits, footpaths, and after-midnight times`(
        @TempDir tempDir: Path,
    ) {
        val outDir = tempDir.resolve("out")
        val result = PipelineRunner(clock = fixedClock).run(baseConfig(resourceDir("fixture-basic"), outDir))

        // Arriva-only counts: Nomago & LPP excluded completely
        assertEquals(2, result.routes)
        assertEquals(6, result.trips)
        assertEquals(18, result.stopTimes)
        assertEquals(2, result.afterMidnightStopTimes) // 24:15 and 24:30 on T4_NIGHT
        assertEquals(9, result.stops) // S_NOMAGO excluded
        assertEquals(6, result.stations) // Kranj AP, Kranj Center, Ljubljana AP, Ljubljana Šentvid, ŠENTVID ĐAKOVO ĆUPRIJA, Brezje
        assertEquals(2, result.services) // SVC_WD, SVC_HOL (SVC_NOMAGO excluded)
        assertEquals(1, result.patternSplits) // T2_SLOW vs T3_FAST split into 2 FIFO patterns
        assertEquals(4, result.basePatterns)
        assertEquals(5, result.finalPatterns)
        assertEquals(1, result.omittedFarSameStationPairs) // Brezje S_BR_1 <-> S_BR_2 > 1,500 m
        assertTrue(result.maxStationSpreadMeters > GeoDistance.MAX_SAME_STATION_FOOTPATH_METERS)
        assertEquals(4, result.smokeResult.directTripCount) // T1, T2_SLOW, T3_FAST, T4_NIGHT on weekday

        // Manifest & sha256 match odhod.db.gz
        val manifest = Json.decodeFromString<TimetableManifest>(Files.readString(result.manifestPath))
        assertEquals(1, manifest.schemaVersion)
        assertEquals("261216.1200000", manifest.feedVersion)
        assertEquals("2026-12-01", manifest.feedStart)
        assertEquals("2027-03-31", manifest.feedEnd)
        assertEquals("odhod.db.gz", manifest.dbFile)
        assertEquals(Files.size(result.dbGzPath), manifest.sizeBytes)
        assertEquals(sha256File(result.dbGzPath), manifest.sha256)
        assertEquals(2, manifest.stats.routes)
        assertEquals(6, manifest.stats.trips)
        assertEquals(9, manifest.stats.stops)
        assertEquals(6, manifest.stats.stations)

        DriverManager.getConnection("jdbc:sqlite:${result.dbPath.toAbsolutePath()}").use { conn ->
            // SQLite PRAGMAs
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA page_size").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(4096, rs.getInt(1))
                }
                st.executeQuery("PRAGMA integrity_check").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("ok", rs.getString(1))
                }
            }

            // Meta entries
            val meta = HashMap<String, String>()
            conn.createStatement().use { st ->
                st.executeQuery("SELECT key, value FROM meta").use { rs ->
                    while (rs.next()) meta[rs.getString(1)] = rs.getString(2)
                }
            }
            assertEquals("Arriva d.o.o.", meta["agency_name"])
            assertEquals("1", meta["schema_version"])
            assertEquals("1", meta["pattern_splits"])
            assertTrue((meta["max_station_spread_m"]?.toInt() ?: 0) > 1500)

            // Station names byte-identical & folded correctly (including uppercase & đ/ć/š)
            val stations = HashMap<String, Pair<String, Int>>()
            conn.createStatement().use { st ->
                st.executeQuery("SELECT name, name_folded, weekly_departures FROM station").use { rs ->
                    while (rs.next()) {
                        stations[rs.getString(1)] = rs.getString(2) to rs.getInt(3)
                    }
                }
            }
            assertFalse("Nomago Only Stop" in stations)
            assertEquals("ljubljana sentvid", stations["Ljubljana Šentvid"]?.first)
            assertEquals("sentvid dakovo cuprija", stations["ŠENTVID ĐAKOVO ĆUPRIJA"]?.first)
            assertTrue((stations["Kranj AP"]?.second ?: 0) > 0)

            // Calendar bitsets: weekday, type-2 removal (Dec 25), type-1 addition (Dec 26), calendar_dates-only service
            val services = HashMap<String, Pair<LocalDate, ByteArray>>()
            conn.createStatement().use { st ->
                st.executeQuery("SELECT id, start_date, bits FROM service").use { rs ->
                    while (rs.next()) {
                        services[rs.getString(1)] = LocalDate.parse(rs.getString(2)) to rs.getBytes(3)
                    }
                }
            }
            val feedStart = LocalDate.of(2026, 12, 1)
            val feedEnd = LocalDate.of(2027, 3, 31)
            val wdBits = services.getValue("SVC_WD").second
            val holBits = services.getValue("SVC_HOL").second

            assertTrue(ServiceCalendarBitset.isActive(feedStart, feedEnd, wdBits, LocalDate.of(2026, 12, 17))) // Thu
            assertTrue(ServiceCalendarBitset.isActive(feedStart, feedEnd, wdBits, LocalDate.of(2026, 12, 18))) // Normal Fri
            assertFalse(ServiceCalendarBitset.isActive(feedStart, feedEnd, wdBits, LocalDate.of(2026, 12, 25))) // Holiday Fri (type-2 removed)
            assertTrue(ServiceCalendarBitset.isActive(feedStart, feedEnd, wdBits, LocalDate.of(2026, 12, 26))) // Sat (type-1 added)
            assertFalse(ServiceCalendarBitset.isActive(feedStart, feedEnd, wdBits, LocalDate.of(2026, 12, 27))) // Sun
            assertTrue(ServiceCalendarBitset.isActive(feedStart, feedEnd, holBits, LocalDate.of(2026, 12, 25))) // Holiday-only type-1
            assertFalse(ServiceCalendarBitset.isActive(feedStart, feedEnd, holBits, LocalDate.of(2026, 12, 18)))

            // After-midnight stop_times stored as seconds >= 86400
            conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM stop_time WHERE arr_s >= 86400 OR dep_s >= 86400").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(2, rs.getInt(1))
                }
                st.executeQuery("SELECT arr_s, dep_s FROM stop_time WHERE trip_id = 'T4_NIGHT' AND seq = 2").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(24 * 3600 + 30 * 60, rs.getInt(1))
                    assertEquals(24 * 3600 + 30 * 60, rs.getInt(2))
                }
            }

            // FIFO invariant across all patterns & pattern_direction equals last stop's station
            val patternTrips = HashMap<Int, MutableList<String>>()
            conn.createStatement().use { st ->
                st.executeQuery("SELECT pattern_id, id FROM trip ORDER BY pattern_id, sort_order").use { rs ->
                    while (rs.next()) {
                        patternTrips.getOrPut(rs.getInt(1)) { ArrayList() }.add(rs.getString(2))
                    }
                }
            }
            for ((patId, tripIds) in patternTrips) {
                val tripTimes = tripIds.map { tid ->
                    val list = ArrayList<Pair<Int, Int>>()
                    conn.prepareStatement("SELECT arr_s, dep_s FROM stop_time WHERE trip_id = ? ORDER BY seq").use { ps ->
                        ps.setString(1, tid)
                        ps.executeQuery().use { rs ->
                            while (rs.next()) list.add(rs.getInt(1) to rs.getInt(2))
                        }
                    }
                    list
                }
                for (i in 1 until tripTimes.size) {
                    val prev = tripTimes[i - 1]
                    val curr = tripTimes[i]
                    assertEquals(prev.size, curr.size, "Pattern $patId stop count mismatch")
                    for (seq in prev.indices) {
                        assertTrue(prev[seq].first <= curr[seq].first, "FIFO arr violation in pattern $patId seq $seq")
                        assertTrue(prev[seq].second <= curr[seq].second, "FIFO dep violation in pattern $patId seq $seq")
                    }
                }
            }

            // Verify T2_SLOW and T3_FAST ended up in distinct patterns
            val t2Pat = conn.createStatement().use { st ->
                st.executeQuery("SELECT pattern_id FROM trip WHERE id = 'T2_SLOW'").use { rs -> rs.next(); rs.getInt(1) }
            }
            val t3Pat = conn.createStatement().use { st ->
                st.executeQuery("SELECT pattern_id FROM trip WHERE id = 'T3_FAST'").use { rs -> rs.next(); rs.getInt(1) }
            }
            assertTrue(t2Pat != t3Pat, "Overtaking trips T2_SLOW and T3_FAST must be in different patterns")

            // Verify pattern_direction matches last stop's station for every pattern
            conn.createStatement().use { st ->
                st.executeQuery(
                    """
                    SELECT pd.pattern_id, pd.last_station_id, s.station_id
                    FROM pattern_direction pd
                    JOIN pattern_stop ps ON ps.pattern_id = pd.pattern_id
                        AND ps.seq = (SELECT MAX(seq) FROM pattern_stop ps2 WHERE ps2.pattern_id = pd.pattern_id)
                    JOIN stop s ON s.id = ps.stop_id
                    """.trimIndent()
                ).use { rs ->
                    var count = 0
                    while (rs.next()) {
                        assertEquals(rs.getInt(3), rs.getInt(2), "pattern_direction mismatch for pattern ${rs.getInt(1)}")
                        count++
                    }
                    assertEquals(5, count)
                }
            }

            // Footpaths: symmetric, no self-loops, close same-station present, far same-station omitted (S3), nearby cross-station present
            val footpaths = HashMap<Pair<String, String>, Triple<Int, Int, Int>>()
            conn.createStatement().use { st ->
                st.executeQuery("SELECT from_stop, to_stop, meters, seconds, same_station FROM footpath").use { rs ->
                    while (rs.next()) {
                        val u = rs.getString(1)
                        val v = rs.getString(2)
                        assertTrue(u != v, "Self-loop footpath found for $u")
                        footpaths[u to v] = Triple(rs.getInt(3), rs.getInt(4), rs.getInt(5))
                    }
                }
            }
            // Symmetric check
            for ((edge, values) in footpaths) {
                assertEquals(values, footpaths[edge.second to edge.first], "Asymmetric footpath for $edge")
            }
            // Same-station close pair (Kranj AP)
            val krPair = footpaths["S_KR_1" to "S_KR_2"]
            assertNotNull(krPair)
            assertEquals(1, krPair!!.third)
            assertEquals(GeoDistance.walkingSeconds(krPair.first), krPair.second)
            // Nearby cross-station pair (Kranj AP <-> Kranj Center, ~290 m walking)
            val krCenter = footpaths["S_KR_1" to "S_KRC"]
            assertNotNull(krCenter)
            assertEquals(0, krCenter!!.third)
            assertTrue(krCenter.first in 150..500)
            assertEquals(GeoDistance.walkingSeconds(krCenter.first), krCenter.second)
            // Far-apart same-station pair Brezje (> 1,500 m) MUST be omitted (S3)
            assertFalse(("S_BR_1" to "S_BR_2") in footpaths)
            assertFalse(("S_BR_2" to "S_BR_1") in footpaths)
            // Far cross-station pair (Kranj AP <-> Ljubljana AP) MUST be absent
            assertFalse(("S_KR_1" to "S_LJ_1") in footpaths)
        }
    }

    @Test
    fun `fails loudly when no agency starts with Arriva and writes no outputs`(@TempDir tempDir: Path) {
        val outDir = tempDir.resolve("out")
        val ex = assertThrows(PipelineGateException::class.java) {
            PipelineRunner(clock = fixedClock).run(baseConfig(resourceDir("fixture-no-arriva"), outDir))
        }
        assertTrue(ex.message!!.contains("Arriva"))
        assertFalse(Files.exists(outDir.resolve("odhod.db.gz")))
        assertFalse(Files.exists(outDir.resolve("manifest.json")))
    }

    @Test
    fun `every safety gate rejects bad data and leaves outputDir free of publishable artifacts`(@TempDir tempDir: Path) {
        val fixture = resourceDir("fixture-basic")
        val runner = PipelineRunner(clock = fixedClock)

        val cases = listOf(
            "routes" to { out: Path -> baseConfig(fixture, out).copy(minRoutes = 300) },
            "trips" to { out: Path -> baseConfig(fixture, out).copy(minTrips = 4000) },
            "stop_times" to { out: Path -> baseConfig(fixture, out).copy(minStopTimes = 80000) },
            "feed_end" to { out: Path -> baseConfig(fixture, out).copy(today = LocalDate.of(2027, 3, 15)) },
            "db_gz_size" to { out: Path -> baseConfig(fixture, out).copy(maxDbGzBytes = 100L) },
            "smoke_trips" to { out: Path -> baseConfig(fixture, out).copy(minSmokeTrips = 30) },
        )

        for ((label, configFn) in cases) {
            val outDir = tempDir.resolve("out-$label")
            assertThrows(PipelineGateException::class.java, {
                runner.run(configFn(outDir))
            }, "Expected gate '$label' to fail")
            assertFalse(Files.exists(outDir.resolve("odhod.db")), "Gate '$label' leaked odhod.db")
            assertFalse(Files.exists(outDir.resolve("odhod.db.gz")), "Gate '$label' leaked odhod.db.gz")
            assertFalse(Files.exists(outDir.resolve("manifest.json")), "Gate '$label' leaked manifest.json")
        }
    }

    @Test
    fun `reads GTFS from zip archive and skips shapes txt`(@TempDir tempDir: Path) {
        val fixture = resourceDir("fixture-basic")
        val zipPath = tempDir.resolve("fixture.zip")
        ZipOutputStream(Files.newOutputStream(zipPath)).use { zos ->
            Files.list(fixture).use { files ->
                for (file in files) {
                    if (Files.isRegularFile(file)) {
                        zos.putNextEntry(ZipEntry(file.fileName.toString()))
                        zos.write(Files.readAllBytes(file))
                        zos.closeEntry()
                    }
                }
            }
            // Add a deliberately malformed shapes.txt — must be skipped completely without reading
            zos.putNextEntry(ZipEntry("shapes.txt"))
            zos.write("CORRUPT_SHAPES_MUST_NEVER_BE_READ\n!!!".toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }

        val outDir = tempDir.resolve("out-zip")
        val cfg = baseConfig(fixture, outDir).copy(inputDir = null, inputZip = zipPath)
        val result = PipelineRunner(clock = fixedClock).run(cfg)
        assertEquals(6, result.trips)
        assertEquals(sha256File(zipPath), result.sourceSha256)
    }

    @Test
    fun `downloader honors ETag 304 and retries transient 503 and truncated zip with backoff`(@TempDir tempDir: Path) {
        val attempts = AtomicInteger(0)
        // Build a real minimal valid zip in memory
        val validZipBytes = java.io.ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("agency.txt"))
                zos.write("agency_id,agency_name\n1123,Arriva d.o.o.\n".toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
            baos.toByteArray()
        }
        val corruptBytes = "<html>temporary server error</html>".toByteArray(StandardCharsets.UTF_8)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/gtfs.zip") { exchange ->
            val callNum = attempts.incrementAndGet()
            val ifNoneMatch = exchange.requestHeaders.getFirst("If-None-Match")
            when {
                callNum == 1 -> {
                    exchange.sendResponseHeaders(503, -1)
                }
                callNum == 2 -> {
                    exchange.sendResponseHeaders(200, corruptBytes.size.toLong())
                    exchange.responseBody.use { it.write(corruptBytes) }
                }
                ifNoneMatch == "\"etag-v1\"" -> {
                    exchange.sendResponseHeaders(304, -1)
                }
                else -> {
                    exchange.responseHeaders.add("ETag", "\"etag-v1\"")
                    exchange.responseHeaders.add("Last-Modified", "Wed, 16 Dec 2026 14:00:00 GMT")
                    exchange.sendResponseHeaders(200, validZipBytes.size.toLong())
                    exchange.responseBody.use { it.write(validZipBytes) }
                }
            }
            exchange.close()
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/gtfs.zip"
            val slept = ArrayList<Long>()
            val downloader = GtfsDownloader(
                maxAttempts = 3,
                initialBackoffMs = 50L,
                sleepFn = { slept.add(it) },
            )
            val cacheDir = tempDir.resolve("cache")
            val first = downloader.download(url, cacheDir)
            assertFalse(first.fromCache304)
            assertEquals(listOf(50L, 150L), slept)
            assertEquals(3, attempts.get())

            val second = downloader.download(url, cacheDir)
            assertTrue(second.fromCache304)
            assertEquals(first.sha256, second.sha256)
            assertEquals(4, attempts.get())
        } finally {
            server.stop(0)
        }
    }
}
