package app.odhod.core.model

import kotlinx.serialization.Serializable

object TimetableSchema {
    const val CURRENT_SCHEMA_VERSION: Int = 1
    const val DEFAULT_GTFS_URL: String = "https://dujpp.si/gtfs/dujpp-ijpp.zip"
    const val DB_FILE_NAME: String = "odhod.db"
    const val DB_GZ_FILE_NAME: String = "odhod.db.gz"
    const val MANIFEST_FILE_NAME: String = "manifest.json"
    const val LAST_RUN_FILE_NAME: String = "last-run.json"
    const val DUJPP_ATTRIBUTION_SL: String = "Vir podatkov: DUJPP (nap.si), licenca CC BY-SA 4.0"
    const val DUJPP_ATTRIBUTION_EN: String = "Data source: DUJPP (nap.si), licensed CC BY-SA 4.0"
}

@Serializable
data class TimetableStats(
    val routes: Int,
    val trips: Int,
    val stops: Int,
    val stations: Int,
)

@Serializable
data class TimetableManifest(
    val schemaVersion: Int,
    val feedVersion: String,
    val builtAtUtc: String,
    val feedStart: String,
    val feedEnd: String,
    val dbFile: String,
    val sha256: String,
    val sizeBytes: Long,
    val stats: TimetableStats,
)

@Serializable
data class LastRunInfo(
    val schemaVersion: Int,
    val feedVersion: String,
    val builtAtUtc: String,
    val lastCheckedAtUtc: String,
    val feedStart: String,
    val feedEnd: String,
    val sourceSha256: String = "",
    val sha256: String,
    val sizeBytes: Long,
    val stats: TimetableStats,
)
