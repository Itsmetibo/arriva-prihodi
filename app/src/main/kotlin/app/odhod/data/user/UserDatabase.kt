package app.odhod.data.user

import androidx.room.Database
import androidx.room.RoomDatabase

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
    version = 2,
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
    }
}
