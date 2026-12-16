package app.odhod.data.timetable

import app.odhod.config.ManifestUrlProvider
import app.odhod.config.PostSwapHooks
import app.odhod.core.model.TimetableManifest
import app.odhod.core.model.TimetableStats
import app.odhod.data.settings.UpdateStateStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.GZIPOutputStream

class TimetableUpdateManagerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var timetableDir: File
    private lateinit var liveDb: File
    private lateinit var stateStore: FakeUpdateStateStore
    private var postSwapCalls = 0

    private val fixedClock = Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC)
    private val json = Json

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        timetableDir = tempFolder.newFolder("timetable")
        liveDb = File(timetableDir, TimetableUpdateManager.DB_NAME)
        stateStore = FakeUpdateStateStore()
        postSwapCalls = 0
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun gzipBytes(content: String): Pair<ByteArray, String> {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(content.toByteArray(StandardCharsets.UTF_8)) }
        val gz = baos.toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(gz)
            .joinToString("") { "%02x".format(it) }
        return gz to sha
    }

    private fun manifestJson(
        schemaVersion: Int = 1,
        feedVersion: String = "261217.0230000",
        builtAtUtc: String = "2026-12-17T02:35:00Z",
        sha256: String,
        sizeBytes: Long,
    ): String = json.encodeToString(
        TimetableManifest(
            schemaVersion = schemaVersion,
            feedVersion = feedVersion,
            builtAtUtc = builtAtUtc,
            feedStart = "2025-12-29",
            feedEnd = "2028-01-02",
            dbFile = "odhod.db.gz",
            sha256 = sha256,
            sizeBytes = sizeBytes,
            stats = TimetableStats(519, 8117, 3679, 1968),
        ),
    )

    private fun createManager(
        failReloadOnSwap: Boolean = false,
        validator: TimetableDbValidator = ContentMetaValidator(),
    ): TimetableUpdateManager {
        val swapController = FileSwapController(timetableDir, validator, failReloadOnSwap)
        return TimetableUpdateManager(
            timetableDir = timetableDir,
            okHttpClient = OkHttpClient(),
            manifestUrlProvider = object : ManifestUrlProvider {
                override fun getManifestUrl(): String = server.url("/manifest.json").toString()
            },
            validator = validator,
            swapController = swapController,
            stateStore = stateStore,
            postSwapHooks = object : PostSwapHooks {
                override suspend fun onTimetableSwapped() {
                    postSwapCalls++
                }
            },
            supportedSchemaVersion = 1,
            clock = fixedClock,
        )
    }

    @Test
    fun goodUpdate_verifiesSha_gunzips_validates_swaps_createsBackup_andFiresHooks() = runTest {
        liveDb.writeText("VALID|1|261216.1453580|2026-12-16T19:00:00Z")
        val (gz, sha) = gzipBytes("VALID|1|261217.0230000|2026-12-17T02:35:00Z")
        server.enqueue(MockResponse(body = manifestJson(sha256 = sha, sizeBytes = gz.size.toLong())))
        server.enqueue(MockResponse.Builder().body(Buffer().write(gz)).build())

        val result = createManager().checkAndUpdate()

        assertEquals(TimetableUpdateResult.Updated("261217.0230000"), result)
        assertEquals("VALID|1|261217.0230000|2026-12-17T02:35:00Z", liveDb.readText())
        val backup = File(timetableDir, TimetableUpdateManager.DB_BAK_NAME)
        assertTrue(backup.isFile)
        assertEquals("VALID|1|261216.1453580|2026-12-16T19:00:00Z", backup.readText())
        assertFalse(stateStore.schemaTooNew)
        assertEquals(1, postSwapCalls)
        assertFalse(File(timetableDir, TimetableUpdateManager.DB_GZ_TMP_NAME).exists())
        assertFalse(File(timetableDir, TimetableUpdateManager.DB_NEW_NAME).exists())
    }

    @Test
    fun shaMismatch_keepsOldDb_deletesTemp_andDoesNotSwap() = runTest {
        liveDb.writeText("VALID|1|261216.1453580|2026-12-16T19:00:00Z")
        val (gz, _) = gzipBytes("VALID|1|261217.0230000|2026-12-17T02:35:00Z")
        server.enqueue(MockResponse(body = manifestJson(sha256 = "0".repeat(64), sizeBytes = gz.size.toLong())))
        server.enqueue(MockResponse.Builder().body(Buffer().write(gz)).build())

        val result = createManager().checkAndUpdate()

        assertEquals(TimetableUpdateResult.ChecksumMismatch, result)
        assertEquals("VALID|1|261216.1453580|2026-12-16T19:00:00Z", liveDb.readText())
        assertEquals(0, postSwapCalls)
        assertFalse(File(timetableDir, TimetableUpdateManager.DB_GZ_TMP_NAME).exists())
    }

    @Test
    fun schemaTooNew_skipsDownload_keepsOldDb_andSetsBannerFlag() = runTest {
        liveDb.writeText("VALID|1|261216.1453580|2026-12-16T19:00:00Z")
        server.enqueue(MockResponse(body = manifestJson(schemaVersion = 2, sha256 = "a".repeat(64), sizeBytes = 100)))

        val result = createManager().checkAndUpdate()

        assertEquals(TimetableUpdateResult.SchemaTooNew(2), result)
        assertEquals(1, server.requestCount) // never downloaded the DB file
        assertTrue(stateStore.schemaTooNew)
        assertEquals("VALID|1|261216.1453580|2026-12-16T19:00:00Z", liveDb.readText())
        assertEquals(0, postSwapCalls)
    }

    @Test
    fun corruptDbFailsQuickCheck_keepsOldDb() = runTest {
        liveDb.writeText("VALID|1|261216.1453580|2026-12-16T19:00:00Z")
        val (gz, sha) = gzipBytes("CORRUPT_NOT_SQLITE")
        server.enqueue(MockResponse(body = manifestJson(sha256 = sha, sizeBytes = gz.size.toLong())))
        server.enqueue(MockResponse.Builder().body(Buffer().write(gz)).build())

        val result = createManager().checkAndUpdate()

        assertTrue(result is TimetableUpdateResult.ValidationFailed)
        assertEquals("VALID|1|261216.1453580|2026-12-16T19:00:00Z", liveDb.readText())
        assertEquals(0, postSwapCalls)
    }

    @Test
    fun reloadFailureAfterSwap_restoresBackupIntact() = runTest {
        liveDb.writeText("VALID|1|261216.1453580|2026-12-16T19:00:00Z")
        val (gz, sha) = gzipBytes("VALID|1|261217.0230000|2026-12-17T02:35:00Z")
        server.enqueue(MockResponse(body = manifestJson(sha256 = sha, sizeBytes = gz.size.toLong())))
        server.enqueue(MockResponse.Builder().body(Buffer().write(gz)).build())

        val result = createManager(failReloadOnSwap = true).checkAndUpdate()

        assertTrue(result is TimetableUpdateResult.RestoredFromBackup)
        assertEquals("VALID|1|261216.1453580|2026-12-16T19:00:00Z", liveDb.readText())
        assertEquals(0, postSwapCalls)
    }

    @Test
    fun bundledSeed_replacesOlderInstalledDb_andPreservesNewerInstalledDb() = runTest {
        val manager = createManager()
        val (seedGz, seedSha) = gzipBytes("VALID|1|261220.0230000|2026-12-20T02:35:00Z")
        val seedManifest = TimetableManifest(
            schemaVersion = 1,
            feedVersion = "261220.0230000",
            builtAtUtc = "2026-12-20T02:35:00Z",
            feedStart = "2025-12-29",
            feedEnd = "2028-01-02",
            dbFile = "odhod.db.gz",
            sha256 = seedSha,
            sizeBytes = seedGz.size.toLong(),
            stats = TimetableStats(519, 8117, 3679, 1968),
        )

        // Case 1: Installed DB is older than APK bundled seed -> upgrade via atomic swap (Phase 1 S6)
        liveDb.writeText("VALID|1|261216.1453580|2026-12-16T19:00:00Z")
        val upgraded = manager.ensureBundledSeedInstalled(seedManifest) { ByteArrayInputStream(seedGz) }
        assertTrue(upgraded)
        assertEquals("VALID|1|261220.0230000|2026-12-20T02:35:00Z", liveDb.readText())
        assertEquals(1, postSwapCalls)

        // Case 2: Installed DB is NEWER than APK bundled seed (downloaded online) -> do NOT downgrade!
        liveDb.writeText("VALID|1|261225.0230000|2026-12-25T02:35:00Z")
        val downgraded = manager.ensureBundledSeedInstalled(seedManifest) { ByteArrayInputStream(seedGz) }
        assertFalse(downgraded)
        assertEquals("VALID|1|261225.0230000|2026-12-25T02:35:00Z", liveDb.readText())
    }

    private class ContentMetaValidator : TimetableDbValidator {
        override fun validate(dbFile: File, maxSupportedSchemaVersion: Int): ValidatedDbMeta? {
            val text = runCatching { dbFile.readText() }.getOrNull() ?: return null
            val parts = text.split('|')
            if (parts.size != 4 || parts[0] != "VALID") return null
            val schema = parts[1].toIntOrNull() ?: return null
            if (schema > maxSupportedSchemaVersion) return null
            return ValidatedDbMeta(
                schemaVersion = schema,
                feedVersion = parts[2],
                builtAtUtc = parts[3],
                feedStart = "2025-12-29",
                feedEnd = "2028-01-02",
                stationCount = 1968,
                tripCount = 8117,
            )
        }
    }

    private class FileSwapController(
        private val dir: File,
        private val validator: TimetableDbValidator,
        private val failReload: Boolean,
    ) : TimetableSwapController {
        private val live = File(dir, TimetableUpdateManager.DB_NAME)
        private val bak = File(dir, TimetableUpdateManager.DB_BAK_NAME)

        override suspend fun currentFeedVersion(): String? = currentDbMeta()?.feedVersion
        override suspend fun currentDbMeta(): ValidatedDbMeta? = validator.validate(live, 1)

        override suspend fun atomicSwapAndReload(candidateDbFile: File): Boolean {
            val hadExisting = live.isFile
            if (hadExisting) {
                Files.copy(live.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            TimetableUpdateManager.atomicMove(candidateDbFile, live)
            if (failReload) {
                if (hadExisting && bak.isFile) {
                    TimetableUpdateManager.atomicMove(bak, live)
                }
                return false
            }
            return true
        }
    }

    private class FakeUpdateStateStore : UpdateStateStore {
        var lastCheckMs = 0L
        var schemaTooNew = false
        var lastAppCheckMs = 0L
        var appTag: String? = null
        var appUrl: String? = null

        override suspend fun getLastTimetableCheckEpochMs(): Long = lastCheckMs
        override suspend fun setLastTimetableCheckEpochMs(epochMs: Long) { lastCheckMs = epochMs }
        override suspend fun setSchemaTooNew(value: Boolean) { schemaTooNew = value }
        override suspend fun getLastAppUpdateCheckEpochMs(): Long = lastAppCheckMs
        override suspend fun setLastAppUpdateCheckEpochMs(epochMs: Long) { lastAppCheckMs = epochMs }
        override suspend fun setAvailableAppRelease(tag: String?, url: String?) { appTag = tag; appUrl = url }
    }
}
