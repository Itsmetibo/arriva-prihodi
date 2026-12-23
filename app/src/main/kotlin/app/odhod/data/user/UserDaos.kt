package app.odhod.data.user

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FavouriteRouteDao {
    @Query("SELECT * FROM favourite_route ORDER BY createdAtEpochMs DESC")
    fun observeAll(): Flow<List<FavouriteRouteEntity>>

    @Query("SELECT * FROM favourite_route ORDER BY createdAtEpochMs DESC")
    suspend fun getAll(): List<FavouriteRouteEntity>

    @Query("SELECT * FROM favourite_route WHERE fromStationName = :from AND toStationName = :to LIMIT 1")
    suspend fun find(from: String, to: String): FavouriteRouteEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: FavouriteRouteEntity): Long

    @Query("DELETE FROM favourite_route WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM favourite_route WHERE fromStationName = :from AND toStationName = :to")
    suspend fun deleteByNames(from: String, to: String)
}

@Dao
interface FavouriteStationDao {
    @Query("SELECT * FROM favourite_station ORDER BY createdAtEpochMs DESC")
    fun observeAll(): Flow<List<FavouriteStationEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: FavouriteStationEntity): Long

    @Query("DELETE FROM favourite_station WHERE stationName = :stationName")
    suspend fun deleteByName(stationName: String)
}

@Dao
interface RecentSearchDao {
    @Query("SELECT * FROM recent_search ORDER BY searchedAtEpochMs DESC LIMIT 10")
    fun observeRecent(): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecentSearchEntity)

    @Query("DELETE FROM recent_search WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query(
        """
        DELETE FROM recent_search
        WHERE id NOT IN (
            SELECT id FROM recent_search ORDER BY searchedAtEpochMs DESC LIMIT 10
        )
        """
    )
    suspend fun trimToTen()
}

@Dao
interface DepartureReminderDao {
    @Query("SELECT * FROM departure_reminder ORDER BY triggerEpochMs ASC")
    fun observeAll(): Flow<List<DepartureReminderEntity>>

    @Query("SELECT * FROM departure_reminder ORDER BY triggerEpochMs ASC")
    suspend fun getAll(): List<DepartureReminderEntity>

    @Query("SELECT * FROM departure_reminder WHERE id = :id")
    suspend fun getById(id: Long): DepartureReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DepartureReminderEntity): Long

    @Query("DELETE FROM departure_reminder WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WidgetConfigDao {
    @Query("SELECT * FROM widget_config")
    suspend fun getAll(): List<WidgetConfigEntity>

    @Query("SELECT * FROM widget_config WHERE appWidgetId = :appWidgetId")
    suspend fun getByWidgetId(appWidgetId: Int): WidgetConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WidgetConfigEntity)

    @Query("DELETE FROM widget_config WHERE appWidgetId = :appWidgetId")
    suspend fun deleteByWidgetId(appWidgetId: Int)
}

@Dao
interface StationWidgetConfigDao {
    @Query("SELECT * FROM station_widget_config")
    suspend fun getAll(): List<StationWidgetConfigEntity>

    @Query("SELECT * FROM station_widget_config WHERE appWidgetId = :appWidgetId")
    suspend fun getByWidgetId(appWidgetId: Int): StationWidgetConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: StationWidgetConfigEntity)

    @Query("DELETE FROM station_widget_config WHERE appWidgetId = :appWidgetId")
    suspend fun deleteByWidgetId(appWidgetId: Int)
}

@Dao
interface MultiWidgetConfigDao {
    @Query("SELECT * FROM multi_widget_config")
    suspend fun getAll(): List<MultiWidgetConfigEntity>

    @Query("SELECT * FROM multi_widget_config WHERE appWidgetId = :appWidgetId")
    suspend fun getByWidgetId(appWidgetId: Int): MultiWidgetConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MultiWidgetConfigEntity)

    @Query("DELETE FROM multi_widget_config WHERE appWidgetId = :appWidgetId")
    suspend fun deleteByWidgetId(appWidgetId: Int)
}
