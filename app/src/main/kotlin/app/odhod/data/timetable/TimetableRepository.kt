package app.odhod.data.timetable

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import app.odhod.BuildConfig
import app.odhod.core.model.TimetableManifest
import app.odhod.core.routing.RaptorEngine
import app.odhod.core.routing.TimetableGraph
import app.odhod.core.routing.TimetableMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

sealed interface TimetableLoadState {
    data object Loading : TimetableLoadState
    data class Ready(
        val graph: TimetableGraph,
        val engine: RaptorEngine,
        val metadata: TimetableMetadata,
    ) : TimetableLoadState
    data class Error(val message: String) : TimetableLoadState
}

/**
 * Owns the read-only `timetable/odhod.db` handle, in-memory [TimetableGraph] / [RaptorEngine],
 * and mutex-guarded atomic swap + backup restore.
 */
class TimetableRepository(
    private val context: Context,
    private val validator: TimetableDbValidator,
) : TimetableSwapController {
    val timetableDir: File = File(context.filesDir, "timetable")
    val liveDbFile: File = File(timetableDir, TimetableUpdateManager.DB_NAME)
    private val backupDbFile: File = File(timetableDir, TimetableUpdateManager.DB_BAK_NAME)

    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private var openDb: SQLiteDatabase? = null

    private val _state = MutableStateFlow<TimetableLoadState>(TimetableLoadState.Loading)
    val state: StateFlow<TimetableLoadState> = _state.asStateFlow()

    fun readBundledSeedManifest(): TimetableManifest? = runCatching {
        context.assets.open("odhod_seed_manifest.json").bufferedReader().use {
            json.decodeFromString<TimetableManifest>(it.readText())
        }
    }.getOrNull()

    fun openBundledSeedGz() = context.assets.open("odhod_seed.bin")

    suspend fun initialize(updateManager: TimetableUpdateManager) {
        withContext(Dispatchers.IO) {
            try {
                updateManager.ensureBundledSeedInstalled(
                    seedManifest = readBundledSeedManifest(),
                    openSeedGz = { openBundledSeedGz() },
                )
                reloadUnderLock()
            } catch (e: Throwable) {
                if (BuildConfig.DEBUG) Log.e("OdhodPerf", "Failed to initialize timetable", e)
                _state.value = TimetableLoadState.Error(e.message ?: "Unknown error")
            }
        }
    }

    suspend fun ensureLoaded(): TimetableLoadState.Ready? {
        val current = _state.value
        if (current is TimetableLoadState.Ready) return current
        return withContext(Dispatchers.IO) {
            runCatching { reloadUnderLock() }.getOrNull()
        }
    }

    override suspend fun currentFeedVersion(): String? {
        val cur = _state.value
        if (cur is TimetableLoadState.Ready) return cur.metadata.feedVersion
        return currentDbMeta()?.feedVersion
    }

    override suspend fun currentDbMeta(): ValidatedDbMeta? = withContext(Dispatchers.IO) {
        if (!liveDbFile.isFile) return@withContext null
        validator.validate(liveDbFile, BuildConfig.SUPPORTED_SCHEMA_VERSION)
    }

    override suspend fun atomicSwapAndReload(candidateDbFile: File): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            // 1. Close existing read-only handle before swapping on disk
            closeHandleLocked()

            // 2. Keep a backup of the currently working DB
            val hadExisting = liveDbFile.isFile
            if (hadExisting) {
                Files.copy(liveDbFile.toPath(), backupDbFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }

            // 3. Atomically move validated candidate -> live odhod.db
            TimetableUpdateManager.atomicMove(candidateDbFile, liveDbFile)

            // 4. Reopen and rebuild in-memory RAPTOR graph; restore backup on any failure
            try {
                loadGraphLocked()
                true
            } catch (e: Throwable) {
                if (BuildConfig.DEBUG) Log.e("OdhodPerf", "Swap reload failed; restoring backup", e)
                closeHandleLocked()
                if (hadExisting && backupDbFile.isFile) {
                    TimetableUpdateManager.atomicMove(backupDbFile, liveDbFile)
                    runCatching { loadGraphLocked() }
                }
                false
            }
        }
    }

    private suspend fun reloadUnderLock(): TimetableLoadState.Ready = mutex.withLock {
        val current = _state.value
        if (current is TimetableLoadState.Ready && openDb?.isOpen == true) return@withLock current
        closeHandleLocked()
        loadGraphLocked()
    }

    private fun loadGraphLocked(): TimetableLoadState.Ready {
        val startNs = System.nanoTime()
        val db = SQLiteDatabase.openDatabase(
            liveDbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        val graph = try {
            TimetableGraph.load(AndroidSqliteTimetableSource(db))
        } catch (t: Throwable) {
            runCatching { db.close() }
            throw t
        }
        val engine = RaptorEngine(graph)
        openDb = db
        val ready = TimetableLoadState.Ready(
            graph = graph,
            engine = engine,
            metadata = graph.metadata,
        )
        _state.value = ready
        if (BuildConfig.DEBUG) {
            val ms = (System.nanoTime() - startNs) / 1_000_000.0
            Log.d(
                "OdhodPerf",
                "index_load_ms=%.1f feed=%s stations=%d stops=%d trips=%d".format(
                    ms,
                    graph.metadata.feedVersion,
                    graph.stationCount,
                    graph.stopCount,
                    graph.tripCount,
                ),
            )
        }
        return ready
    }

    private fun closeHandleLocked() {
        runCatching { openDb?.close() }
        openDb = null
    }
}
