package app.odhod.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Compact service-day bitset encoding (`feed_start..feed_end` inclusive).
 *
 * Bit layout (documented in `docs/DATA.md`):
 * - `dayIndex = ChronoUnit.DAYS.between(startDate, date)` (0-based; out of range -> inactive)
 * - `byteIndex = dayIndex ushr 3` (`dayIndex / 8`)
 * - `bitOffset = dayIndex and 7` (`dayIndex % 8`, LSB-first: mask `1 shl bitOffset`)
 */
object ServiceCalendarBitset {
    fun numDaysInclusive(startDate: LocalDate, endDate: LocalDate): Int {
        require(!endDate.isBefore(startDate)) {
            "endDate ($endDate) must not be before startDate ($startDate)"
        }
        return ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1
    }

    fun build(
        startDate: LocalDate,
        endDate: LocalDate,
        isActiveOn: (LocalDate) -> Boolean,
    ): ByteArray {
        val totalDays = numDaysInclusive(startDate, endDate)
        val bytes = ByteArray((totalDays + 7) ushr 3)
        var current = startDate
        for (dayIndex in 0 until totalDays) {
            if (isActiveOn(current)) {
                val byteIdx = dayIndex ushr 3
                val bit = 1 shl (dayIndex and 7)
                bytes[byteIdx] = (bytes[byteIdx].toInt() or bit).toByte()
            }
            current = current.plusDays(1)
        }
        return bytes
    }

    fun isActive(
        startEpochDay: Long,
        numDays: Int,
        bits: ByteArray,
        date: LocalDate,
    ): Boolean {
        val dayIndexLong = date.toEpochDay() - startEpochDay
        if (dayIndexLong < 0L || dayIndexLong >= numDays.toLong()) return false
        val dayIndex = dayIndexLong.toInt()
        val byteIdx = dayIndex ushr 3
        if (byteIdx >= bits.size) return false
        val mask = 1 shl (dayIndex and 7)
        return (bits[byteIdx].toInt() and mask) != 0
    }

    fun isActive(
        startDate: LocalDate,
        endDate: LocalDate,
        bits: ByteArray,
        date: LocalDate,
    ): Boolean = isActive(
        startEpochDay = startDate.toEpochDay(),
        numDays = numDaysInclusive(startDate, endDate),
        bits = bits,
        date = date,
    )
}
