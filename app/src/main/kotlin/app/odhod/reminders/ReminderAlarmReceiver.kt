package app.odhod.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.odhod.data.user.DepartureReminderDao
import app.odhod.data.user.DepartureReminderEntity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ReminderAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var reminderDao: DepartureReminderDao

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        if (reminderId <= 0L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val reminder = reminderDao.getById(reminderId) ?: DepartureReminderEntity(
                    id = reminderId,
                    tripId = "",
                    serviceDateIso = "",
                    routeShortName = intent.getStringExtra(EXTRA_ROUTE_SHORT).orEmpty(),
                    fromStationName = intent.getStringExtra(EXTRA_FROM_NAME).orEmpty(),
                    toStationName = intent.getStringExtra(EXTRA_TO_NAME).orEmpty(),
                    departureEpochSec = intent.getLongExtra(EXTRA_DEP_EPOCH_SEC, 0L),
                    triggerEpochMs = 0L,
                    leadMinutes = 0,
                    isInexact = false,
                )
                if (reminder.routeShortName.isNotBlank() && reminder.departureEpochSec > 0L) {
                    ReminderNotificationHelper.postDepartureNotification(context, reminder)
                }
                reminderDao.deleteById(reminderId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_REMINDER_ID = "odhod.extra.reminder_id"
        const val EXTRA_ROUTE_SHORT = "odhod.extra.route_short"
        const val EXTRA_FROM_NAME = "odhod.extra.from_name"
        const val EXTRA_TO_NAME = "odhod.extra.to_name"
        const val EXTRA_DEP_EPOCH_SEC = "odhod.extra.dep_epoch_sec"
    }
}
