package app.odhod

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import app.odhod.data.appupdate.AppUpdateChecker
import app.odhod.data.timetable.TimetableRepository
import app.odhod.data.timetable.TimetableUpdateManager
import app.odhod.data.timetable.TimetableUpdateWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class OdhodApplication : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var timetableRepository: TimetableRepository
    @Inject lateinit var timetableUpdateManager: TimetableUpdateManager
    @Inject lateinit var appUpdateChecker: AppUpdateChecker

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        TimetableUpdateWorker.schedulePeriodic(this)
        appScope.launch {
            timetableRepository.initialize(timetableUpdateManager)
            // Background freshness check (> 6 h) and weekly app-update check (never blocks UI or offline search)
            runCatching { timetableUpdateManager.checkIfStale() }
            runCatching { appUpdateChecker.checkIfDue() }
        }
    }
}
