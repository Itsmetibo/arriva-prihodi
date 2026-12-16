package app.odhod.reminders

import app.odhod.data.user.DepartureReminderDao
import app.odhod.data.user.DepartureReminderEntity
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

data class RevalidationSummary(
    val invalidated: List<DepartureReminderEntity>,
    val rescheduled: List<DepartureReminderEntity>,
)

/**
 * Re-checks all active departure reminders after a timetable DB swap.
 * - If a reminder's `(tripId, serviceDate, boardingStopId)` no longer exists in the new timetable
 *   (or its moved trigger falls in the past), cancels its alarm, removes it from Room, and notifies the user.
 * - If the trip still exists but its boarding departure moved to a different time, updates Room,
 *   reschedules the alarm, and notifies the user of the new time (Phase 5 N3).
 */
class ReminderRevalidator(
    private val reminderDao: DepartureReminderDao,
    private val alarmBackend: AlarmBackend,
    private val resolveTripDeparture: (tripId: String, serviceDate: LocalDate, boardingStopId: String) -> Instant?,
    private val onReminderInvalidated: (DepartureReminderEntity) -> Unit,
    private val onReminderRescheduled: (oldReminder: DepartureReminderEntity, newReminder: DepartureReminderEntity) -> Unit = { _, _ -> },
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun revalidate(): RevalidationSummary {
        val nowMs = clock.millis()
        val invalidated = ArrayList<DepartureReminderEntity>()
        val rescheduled = ArrayList<DepartureReminderEntity>()
        val canExact = alarmBackend.canScheduleExactAlarms()

        for (reminder in reminderDao.getAll()) {
            if (reminder.departureEpochSec * 1000L <= nowMs) {
                reminderDao.deleteById(reminder.id)
                continue
            }
            val serviceDate = runCatching { LocalDate.parse(reminder.serviceDateIso) }.getOrNull()
            val newRideDep = if (serviceDate != null) {
                resolveTripDeparture(reminder.tripId, serviceDate, reminder.boardingStopId)
            } else {
                null
            }
            if (newRideDep == null) {
                alarmBackend.cancelAlarm(reminder.id)
                reminderDao.deleteById(reminder.id)
                onReminderInvalidated(reminder)
                invalidated.add(reminder)
                continue
            }

            if (newRideDep.epochSecond != reminder.boardingDepartureEpochSec) {
                val deltaSec = newRideDep.epochSecond - reminder.boardingDepartureEpochSec
                val newDepEpochSec = reminder.departureEpochSec + deltaSec
                val newTriggerEpochMs = newDepEpochSec * 1000L - reminder.leadMinutes.toLong() * 60_000L
                if (newTriggerEpochMs <= nowMs) {
                    alarmBackend.cancelAlarm(reminder.id)
                    reminderDao.deleteById(reminder.id)
                    onReminderInvalidated(reminder)
                    invalidated.add(reminder)
                } else {
                    val updated = reminder.copy(
                        departureEpochSec = newDepEpochSec,
                        boardingDepartureEpochSec = newRideDep.epochSecond,
                        triggerEpochMs = newTriggerEpochMs,
                        isInexact = !canExact,
                    )
                    reminderDao.insert(updated)
                    alarmBackend.cancelAlarm(reminder.id)
                    alarmBackend.scheduleAlarm(updated, exact = canExact)
                    onReminderRescheduled(reminder, updated)
                    rescheduled.add(updated)
                }
            }
        }
        return RevalidationSummary(invalidated = invalidated, rescheduled = rescheduled)
    }
}
