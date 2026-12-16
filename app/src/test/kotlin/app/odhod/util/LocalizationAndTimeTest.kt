package app.odhod.util

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import app.odhod.R
import app.odhod.core.model.LjubljanaTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LocalizationAndTimeTest {
    private fun slContext(): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(Locale.forLanguageTag("sl"))
        return base.createConfigurationContext(cfg)
    }

    @Test
    fun slovenianPluralsMatchOneTwoFewOtherRules() {
        val res = slContext().resources

        assertEquals("1 prestop", res.getQuantityString(R.plurals.transfers_count, 1, 1))
        assertEquals("2 prestopa", res.getQuantityString(R.plurals.transfers_count, 2, 2))
        assertEquals("3 prestopi", res.getQuantityString(R.plurals.transfers_count, 3, 3))
        assertEquals("4 prestopi", res.getQuantityString(R.plurals.transfers_count, 4, 4))
        assertEquals("5 prestopov", res.getQuantityString(R.plurals.transfers_count, 5, 5))
        assertEquals("101 prestop", res.getQuantityString(R.plurals.transfers_count, 101, 101))
        assertEquals("102 prestopa", res.getQuantityString(R.plurals.transfers_count, 102, 102))
        assertEquals("103 prestopi", res.getQuantityString(R.plurals.transfers_count, 103, 103))
        assertEquals("105 prestopov", res.getQuantityString(R.plurals.transfers_count, 105, 105))

        assertEquals("1 minuta", res.getQuantityString(R.plurals.minutes_count, 1, 1))
        assertEquals("2 minuti", res.getQuantityString(R.plurals.minutes_count, 2, 2))
        assertEquals("3 minute", res.getQuantityString(R.plurals.minutes_count, 3, 3))
        assertEquals("5 minut", res.getQuantityString(R.plurals.minutes_count, 5, 5))

        assertEquals("1 postajališče", res.getQuantityString(R.plurals.stops_count, 1, 1))
        assertEquals("2 postajališči", res.getQuantityString(R.plurals.stops_count, 2, 2))
        assertEquals("3 postajališča", res.getQuantityString(R.plurals.stops_count, 3, 3))
        assertEquals("5 postajališč", res.getQuantityString(R.plurals.stops_count, 5, 5))

        assertEquals("Vozni red je star 101 dan.", res.getQuantityString(R.plurals.freshness_stale_7d, 101, 101))
        assertEquals("Vozni red je star 102 dneva.", res.getQuantityString(R.plurals.freshness_stale_7d, 102, 102))
        assertEquals("Vozni red je star 103 dni.", res.getQuantityString(R.plurals.freshness_stale_7d, 103, 103))
        assertEquals("Vozni red je star 105 dni.", res.getQuantityString(R.plurals.freshness_stale_7d, 105, 105))

        assertEquals("1 minuta pred odhodom", res.getQuantityString(R.plurals.reminder_minutes_before, 1, 1))
        assertEquals("2 minuti pred odhodom", res.getQuantityString(R.plurals.reminder_minutes_before, 2, 2))
        assertEquals("3 minute pred odhodom", res.getQuantityString(R.plurals.reminder_minutes_before, 3, 3))
        assertEquals("5 minut pred odhodom", res.getQuantityString(R.plurals.reminder_minutes_before, 5, 5))
    }

    @Test
    fun dateTimeFormattingUsesEuropeLjubljanaRegardlessOfDeviceTimezone() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val instant = LjubljanaTime.gtfsTimeToInstant(LocalDate.of(2026, 12, 17), 4 * 3600 + 25 * 60)
            assertEquals("04:25", OdhodDateTimeFormatter.formatTime24h(instant))

            val thu = LocalDate.of(2026, 12, 17)
            assertEquals("Thu, 17 Dec", OdhodDateTimeFormatter.formatShortDate(thu, Locale.ENGLISH))
            val slShort = OdhodDateTimeFormatter.formatShortDate(thu, Locale.forLanguageTag("sl"))
            assertTrue("Expected Slovenian Thu short date ending in '17. 12.', got '$slShort'", slShort.endsWith(", 17. 12."))
            assertEquals("16. 12. 2026", OdhodDateTimeFormatter.formatFullDate(LocalDate.of(2026, 12, 16), Locale.forLanguageTag("sl")))
            assertEquals("16 Dec 2026", OdhodDateTimeFormatter.formatFullDate(LocalDate.of(2026, 12, 16), Locale.ENGLISH))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun englishAndSlovenianStringsHaveExactKeyParity() {
        val enFile = File("src/main/res/values/strings.xml")
        val slFile = File("src/main/res/values-sl/strings.xml")
        assertTrue(enFile.isFile)
        assertTrue(slFile.isFile)

        fun extractKeys(file: File, tag: String): Set<String> {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName(tag)
            val out = LinkedHashSet<String>()
            for (i in 0 until nodes.length) {
                val name = nodes.item(i).attributes?.getNamedItem("name")?.nodeValue
                if (name != null) out.add(name)
            }
            return out
        }

        assertEquals(extractKeys(enFile, "string"), extractKeys(slFile, "string"))
        assertEquals(extractKeys(enFile, "plurals"), extractKeys(slFile, "plurals"))
    }
}
