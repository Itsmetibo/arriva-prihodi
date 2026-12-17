package app.odhod.data.user

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "favourite_route",
    indices = [Index(value = ["fromStationName", "toStationName"], unique = true)],
)
data class FavouriteRouteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fromStationName: String,
    val toStationName: String,
    val createdAtEpochMs: Long,
)

@Entity(
    tableName = "favourite_station",
    indices = [Index(value = ["stationName"], unique = true)],
)
data class FavouriteStationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stationName: String,
    val createdAtEpochMs: Long,
)

@Entity(
    tableName = "recent_search",
    indices = [Index(value = ["fromStationName", "toStationName"], unique = true)],
)
data class RecentSearchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fromStationName: String,
    val toStationName: String,
    val searchedAtEpochMs: Long,
)

@Entity(tableName = "departure_reminder")
data class DepartureReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: String,
    val serviceDateIso: String,
    val routeShortName: String,
    val fromStationName: String,
    val toStationName: String,
    val departureEpochSec: Long,
    val triggerEpochMs: Long,
    val leadMinutes: Int,
    val isInexact: Boolean,
    val boardingStopId: String = "",
    val boardingDepartureEpochSec: Long = departureEpochSec,
)

@Entity(tableName = "widget_config")
data class WidgetConfigEntity(
    @PrimaryKey val appWidgetId: Int,
    val favouriteRouteId: Long,
    val fromStationName: String,
    val toStationName: String,
    /** Widget look: SYSTEM, LIGHT, DARK or BLACK. */
    @ColumnInfo(defaultValue = "SYSTEM") val look: String = "SYSTEM",
    /** Background opacity: 100, 75, 50 or 0 (see-through). */
    @ColumnInfo(defaultValue = "100") val bgAlphaPercent: Int = 100,
    @ColumnInfo(defaultValue = "0") val accentIndex: Int = 0,
    @ColumnInfo(defaultValue = "0") val largeText: Boolean = false,
    /** Show the favourite route in the opposite direction (to → from). */
    @ColumnInfo(defaultValue = "0") val reversed: Boolean = false,
)
