package app.odhod.data.timetable

import android.database.sqlite.SQLiteDatabase
import java.io.File

data class ValidatedDbMeta(
    val schemaVersion: Int,
    val feedVersion: String,
    val builtAtUtc: String,
    val feedStart: String,
    val feedEnd: String,
    val stationCount: Int,
    val tripCount: Int,
)

interface TimetableDbValidator {
    /**
     * Opens [dbFile] read-only, runs `PRAGMA quick_check` and a sanity query,
     * and returns its metadata or `null` if corrupt/incompatible.
     */
    fun validate(dbFile: File, maxSupportedSchemaVersion: Int): ValidatedDbMeta?
}

class AndroidSqliteDbValidator : TimetableDbValidator {
    override fun validate(dbFile: File, maxSupportedSchemaVersion: Int): ValidatedDbMeta? {
        if (!dbFile.isFile || dbFile.length() == 0L) return null
        return runCatching {
            SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY,
            ).use { db ->
                val quickCheck = db.rawQuery("PRAGMA quick_check", null).use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
                if (quickCheck != "ok") return null

                val meta = HashMap<String, String>()
                db.rawQuery("SELECT key, value FROM meta", null).use { c ->
                    while (c.moveToNext()) meta[c.getString(0)] = c.getString(1)
                }
                val schemaVersion = meta["schema_version"]?.toIntOrNull() ?: return null
                if (schemaVersion > maxSupportedSchemaVersion) return null
                val feedVersion = meta["feed_version"]?.takeIf { it.isNotBlank() } ?: return null
                val builtAtUtc = meta["built_at_utc"] ?: ""
                val feedStart = meta["feed_start"] ?: return null
                val feedEnd = meta["feed_end"] ?: return null

                val stationCount = db.rawQuery("SELECT COUNT(*) FROM station", null).use { c ->
                    if (c.moveToFirst()) c.getInt(0) else 0
                }
                val tripCount = db.rawQuery("SELECT COUNT(*) FROM trip", null).use { c ->
                    if (c.moveToFirst()) c.getInt(0) else 0
                }
                if (stationCount <= 0 || tripCount <= 0) return null

                ValidatedDbMeta(
                    schemaVersion = schemaVersion,
                    feedVersion = feedVersion,
                    builtAtUtc = builtAtUtc,
                    feedStart = feedStart,
                    feedEnd = feedEnd,
                    stationCount = stationCount,
                    tripCount = tripCount,
                )
            }
        }.getOrNull()
    }
}
