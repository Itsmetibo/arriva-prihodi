package app.odhod.oem

import android.location.Location
import app.odhod.location.OdhodLocationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OemCompatibilityTest {

    @Test
    fun detectsRealmeAndChinesePhoneFamiliesAccurately() {
        assertEquals(OemFamily.REALME_OPPO_ONEPLUS, OemCompatibility.detectOemFamily("realme", "realme"))
        assertEquals(OemFamily.REALME_OPPO_ONEPLUS, OemCompatibility.detectOemFamily("OPPO", "OPPO"))
        assertEquals(OemFamily.REALME_OPPO_ONEPLUS, OemCompatibility.detectOemFamily("OnePlus", "OnePlus"))
        assertEquals(OemFamily.XIAOMI_HYPEROS, OemCompatibility.detectOemFamily("Xiaomi", "Redmi"))
        assertEquals(OemFamily.XIAOMI_HYPEROS, OemCompatibility.detectOemFamily("Xiaomi", "POCO"))
        assertEquals(OemFamily.VIVO_IQOO, OemCompatibility.detectOemFamily("vivo", "iQOO"))
        assertEquals(OemFamily.HUAWEI_HONOR, OemCompatibility.detectOemFamily("HUAWEI", "HUAWEI"))
        assertEquals(OemFamily.HUAWEI_HONOR, OemCompatibility.detectOemFamily("HONOR", "HONOR"))
        assertEquals(OemFamily.SAMSUNG, OemCompatibility.detectOemFamily("samsung", "samsung"))
        assertEquals(OemFamily.GENERIC, OemCompatibility.detectOemFamily("Google", "google"))
        assertEquals(OemFamily.GENERIC, OemCompatibility.detectOemFamily("motorola", "motorola"))
    }

    @Test
    fun everyChineseOemFamilyHasAutoStartCandidates() {
        listOf(
            OemFamily.REALME_OPPO_ONEPLUS,
            OemFamily.XIAOMI_HYPEROS,
            OemFamily.VIVO_IQOO,
            OemFamily.HUAWEI_HONOR,
            OemFamily.SAMSUNG,
        ).forEach { family ->
            assertTrue("$family should be flagged aggressive", OemCompatibility.isAggressiveBackgroundOem(family))
            assertTrue("$family should have auto-start intents", OemCompatibility.autoStartComponentsFor(family).isNotEmpty())
        }
        assertFalse(OemCompatibility.isAggressiveBackgroundOem(OemFamily.GENERIC))
        assertTrue(OemCompatibility.autoStartComponentsFor(OemFamily.GENERIC).isEmpty())
    }

    @Test
    fun locationFixSelectorPrefersHigherAccuracyWithinSameMinuteAndFresherFixesOtherwise() {
        val baseTime = 1_766_000_000_000L
        val coarseNetwork = Location("network").apply {
            latitude = 46.2389; longitude = 14.3556; accuracy = 250f; time = baseTime
        }
        val fineGps = Location("gps").apply {
            latitude = 46.2390; longitude = 14.3555; accuracy = 15f; time = baseTime - 5_000L
        }
        val muchNewerNetwork = Location("network").apply {
            latitude = 46.0581; longitude = 14.5105; accuracy = 200f; time = baseTime + 120_000L
        }

        assertTrue(OdhodLocationProvider.isBetterFix(fineGps, coarseNetwork))
        assertFalse(OdhodLocationProvider.isBetterFix(coarseNetwork, fineGps))
        assertTrue(OdhodLocationProvider.isBetterFix(muchNewerNetwork, fineGps))
    }
}
