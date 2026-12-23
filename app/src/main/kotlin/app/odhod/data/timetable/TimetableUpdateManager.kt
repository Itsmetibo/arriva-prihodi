package app.odhod.data.timetable

import app.odhod.config.ManifestUrlProvider
import app.odhod.config.PostSwapHooks
import app.odhod.core.model.TimetableManifest
import app.odhod.data.settings.UpdateStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.util.zip.GZIPInputStream

sealed interface TimetableUpdateResult {
    data object UpToDate : TimetableUpdateResult
    data class Updated(val feedVersion: String) : TimetableUpdateResult
    data class SchemaTooNew(val remoteSchemaVersion: Int) : TimetableUpdateResult
    data object ChecksumMismatch : TimetableUpdateResult
    data class ValidationFailed(val reason: String) : TimetableUpdateResult
    data class RestoredFromBackup(val reason: String) : TimetableUpdateResult
    data class NetworkError(val message: String) : TimetableUpdateResult
}

interface TimetableSwapController {
    suspend fun currentFeedVersion(): String?
    suspend fun currentDbMeta(): ValidatedDbMeta?
    /**
     * Atomically replaces the active `odhod.db` with [candidateDbFile] (keeping a `.bak` backup),
     * reopens the read-only handle, and rebuilds the in-memory routing index.
     *
     * Throws on reload failure AFTER restoring `.bak` if [restoreBackupOnFailure] applies; returns
     * `true` if the new DB is live, `false` if backup was restored.
     */
    suspend fun atomicSwapAndReload(candidateDbFile: File): Boolean
}

/**
 * Manages safe, offline-resilient updates of the replaceable `odhod.db` timetable database:
 * 1. Fetch `manifest.json`
 * 2. Reject newer `schemaVersion` (keep current DB + set banner flag)
 * 3. Compare `feedVersion`
 * 4. Download `.gz.tmp` & verify SHA-256 BEFORE gunzipping
 * 5. Gunzip to `odhod.db.new` in the same directory
 * 6. Validate `OPEN_READONLY` + `PRAGMA quick_check` + sanity query
 * 7. Atomically swap (keeping `odhod.db.bak`) + rebuild graph (restore `.bak` on failure)
 * 8. Refresh widgets & revalidate reminders
 */
class TimetableUpdateManager(
    private val timetableDir: File,
    private val okHttpClient: OkHttpClient,
    private val manifestUrlProvider: ManifestUrlProvider,
    private val validator: TimetableDbValidator,
    private val swapController: TimetableSwapController,
    private val stateStore: UpdateStateStore,
    private val postSwapHooks: PostSwapHooks,
    private val supportedSchemaVersion: Int,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Ensures `odhod.db` exists and is at least as fresh & schema-compatible as the APK's bundled seed
     * (Phase 1 S6: handles fresh installs, corrupt files, schema upgrades, and newer APK seeds).
     */
    suspend fun ensureBundledSeedInstalled(
        seedManifest: TimetableManifest?,
        openSeedGz: () -> InputStream,
    ): Boolean = withContext(Dispatchers.IO) {
        timetableDir.mkdirs()
        val liveDb = File(timetableDir, DB_NAME)
        val installedMeta = if (liveDb.isFile) validator.validate(liveDb, supportedSchemaVersion) else null

        val needsSeed = when {
            installedMeta == null -> true
            installedMeta.schemaVersion != supportedSchemaVersion -> true
            seedManifest != null && isSeedNewerThanInstalled(installedMeta, seedManifest) -> true
            else -> false
        }
        if (!needsSeed) return@withContext false

        val stagedNew = File(timetableDir, DB_NEW_NAME)
        try {
            openSeedGz().use { rawGz ->
                gunzipToFile(rawGz, stagedNew)
            }
            val seedValid = validator.validate(stagedNew, supportedSchemaVersion)
                ?: throw IllegalStateException("Bundled timetable seed failed validation")
            if (liveDb.isFile) {
                val swapped = swapController.atomicSwapAndReload(stagedNew)
                if (swapped) postSwapHooks.onTimetableSwapped()
                swapped
            } else {
                atomicMove(stagedNew, liveDb)
                true
            }
        } finally {
            if (stagedNew.exists()) stagedNew.delete()
        }
    }

    suspend fun checkIfStale(minIntervalMs: Long = 6L * 60L * 60L * 1000L): TimetableUpdateResult? {
        val last = stateStore.getLastTimetableCheckEpochMs()
        val now = clock.millis()
        if (now - last < minIntervalMs) return null
        return checkAndUpdate()
    }

    suspend fun checkAndUpdate(): TimetableUpdateResult = withContext(Dispatchers.IO) {
        timetableDir.mkdirs()
        val manifestUrlStr = manifestUrlProvider.getManifestUrl()
        val manifestUrl = runCatching { manifestUrlStr.toHttpUrl() }.getOrElse {
            return@withContext TimetableUpdateResult.NetworkError("Invalid manifest URL: $manifestUrlStr")
        }

        // 1. Fetch manifest.json
        val manifestBody = try {
            val req = Request.Builder()
                .url(manifestUrl)
                .header("User-Agent", "ArrivaPrihodiAndroid/1.0")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext TimetableUpdateResult.NetworkError("HTTP ${resp.code} fetching manifest")
                }
                resp.body.string()
            }
        } catch (e: Throwable) {
            return@withContext TimetableUpdateResult.NetworkError(e.message ?: "Network error")
        }

        val manifest = runCatching { json.decodeFromString<TimetableManifest>(manifestBody) }.getOrElse {
            return@withContext TimetableUpdateResult.ValidationFailed("Invalid manifest JSON: ${it.message}")
        }

        // 2. Check schemaVersion BEFORE downloading
        if (manifest.schemaVersion > supportedSchemaVersion) {
            stateStore.setSchemaTooNew(true)
            stateStore.setLastTimetableCheckEpochMs(clock.millis())
            return@withContext TimetableUpdateResult.SchemaTooNew(manifest.schemaVersion)
        }

        // 3. Compare feedVersion (not db.gz sha256, since nightly rebuilds change built_at_utc)
        val currentFeedVersion = swapController.currentFeedVersion()
        if (currentFeedVersion != null && currentFeedVersion == manifest.feedVersion) {
            stateStore.setSchemaTooNew(false)
            stateStore.setLastTimetableCheckEpochMs(clock.millis())
            return@withContext TimetableUpdateResult.UpToDate
        }

        // 4. Download odhod.db.gz to .gz.tmp and compute SHA-256 BEFORE gunzipping
        val dbUrl = manifestUrl.resolve(manifest.dbFile)
            ?: return@withContext TimetableUpdateResult.ValidationFailed("Cannot resolve dbFile '${manifest.dbFile}'")

        val gzTmp = File(timetableDir, DB_GZ_TMP_NAME)
        val newDb = File(timetableDir, DB_NEW_NAME)
        gzTmp.delete()
        newDb.delete()

        try {
            val actualSha = try {
                val req = Request.Builder()
                    .url(dbUrl)
                    .header("User-Agent", "ArrivaPrihodiAndroid/1.0")
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext TimetableUpdateResult.NetworkError("HTTP ${resp.code} fetching ${manifest.dbFile}")
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    resp.body.byteStream().use { input ->
                        gzTmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                digest.update(buf, 0, n)
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    digest.digest().toHexLower()
                }
            } catch (e: Throwable) {
                return@withContext TimetableUpdateResult.NetworkError(e.message ?: "Download failed")
            }

            // 5. Verify SHA-256 BEFORE gunzipping (Phase 1 S5: silent retry next time, keep existing DB)
            if (!actualSha.equals(manifest.sha256, ignoreCase = true)) {
                return@withContext TimetableUpdateResult.ChecksumMismatch
            }

            // 6. Gunzip into same directory (enables atomic rename on same filesystem)
            try {
                gzTmp.inputStream().use { gzIn ->
                    gunzipToFile(gzIn, newDb)
                }
            } catch (e: Throwable) {
                return@withContext TimetableUpdateResult.ValidationFailed("Gunzip failed: ${e.message}")
            } finally {
                gzTmp.delete()
            }

            // 7. Validate quick_check + sanity query on newDb
            val validated = validator.validate(newDb, supportedSchemaVersion)
                ?: return@withContext TimetableUpdateResult.ValidationFailed("PRAGMA quick_check or sanity query failed")

            if (validated.schemaVersion > supportedSchemaVersion) {
                stateStore.setSchemaTooNew(true)
                return@withContext TimetableUpdateResult.SchemaTooNew(validated.schemaVersion)
            }

            // 8. Atomic swap + backup + rebuild index (restores backup automatically on failure)
            val swapped = swapController.atomicSwapAndReload(newDb)
            if (!swapped) {
                return@withContext TimetableUpdateResult.RestoredFromBackup("Index rebuild failed; restored previous timetable")
            }

            // 9. Update metadata & invoke post-swap hooks (widgets + reminder revalidation)
            stateStore.setSchemaTooNew(false)
            stateStore.setLastTimetableCheckEpochMs(clock.millis())
            postSwapHooks.onTimetableSwapped()
            return@withContext TimetableUpdateResult.Updated(validated.feedVersion)
        } finally {
            gzTmp.delete()
            if (newDb.exists()) newDb.delete()
        }
    }

    companion object {
        const val DB_NAME: String = "odhod.db"
        const val DB_NEW_NAME: String = "odhod.db.new"
        const val DB_BAK_NAME: String = "odhod.db.bak"
        const val DB_GZ_TMP_NAME: String = "odhod.db.gz.tmp"

        internal fun isSeedNewerThanInstalled(installed: ValidatedDbMeta, seed: TimetableManifest): Boolean {
            val installedBuilt = runCatching { Instant.parse(installed.builtAtUtc) }.getOrNull()
            val seedBuilt = runCatching { Instant.parse(seed.builtAtUtc) }.getOrNull()
            if (installedBuilt != null && seedBuilt != null) {
                return seedBuilt.isAfter(installedBuilt)
            }
            return seed.feedVersion > installed.feedVersion
        }

        internal fun gunzipToFile(gzStream: InputStream, dest: File) {
            dest.delete()
            GZIPInputStream(gzStream).use { gzip ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = gzip.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
        }

        internal fun atomicMove(src: File, dst: File) {
            try {
                Files.move(
                    src.toPath(),
                    dst.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                if (dst.exists() && !dst.delete()) {
                    Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    return
                }
                if (!src.renameTo(dst)) {
                    Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }

        private fun ByteArray.toHexLower(): String {
            val chars = CharArray(size * 2)
            val hex = "0123456789abcdef"
            for (i in indices) {
                val v = this[i].toInt() and 0xFF
                chars[i * 2] = hex[v ushr 4]
                chars[i * 2 + 1] = hex[v and 0x0F]
            }
            return String(chars)
        }
    }
}
