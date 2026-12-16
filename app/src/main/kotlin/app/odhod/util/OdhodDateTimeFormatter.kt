package app.odhod.util

import app.odhod.core.model.LjubljanaTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Formats all transit dates and 24-hour times strictly in `Europe/Ljubljana`,
 * regardless of the Android device's timezone setting.
 */
object OdhodDateTimeFormatter {
    private val TIME_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    fun formatTime24h(instant: Instant): String =
        LjubljanaTime.toLjubljanaZonedDateTime(instant).format(TIME_24H)

    fun formatTime24h(time: LocalTime): String = time.format(TIME_24H)

    /**
     * Locale-appropriate short date:
     * - Slovenian: `"čet, 17. 12."`
     * - English:   `"Thu, 17 Dec"`
     */
    fun formatShortDate(date: LocalDate, locale: Locale): String {
        return if (locale.language.equals("sl", ignoreCase = true)) {
            val sl = Locale.forLanguageTag("sl-SI")
            val dayShort = date.format(DateTimeFormatter.ofPattern("EEE", sl)).trimEnd('.')
            "$dayShort, ${date.dayOfMonth}. ${date.monthValue}."
        } else {
            date.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH))
        }
    }

    /**
     * Full date for freshness & validity display:
     * - Slovenian: `"16. 12. 2026"`
     * - English:   `"16 Dec 2026"`
     */
    fun formatFullDate(date: LocalDate, locale: Locale): String {
        return if (locale.language.equals("sl", ignoreCase = true)) {
            "${date.dayOfMonth}. ${date.monthValue}. ${date.year}"
        } else {
            date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
        }
    }

    fun formatFullDateFromUtcIso(builtAtUtcIso: String, locale: Locale): String {
        val date = runCatching {
            LjubljanaTime.localDateOf(Instant.parse(builtAtUtcIso))
        }.getOrElse {
            LjubljanaTime.today()
        }
        return formatFullDate(date, locale)
    }
}
