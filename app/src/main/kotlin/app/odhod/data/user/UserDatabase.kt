package app.odhod.data.user

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Separate Room database for user data ONLY (`odhod_user.db`).
 * Never touches or shares files with the read-only replaceable timetable DB (`timetable/odhod.db`).
 */
@Database(
    entities = [
        FavouriteRouteEntity::class,
        FavouriteStationEntity::class,
        RecentSearchEntity::class,
        DepartureReminderEntity::class,
        WidgetConfigEntity::class,
        StationWidgetConfigEntity::class,
        MultiWidgetConfigEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun favouriteRouteDao(): FavouriteRouteDao
    abstract fun favouriteStationDao(): FavouriteStationDao
    abstract fun recentSearchDao(): RecentSearchDao
    abstract fun departureReminderDao(): DepartureReminderDao
    abstract fun widgetConfigDao(): WidgetConfigDao
    abstract fun stationWidgetConfigDao(): StationWidgetConfigDao
    abstract fun multiWidgetConfigDao(): MultiWidgetConfigDao

    companion object {
        const val DB_NAME: String = "odhod_user.db"

        /** v1.0.0 → v1.1.0: per-widget style columns. Keeps every existing row. */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `widget_config` ADD COLUMN `look` TEXT NOT NULL DEFAULT 'SYSTEM'")
                db.execSQL("ALTER TABLE `widget_config` ADD COLUMN `bgAlphaPercent` INTEGER NOT NULL DEFAULT 100")
                db.execSQL("ALTER TABLE `widget_config` ADD COLUMN `accentIndex` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `widget_config` ADD COLUMN `largeText` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `widget_config` ADD COLUMN `reversed` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v1.2.0 → v1.3.0: Station Board and Multi-Route widget config tables. Keeps every existing row. */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `station_widget_config` (
                        `appWidgetId` INTEGER NOT NULL,
                        `stationName` TEXT NOT NULL,
                        `look` TEXT NOT NULL DEFAULT 'MATERIAL_YOU',
                        `bgAlphaPercent` INTEGER NOT NULL DEFAULT 100,
                        `accentIndex` INTEGER NOT NULL DEFAULT 0,
                        `largeText` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`appWidgetId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `multi_widget_config` (
                        `appWidgetId` INTEGER NOT NULL,
                        `look` TEXT NOT NULL DEFAULT 'MATERIAL_YOU',
                        `bgAlphaPercent` INTEGER NOT NULL DEFAULT 100,
                        `accentIndex` INTEGER NOT NULL DEFAULT 0,
                        `largeText` INTEGER NOT NULL DEFAULT 0,
                        `includeReverse` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`appWidgetId`)
                    )
                    """.trimIndent(),
                )
            }
        }
    }
}
