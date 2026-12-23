package app.odhod.data.user

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Upgrading from v1.0.0 (user DB v2) must keep the user's favourites and widgets. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UserDbMigrationTest {
    private val v2Schema = listOf(
        "CREATE TABLE IF NOT EXISTS `favourite_route` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fromStationName` TEXT NOT NULL, `toStationName` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_favourite_route_fromStationName_toStationName` ON `favourite_route` (`fromStationName`, `toStationName`)",
        "CREATE TABLE IF NOT EXISTS `favourite_station` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `stationName` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_favourite_station_stationName` ON `favourite_station` (`stationName`)",
        "CREATE TABLE IF NOT EXISTS `recent_search` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fromStationName` TEXT NOT NULL, `toStationName` TEXT NOT NULL, `searchedAtEpochMs` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_recent_search_fromStationName_toStationName` ON `recent_search` (`fromStationName`, `toStationName`)",
        "CREATE TABLE IF NOT EXISTS `departure_reminder` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tripId` TEXT NOT NULL, `serviceDateIso` TEXT NOT NULL, `routeShortName` TEXT NOT NULL, `fromStationName` TEXT NOT NULL, `toStationName` TEXT NOT NULL, `departureEpochSec` INTEGER NOT NULL, `triggerEpochMs` INTEGER NOT NULL, `leadMinutes` INTEGER NOT NULL, `isInexact` INTEGER NOT NULL, `boardingStopId` TEXT NOT NULL, `boardingDepartureEpochSec` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `widget_config` (`appWidgetId` INTEGER NOT NULL, `favouriteRouteId` INTEGER NOT NULL, `fromStationName` TEXT NOT NULL, `toStationName` TEXT NOT NULL, PRIMARY KEY(`appWidgetId`))",
        "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
        "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'fb0057da27c33638cd2d2af762791efd')",
    )

    @Test
    fun migration2to3_keepsFavouritesAndWidgetConfig() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null).use { db ->
            v2Schema.forEach(db::execSQL)
            db.execSQL("INSERT INTO favourite_route (fromStationName, toStationName, createdAtEpochMs) VALUES ('Kranj AP', 'Ljubljana AP', 1)")
            db.execSQL("INSERT INTO widget_config (appWidgetId, favouriteRouteId, fromStationName, toStationName) VALUES (7, 1, 'Kranj AP', 'Ljubljana AP')")
            db.version = 2
        }

        val room = Room.databaseBuilder(context, UserDatabase::class.java, name)
            .addMigrations(UserDatabase.MIGRATION_2_3, UserDatabase.MIGRATION_3_4)
            .build()
        try {
            assertEquals(1, room.favouriteRouteDao().getAll().size)
            val widget = room.widgetConfigDao().getByWidgetId(7)
            assertNotNull(widget)
            assertEquals("Kranj AP", widget!!.fromStationName)
            assertEquals("SYSTEM", widget.look)
            assertEquals(100, widget.bgAlphaPercent)
            assertEquals(0, widget.accentIndex)
            assertFalse(widget.largeText)
            assertFalse(widget.reversed)

            // Verify new v4 widget tables work seamlessly after 2 -> 3 -> 4 migration
            room.stationWidgetConfigDao().upsert(
                StationWidgetConfigEntity(appWidgetId = 11, stationName = "Kranj AP", look = "FROSTED"),
            )
            assertEquals("Kranj AP", room.stationWidgetConfigDao().getByWidgetId(11)?.stationName)
            assertEquals("FROSTED", room.stationWidgetConfigDao().getByWidgetId(11)?.look)

            room.multiWidgetConfigDao().upsert(
                MultiWidgetConfigEntity(appWidgetId = 12, look = "MATERIAL_YOU", includeReverse = true),
            )
            assertEquals(true, room.multiWidgetConfigDao().getByWidgetId(12)?.includeReverse)
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
}
