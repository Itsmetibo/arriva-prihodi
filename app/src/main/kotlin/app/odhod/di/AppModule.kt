package app.odhod.di

import android.content.Context
import androidx.room.Room
import app.odhod.BuildConfig
import app.odhod.config.ManifestUrlProvider
import app.odhod.config.PostSwapHooks
import app.odhod.config.VariantManifestUrlProvider
import app.odhod.data.appupdate.AppUpdateChecker
import app.odhod.data.settings.SettingsRepository
import app.odhod.data.settings.UpdateStateStore
import app.odhod.data.timetable.AndroidSqliteDbValidator
import app.odhod.data.timetable.TimetableDbValidator
import app.odhod.data.timetable.TimetableLoadState
import app.odhod.data.timetable.TimetableRepository
import app.odhod.data.timetable.TimetableUpdateManager
import app.odhod.data.user.DepartureReminderDao
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.data.user.FavouriteStationDao
import app.odhod.data.user.MultiWidgetConfigDao
import app.odhod.data.user.RecentSearchDao
import app.odhod.data.user.StationWidgetConfigDao
import app.odhod.data.user.UserDatabase
import app.odhod.data.user.WidgetConfigDao
import app.odhod.location.OdhodLocationProvider
import app.odhod.reminders.AlarmBackend
import app.odhod.reminders.AndroidAlarmBackend
import app.odhod.reminders.ReminderNotificationHelper
import app.odhod.reminders.ReminderRevalidator
import app.odhod.reminders.ReminderScheduler
import app.odhod.widget.WidgetRefreshWorker
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.time.Duration
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(20))
        .readTimeout(Duration.ofSeconds(60))
        .callTimeout(Duration.ofSeconds(120))
        .followRedirects(true)
        .build()

    @Provides
    @Singleton
    fun provideUserDatabase(@ApplicationContext context: Context): UserDatabase =
        Room.databaseBuilder(context, UserDatabase::class.java, UserDatabase.DB_NAME)
            .addMigrations(UserDatabase.MIGRATION_2_3, UserDatabase.MIGRATION_3_4)
            // Only a downgrade (installing an older APK over a newer one) may reset user data.
            .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
            .build()

    @Provides
    fun provideFavouriteRouteDao(db: UserDatabase): FavouriteRouteDao = db.favouriteRouteDao()

    @Provides
    fun provideFavouriteStationDao(db: UserDatabase): FavouriteStationDao = db.favouriteStationDao()

    @Provides
    fun provideRecentSearchDao(db: UserDatabase): RecentSearchDao = db.recentSearchDao()

    @Provides
    fun provideDepartureReminderDao(db: UserDatabase): DepartureReminderDao = db.departureReminderDao()

    @Provides
    fun provideWidgetConfigDao(db: UserDatabase): WidgetConfigDao = db.widgetConfigDao()

    @Provides
    fun provideStationWidgetConfigDao(db: UserDatabase): StationWidgetConfigDao = db.stationWidgetConfigDao()

    @Provides
    fun provideMultiWidgetConfigDao(db: UserDatabase): MultiWidgetConfigDao = db.multiWidgetConfigDao()

    @Provides
    @Singleton
    fun provideSettingsRepository(@ApplicationContext context: Context): SettingsRepository =
        SettingsRepository(context)

    @Provides
    @Singleton
    fun provideUpdateStateStore(repo: SettingsRepository): UpdateStateStore = repo

    @Provides
    @Singleton
    fun provideManifestUrlProvider(@ApplicationContext context: Context): ManifestUrlProvider =
        VariantManifestUrlProvider(context)

    @Provides
    @Singleton
    fun provideTimetableDbValidator(): TimetableDbValidator = AndroidSqliteDbValidator()

    @Provides
    @Singleton
    fun provideTimetableRepository(
        @ApplicationContext context: Context,
        validator: TimetableDbValidator,
    ): TimetableRepository = TimetableRepository(context, validator)

    @Provides
    @Singleton
    fun provideAlarmBackend(@ApplicationContext context: Context): AlarmBackend =
        AndroidAlarmBackend(context)

    @Provides
    @Singleton
    fun provideReminderScheduler(
        reminderDao: DepartureReminderDao,
        alarmBackend: AlarmBackend,
    ): ReminderScheduler = ReminderScheduler(
        reminderDao = reminderDao,
        alarmBackend = alarmBackend,
    )

    @Provides
    @Singleton
    fun provideLocationProvider(@ApplicationContext context: Context): OdhodLocationProvider =
        OdhodLocationProvider(context)

    @Provides
    @Singleton
    fun providePostSwapHooks(
        @ApplicationContext context: Context,
        timetableRepository: TimetableRepository,
        reminderDao: DepartureReminderDao,
        alarmBackend: AlarmBackend,
    ): PostSwapHooks = object : PostSwapHooks {
        override suspend fun onTimetableSwapped() {
            val ready = timetableRepository.state.value as? TimetableLoadState.Ready
            if (ready != null) {
                val revalidator = ReminderRevalidator(
                    reminderDao = reminderDao,
                    alarmBackend = alarmBackend,
                    resolveTripDeparture = { tripId, serviceDate, boardingStopId ->
                        ready.graph.tripDepartureAtStop(tripId, serviceDate, boardingStopId)
                    },
                    onReminderInvalidated = { reminder ->
                        ReminderNotificationHelper.postInvalidatedNotification(context, reminder)
                    },
                    onReminderRescheduled = { oldReminder, newReminder ->
                        ReminderNotificationHelper.postRescheduledNotification(context, oldReminder, newReminder)
                    },
                )
                runCatching { revalidator.revalidate() }
            }
            runCatching { WidgetRefreshWorker.refreshAllNow(context) }
        }
    }

    @Provides
    @Singleton
    fun provideTimetableUpdateManager(
        timetableRepository: TimetableRepository,
        okHttpClient: OkHttpClient,
        manifestUrlProvider: ManifestUrlProvider,
        validator: TimetableDbValidator,
        stateStore: UpdateStateStore,
        postSwapHooks: PostSwapHooks,
    ): TimetableUpdateManager = TimetableUpdateManager(
        timetableDir = timetableRepository.timetableDir,
        okHttpClient = okHttpClient,
        manifestUrlProvider = manifestUrlProvider,
        validator = validator,
        swapController = timetableRepository,
        stateStore = stateStore,
        postSwapHooks = postSwapHooks,
        supportedSchemaVersion = BuildConfig.SUPPORTED_SCHEMA_VERSION,
    )

    @Provides
    @Singleton
    fun provideAppUpdateChecker(
        okHttpClient: OkHttpClient,
        stateStore: UpdateStateStore,
    ): AppUpdateChecker = AppUpdateChecker(
        okHttpClient = okHttpClient,
        stateStore = stateStore,
    )
}
