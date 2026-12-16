package app.odhod.data.timetable

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.odhod.data.appupdate.AppUpdateChecker
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class TimetableUpdateWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val timetableUpdateManager: TimetableUpdateManager,
    private val appUpdateChecker: AppUpdateChecker,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val ttResult = timetableUpdateManager.checkAndUpdate()
        appUpdateChecker.checkIfDue()
        return when (ttResult) {
            is TimetableUpdateResult.NetworkError,
            is TimetableUpdateResult.ChecksumMismatch,
            -> Result.retry()
            else -> Result.success()
        }
    }

    companion object {
        private const val WORK_NAME = "odhod_daily_timetable_update"

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<TimetableUpdateWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
