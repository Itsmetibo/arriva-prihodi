package app.odhod.reminders

import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.RouteInfo
import app.odhod.data.user.DepartureReminderDao
import app.odhod.data.user.DepartureReminderEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ReminderSchedulerAndRevalidatorTest {

    private class FakeReminderDao : DepartureReminderDao {
        private var nextId = 1L
        private val items = LinkedHashMap<Long, DepartureReminderEntity>()
        private val flow = MutableStateFlow<List<DepartureReminderEntity>>(emptyList())

        override fun observeAll(): Flow<List<DepartureReminderEntity>> = flow
        override suspend fun getAll(): List<DepartureReminderEntity> = items.values.sortedBy { it.triggerEpochMs }
        override suspend fun getById(id: Long): DepartureReminderEntity? = items[id]
        override suspend fun insert(entity: DepartureReminderEntity): Long {
            val id = if (entity.id == 0L) nextId++ else entity.id
            items[id] = entity.copy(id = id)
            flow.value = items.values.sortedBy { it.triggerEpochMs }
            return id
        }
        override suspend fun deleteById(id: Long) {
            items.remove(id)
            flow.value = items.values.sortedBy { it.triggerEpochMs }
        }
    }

    private class FakeAlarmBackend(var exactAllowed: Boolean) : AlarmBackend {
        val scheduled = mutableListOf<Pair<Long, Boolean>>() // id to exact
        val cancelled = mutableListOf<Long>()

        override fun canScheduleExactAlarms(): Boolean = exactAllowed
        override fun scheduleAlarm(reminder: DepartureReminderEntity, exact: Boolean) {
            scheduled.add(reminder.id to exact)
        }
        override fun cancelAlarm(reminderId: Long) {
            cancelled.add(reminderId)
        }
    }

    private val baseNow = Instant.parse("2026-12-17T06:00:00Z")
    private val fixedClock = Clock.fixed(baseNow, ZoneOffset.UTC)

    private fun sampleJourney(depInstant: Instant, tripId: String = "493775"): Journey {
        val arrInstant = depInstant.plusSeconds(39 * 60L)
        return Journey(
            legs = listOf(
                JourneyLeg.Ride(
                    route = RouteInfo("r1", "A6330", "Kranj - Ljubljana", null, null, null),
                    tripId = tripId,
                    serviceDate = LocalDate.of(2026, 12, 17),
                    lastStationName = "Ljubljana AP",
                    fromStopId = "s1",
                    fromStationId = 1,
                    fromStationName = "Kranj AP",
                    toStopId = "s2",
                    toStationId = 2,
                    toStationName = "Ljubljana AP",
                    departure = depInstant,
                    arrival = arrInstant,
                    intermediateStops = emptyList(),
                ),
            ),
        )
    }

    @Test
    fun scheduleExactWhenAllowedPersistsAndUsesExactAlarm() = runTest {
        val dao = FakeReminderDao()
        val backend = FakeAlarmBackend(exactAllowed = true)
        val scheduler = ReminderScheduler(dao, backend, fixedClock)

        val dep = baseNow.plusSeconds(20 * 60L)
        val res = scheduler.schedule(sampleJourney(dep), "Kranj AP", "Ljubljana AP", leadMinutes = 10, allowInexactFallback = false)

        assertTrue(res is ScheduleReminderResult.Scheduled)
        val saved = (res as ScheduleReminderResult.Scheduled).entity
        assertFalse(saved.isInexact)
        assertEquals(baseNow.plusSeconds(10 * 60L).toEpochMilli(), saved.triggerEpochMs)
        assertEquals(listOf(saved.id to true), backend.scheduled)
        assertEquals(1, dao.getAll().size)
    }

    @Test
    fun exactDeniedWithoutFallbackPromptsUserWithoutScheduling() = runTest {
        val dao = FakeReminderDao()
        val backend = FakeAlarmBackend(exactAllowed = false)
        val scheduler = ReminderScheduler(dao, backend, fixedClock)

        val dep = baseNow.plusSeconds(20 * 60L)
        val res = scheduler.schedule(sampleJourney(dep), "Kranj AP", "Ljubljana AP", leadMinutes = 10, allowInexactFallback = false)

        assertTrue(res is ScheduleReminderResult.ExactAlarmPermissionNeeded)
        assertTrue(backend.scheduled.isEmpty())
        assertTrue(dao.getAll().isEmpty())
    }

    @Test
    fun exactDeniedWithFallbackSchedulesInexactAndMarksEntity() = runTest {
        val dao = FakeReminderDao()
        val backend = FakeAlarmBackend(exactAllowed = false)
        val scheduler = ReminderScheduler(dao, backend, fixedClock)

        val dep = baseNow.plusSeconds(20 * 60L)
        val res = scheduler.schedule(sampleJourney(dep), "Kranj AP", "Ljubljana AP", leadMinutes = 15, allowInexactFallback = true)

        assertTrue(res is ScheduleReminderResult.Scheduled)
        val saved = (res as ScheduleReminderResult.Scheduled).entity
        assertTrue(saved.isInexact)
        assertEquals(listOf(saved.id to false), backend.scheduled)
        assertEquals(1, dao.getAll().size)
    }

    @Test
    fun leadTimeInPastIsRejected() = runTest {
        val dao = FakeReminderDao()
        val backend = FakeAlarmBackend(exactAllowed = true)
        val scheduler = ReminderScheduler(dao, backend, fixedClock)

        val dep = baseNow.plusSeconds(3 * 60L)
        val res = scheduler.schedule(sampleJourney(dep), "Kranj AP", "Ljubljana AP", leadMinutes = 5, allowInexactFallback = true)

        assertEquals(ScheduleReminderResult.InPast, res)
        assertTrue(dao.getAll().isEmpty())
    }

    @Test
    fun rescheduleAllFutureDropsExpiredAndReschedulesActive() = runTest {
        val dao = FakeReminderDao()
        val backend = FakeAlarmBackend(exactAllowed = true)
        val scheduler = ReminderScheduler(dao, backend, fixedClock)

        val pastId = dao.insert(
            DepartureReminderEntity(
                tripId = "old",
                serviceDateIso = "2026-12-17",
                routeShortName = "A6330",
                fromStationName = "Kranj AP",
                toStationName = "Ljubljana AP",
                departureEpochSec = baseNow.minusSeconds(60).epochSecond,
                triggerEpochMs = baseNow.minusSeconds(600).toEpochMilli(),
                leadMinutes = 10,
                isInexact = false,
            ),
        )
        val futureId = dao.insert(
            DepartureReminderEntity(
                tripId = "future",
                serviceDateIso = "2026-12-17",
                routeShortName = "A6325",
                fromStationName = "Kranj AP",
                toStationName = "Ljubljana AP",
                departureEpochSec = baseNow.plusSeconds(3600).epochSecond,
                triggerEpochMs = baseNow.plusSeconds(3000).toEpochMilli(),
                leadMinutes = 10,
                isInexact = true, // N5: previously inexact; exact permission is now granted!
            ),
        )

        scheduler.rescheduleAllFuture()

        val remaining = dao.getAll()
        assertEquals(listOf(futureId), remaining.map { it.id })
        assertFalse("N5: stale isInexact flag should be cleared after exact grant", remaining.single().isInexact)
        assertEquals(listOf(futureId to true), backend.scheduled)
        assertEquals(null, dao.getById(pastId))
    }

    @Test
    fun revalidatorCancelsAndNotifiesWhenTripRemovedAfterTimetableSwap() = runTest {
        val dao = FakeReminderDao()
        val backend = FakeAlarmBackend(exactAllowed = true)

        val keptDep = baseNow.plusSeconds(3600)
        val keptId = dao.insert(
            DepartureReminderEntity(
                tripId = "trip_kept",
                serviceDateIso = "2026-12-17",
                routeShortName = "A6330",
                fromStationName = "Kranj AP",
                toStationName = "Ljubljana AP",
                departureEpochSec = keptDep.epochSecond,
                triggerEpochMs = baseNow.plusSeconds(3000).toEpochMilli(),
                leadMinutes = 10,
                isInexact = false,
                boardingStopId = "s1",
                boardingDepartureEpochSec = keptDep.epochSecond,
            ),
        )
        val removedDep = baseNow.plusSeconds(7200)
        val removedId = dao.insert(
            DepartureReminderEntity(
                tripId = "trip_removed",
                serviceDateIso = "2026-12-17",
                routeShortName = "A2527",
                fromStationName = "Ljubljana AP",
                toStationName = "Maribor AP",
                departureEpochSec = removedDep.epochSecond,
                triggerEpochMs = baseNow.plusSeconds(6600).toEpochMilli(),
                leadMinutes = 10,
                isInexact = false,
                boardingStopId = "s2",
                boardingDepartureEpochSec = removedDep.epochSecond,
            ),
        )

        val notified = mutableListOf<String>()
        val revalidator = ReminderRevalidator(
            reminderDao = dao,
            alarmBackend = backend,
            resolveTripDeparture = { tripId, date, stopId ->
                if (tripId == "trip_kept" && date == LocalDate.of(2026, 12, 17) && stopId == "s1") keptDep else null
            },
            onReminderInvalidated = { notified.add(it.tripId) },
            clock = fixedClock,
        )

        val summary = revalidator.revalidate()

        assertEquals(listOf("trip_removed"), summary.invalidated.map { it.tripId })
        assertTrue(summary.rescheduled.isEmpty())
        assertEquals(listOf("trip_removed"), notified)
        assertEquals(listOf(removedId), backend.cancelled)
        assertEquals(listOf(keptId), dao.getAll().map { it.id })
    }

    @Test
    fun revalidatorReschedulesAndNotifiesWhenTripDepartureTimeMoves() = runTest {
        val dao = FakeReminderDao()
        val backend = FakeAlarmBackend(exactAllowed = true)

        // Journey with a 5-minute origin walk: user leaves at +55m, boards first ride at +60m, lead 10m -> trigger +45m.
        val oldJourneyDep = baseNow.plusSeconds(55 * 60L)
        val oldBoardDep = baseNow.plusSeconds(60 * 60L)
        val movedBoardDep = baseNow.plusSeconds(75 * 60L) // moved 15 minutes later in new feed!

        val id = dao.insert(
            DepartureReminderEntity(
                tripId = "trip_moved",
                serviceDateIso = "2026-12-17",
                routeShortName = "A6330",
                fromStationName = "My location",
                toStationName = "Ljubljana AP",
                departureEpochSec = oldJourneyDep.epochSecond,
                triggerEpochMs = oldJourneyDep.minusSeconds(10 * 60L).toEpochMilli(),
                leadMinutes = 10,
                isInexact = true,
                boardingStopId = "1121246",
                boardingDepartureEpochSec = oldBoardDep.epochSecond,
            ),
        )

        val rescheduledPairs = mutableListOf<Pair<Long, Long>>()
        val revalidator = ReminderRevalidator(
            reminderDao = dao,
            alarmBackend = backend,
            resolveTripDeparture = { tripId, _, stopId ->
                if (tripId == "trip_moved" && stopId == "1121246") movedBoardDep else null
            },
            onReminderInvalidated = { error("Should not invalidate moved future trip") },
            onReminderRescheduled = { oldR, newR ->
                rescheduledPairs.add(oldR.departureEpochSec to newR.departureEpochSec)
            },
            clock = fixedClock,
        )

        val summary = revalidator.revalidate()

        assertTrue(summary.invalidated.isEmpty())
        assertEquals(1, summary.rescheduled.size)
        val updated = dao.getById(id)!!
        val expectedNewJourneyDep = oldJourneyDep.plusSeconds(15 * 60L)
        assertEquals(expectedNewJourneyDep.epochSecond, updated.departureEpochSec)
        assertEquals(movedBoardDep.epochSecond, updated.boardingDepartureEpochSec)
        assertEquals(expectedNewJourneyDep.minusSeconds(10 * 60L).toEpochMilli(), updated.triggerEpochMs)
        assertFalse(updated.isInexact)
        assertEquals(listOf(id), backend.cancelled)
        assertEquals(listOf(id to true), backend.scheduled)
        assertEquals(listOf(oldJourneyDep.epochSecond to expectedNewJourneyDep.epochSecond), rescheduledPairs)
    }
}
