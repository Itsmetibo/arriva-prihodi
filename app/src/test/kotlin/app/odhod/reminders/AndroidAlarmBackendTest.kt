package app.odhod.reminders

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.odhod.data.user.DepartureReminderEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AndroidAlarmBackendTest {
    private val now = Instant.parse("2026-12-17T06:00:00Z")
    private val fixedClock = Clock.fixed(now, ZoneOffset.UTC)

    private fun sampleReminder(id: Long, triggerOffsetMinutes: Long): DepartureReminderEntity {
        val triggerMs = now.plusSeconds(triggerOffsetMinutes * 60L).toEpochMilli()
        val depSec = now.plusSeconds((triggerOffsetMinutes + 10L) * 60L).epochSecond
        return DepartureReminderEntity(
            id = id,
            tripId = "493775",
            serviceDateIso = "2026-12-17",
            routeShortName = "A6330",
            fromStationName = "Kranj AP",
            toStationName = "Ljubljana AP",
            departureEpochSec = depSec,
            triggerEpochMs = triggerMs,
            leadMinutes = 10,
            isInexact = true,
            boardingStopId = "1121237",
            boardingDepartureEpochSec = depSec,
        )
    }

    @Test
    fun inexactAlarmUsesTenMinuteWindowEndingAtTriggerTime() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        val backend = AndroidAlarmBackend(context, fixedClock)

        val reminder = sampleReminder(id = 42L, triggerOffsetMinutes = 30L)
        backend.scheduleAlarm(reminder, exact = false)

        val scheduled = shadowAm.scheduledAlarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, scheduled.getType())
        assertEquals(
            reminder.triggerEpochMs - AndroidAlarmBackend.INEXACT_WINDOW_MS,
            scheduled.triggerAtMs,
        )
        assertEquals(AndroidAlarmBackend.INEXACT_WINDOW_MS, scheduled.windowLengthMs)
        assertFalse(scheduled.isAllowWhileIdle)
    }

    @Test
    fun inexactAlarmClampsWindowStartToNowWhenTriggerIsLessThanTenMinutesAway() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        val backend = AndroidAlarmBackend(context, fixedClock)

        val reminder = sampleReminder(id = 43L, triggerOffsetMinutes = 4L)
        backend.scheduleAlarm(reminder, exact = false)

        val scheduled = shadowAm.scheduledAlarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, scheduled.getType())
        assertEquals(now.toEpochMilli(), scheduled.triggerAtMs)
        assertEquals(AndroidAlarmBackend.INEXACT_WINDOW_MS, scheduled.windowLengthMs)
    }

    @Test
    fun exactAlarmUsesSetExactAndAllowWhileIdleAtExactTriggerTime() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val backend = AndroidAlarmBackend(context, fixedClock)

        val reminder = sampleReminder(id = 44L, triggerOffsetMinutes = 30L)
        backend.scheduleAlarm(reminder, exact = true)

        val scheduled = shadowAm.scheduledAlarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, scheduled.getType())
        assertEquals(reminder.triggerEpochMs, scheduled.triggerAtMs)
        assertTrue(scheduled.isAllowWhileIdle)
    }

    @Test
    fun requestCodeUsesReminderIdDirectlyWithoutShortWrap() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val backend = AndroidAlarmBackend(context, fixedClock)
        assertEquals(1, backend.requestCodeFor(1L))
        assertEquals(50_000, backend.requestCodeFor(50_000L))
    }
}
