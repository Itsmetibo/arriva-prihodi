package app.odhod.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.data.user.DepartureReminderDao
import app.odhod.data.user.DepartureReminderEntity
import java.time.Clock

interface AlarmBackend {
    fun canScheduleExactAlarms(): Boolean
    fun scheduleAlarm(reminder: DepartureReminderEntity, exact: Boolean)
    fun cancelAlarm(reminderId: Long)
}

class AndroidAlarmBackend(private val context: Context) : AlarmBackend {
    private val alarmManager: AlarmManager?
        get() = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    override fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return alarmManager?.canScheduleExactAlarms() == true
    }

    override fun scheduleAlarm(reminder: DepartureReminderEntity, exact: Boolean) {
        val am = alarmManager ?: return
        val pi = buildPendingIntent(reminder)
        if (exact && canScheduleExactAlarms()) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerEpochMs, pi)
                return
            } catch (_: SecurityException) {
                // Fall back safely to inexact if exact permission was revoked concurrently.
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerEpochMs, pi)
    }

    override fun cancelAlarm(reminderId: Long) {
        val am = alarmManager ?: return
        val intent = Intent(context, ReminderAlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            requestCodeFor(reminderId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun buildPendingIntent(reminder: DepartureReminderEntity): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            putExtra(ReminderAlarmReceiver.EXTRA_REMINDER_ID, reminder.id)
            putExtra(ReminderAlarmReceiver.EXTRA_ROUTE_SHORT, reminder.routeShortName)
            putExtra(ReminderAlarmReceiver.EXTRA_FROM_NAME, reminder.fromStationName)
            putExtra(ReminderAlarmReceiver.EXTRA_TO_NAME, reminder.toStationName)
            putExtra(ReminderAlarmReceiver.EXTRA_DEP_EPOCH_SEC, reminder.departureEpochSec)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(reminder.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun requestCodeFor(reminderId: Long): Int = 40_000 + (reminderId.toInt() and 0x7FFF)
}

sealed interface ScheduleReminderResult {
    data class Scheduled(val entity: DepartureReminderEntity) : ScheduleReminderResult
    data class ExactAlarmPermissionNeeded(val triggerEpochMs: Long) : ScheduleReminderResult
    data object InPast : ScheduleReminderResult
}

class ReminderScheduler(
    private val reminderDao: DepartureReminderDao,
    private val alarmBackend: AlarmBackend,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun canScheduleExactAlarms(): Boolean = alarmBackend.canScheduleExactAlarms()

    suspend fun schedule(
        journey: Journey,
        fromLabel: String,
        toLabel: String,
        leadMinutes: Int,
        allowInexactFallback: Boolean,
    ): ScheduleReminderResult {
        val firstRide = journey.legs.filterIsInstance<JourneyLeg.Ride>().firstOrNull()
            ?: return ScheduleReminderResult.InPast
        val triggerEpochMs = journey.departure.minusSeconds(leadMinutes.toLong() * 60L).toEpochMilli()
        if (triggerEpochMs <= clock.millis()) {
            return ScheduleReminderResult.InPast
        }

        val canExact = alarmBackend.canScheduleExactAlarms()
        if (!canExact && !allowInexactFallback) {
            return ScheduleReminderResult.ExactAlarmPermissionNeeded(triggerEpochMs)
        }

        val draft = DepartureReminderEntity(
            tripId = firstRide.tripId,
            serviceDateIso = firstRide.serviceDate.toString(),
            routeShortName = firstRide.route.shortName,
            fromStationName = fromLabel,
            toStationName = toLabel,
            departureEpochSec = journey.departure.epochSecond,
            triggerEpochMs = triggerEpochMs,
            leadMinutes = leadMinutes,
            isInexact = !canExact,
        )
        val assignedId = reminderDao.insert(draft)
        val saved = draft.copy(id = assignedId)
        alarmBackend.scheduleAlarm(saved, exact = canExact)
        return ScheduleReminderResult.Scheduled(saved)
    }

    suspend fun cancel(reminderId: Long) {
        alarmBackend.cancelAlarm(reminderId)
        reminderDao.deleteById(reminderId)
    }

    suspend fun rescheduleAllFuture() {
        val nowMs = clock.millis()
        val canExact = alarmBackend.canScheduleExactAlarms()
        for (reminder in reminderDao.getAll()) {
            if (reminder.triggerEpochMs <= nowMs) {
                reminderDao.deleteById(reminder.id)
            } else {
                alarmBackend.scheduleAlarm(reminder, exact = canExact)
            }
        }
    }
}
