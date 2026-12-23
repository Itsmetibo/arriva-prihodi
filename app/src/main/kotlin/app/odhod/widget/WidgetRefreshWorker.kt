package app.odhod.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class WidgetRefreshWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!hasAnyWidgets(applicationContext)) {
            cancelPeriodic(applicationContext)
            return Result.success()
        }
        refreshAllNow(applicationContext)
        return Result.success()
    }

    companion object {
        const val WORK_NAME: String = "odhod_widget_refresh"

        suspend fun hasAnyWidgets(context: Context, excludingGlanceId: GlanceId? = null): Boolean {
            val manager = GlanceAppWidgetManager(context)
            val allIds = buildList {
                runCatching { addAll(manager.getGlanceIds(OdhodWidget::class.java)) }
                runCatching { addAll(manager.getGlanceIds(StationBoardWidget::class.java)) }
                runCatching { addAll(manager.getGlanceIds(MultiRouteWidget::class.java)) }
            }
            return allIds.any { it != excludingGlanceId }
        }

        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }

        suspend fun cancelPeriodicIfNoWidgets(context: Context, excludingGlanceId: GlanceId? = null) {
            if (!hasAnyWidgets(context, excludingGlanceId)) {
                cancelPeriodic(context)
            }
        }

        suspend fun refreshAllNow(context: Context) {
            OdhodWidget.refreshAll(context)
            StationBoardWidget.refreshAll(context)
            MultiRouteWidget.refreshAll(context)
        }

        suspend fun refreshAllIfAny(context: Context) {
            if (hasAnyWidgets(context)) {
                schedulePeriodic(context)
                refreshAllNow(context)
            }
        }
    }
}
