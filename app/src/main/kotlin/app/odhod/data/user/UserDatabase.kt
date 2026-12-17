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
    ],
    version = 3,
    exportSchema = false,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun favouriteRouteDao(): FavouriteRouteDao
    abstract fun favouriteStationDao(): FavouriteStationDao
    abstract fun recentSearchDao(): RecentSearchDao
    abstract fun departureReminderDao(): DepartureReminderDao
    abstract fun widgetConfigDao(): WidgetConfigDao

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
    }
}
