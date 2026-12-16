package app.odhod.reminders

import app.odhod.data.user.DepartureReminderDao
import app.odhod.data.user.DepartureReminderEntity
import java.time.Clock
import java.time.LocalDate

/**
 * Re-checks all active departure reminders after a timetable DB swap.
 * If a reminder's `(tripId, serviceDate)` no longer exists in the new timetable,
 * cancels its alarm, removes it from Room, and notifies the user.
 */
class ReminderRevalidator(
    private val reminderDao: DepartureReminderDao,
    private val alarmBackend: AlarmBackend,
    private val isTripActive: (tripId: String, serviceDate: LocalDate) -> Boolean,
    private val onReminderInvalidated: (DepartureReminderEntity) -> Unit,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun revalidate(): List<DepartureReminderEntity> {
        val nowMs = clock.millis()
        val invalidated = ArrayList<DepartureReminderEntity>()
        for (reminder in reminderDao.getAll()) {
            if (reminder.departureEpochSec * 1000L <= nowMs) {
                reminderDao.deleteById(reminder.id)
                continue
            }
            val serviceDate = runCatching { LocalDate.parse(reminder.serviceDateIso) }.getOrNull()
            val stillValid = serviceDate != null && isTripActive(reminder.tripId, serviceDate)
            if (!stillValid) {
                alarmBackend.cancelAlarm(reminder.id)
                reminderDao.deleteById(reminder.id)
                onReminderInvalidated(reminder)
                invalidated.add(reminder)
            }
        }
        return invalidated
    }
}
