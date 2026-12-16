package app.odhod

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.os.LocaleListCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OdhodUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUpEnglishAndWaitReady() {
        composeRule.runOnUiThread {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
        }
        waitForTimetableReady()
    }

    @After
    fun restoreSystemLocale() {
        composeRule.runOnUiThread {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        }
    }

    private fun waitForTimetableReady() {
        composeRule.waitUntil(timeoutMillis = 25_000L) {
            composeRule.onAllNodesWithText("Loading offline timetable…").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("From", substring = false).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun pickStation(fieldLabel: String, query: String, exactName: String) {
        composeRule.onNodeWithText(fieldLabel).performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Search stations", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Search stations", substring = true).performTextInput(query)
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText(exactName).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(exactName).performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun autocompleteWithDiacriticsAndSearchResultsDetailFlow() {
        // 1. Diacritics-insensitive autocomplete: "sentvid" finds "Ljubljana Šentvid"
        composeRule.onNodeWithText("From").performClick()
        composeRule.onNodeWithText("Search stations", substring = true).performTextInput("sentvid")
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Ljubljana Šentvid").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Ljubljana Šentvid").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Clear search").performClick()
        composeRule.onNodeWithText("Search stations", substring = true).performTextInput("kranj ap")
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Kranj AP").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Kranj AP").performClick()

        // 2. Pick destination & Tomorrow & Search
        pickStation("To", "ljubljana ap", "Ljubljana AP")
        composeRule.onNodeWithText("Tomorrow").performClick()
        composeRule.onNodeWithTag("search_submit_button").performClick()

        // 3. Verify Results screen displays route header and journeys (or click Earlier/Later if late at night)
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Kranj AP → Ljubljana AP").fetchSemanticsNodes().isNotEmpty()
        }
        // If current clock is late evening on Tomorrow (e.g. > 23:00), tap Earlier to guarantee trips in window
        if (composeRule.onAllNodesWithTag("journey_card").fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithText("Earlier").performClick()
            composeRule.waitUntil(timeoutMillis = 15_000L) {
                composeRule.onAllNodesWithTag("journey_card").fetchSemanticsNodes().isNotEmpty()
            }
        }
        composeRule.onAllNodesWithTag("journey_card").onFirst().performClick()

        // 4. Verify Trip Detail screen opens with Remind me & Share actions
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Trip details").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Remind me").assertIsDisplayed()
        composeRule.onNodeWithText("Share").assertIsDisplayed()
    }

    @Test
    fun swapButtonSwapsDepartureAndDestination() {
        pickStation("From", "kranj ap", "Kranj AP")
        pickStation("To", "ljubljana ap", "Ljubljana AP")

        composeRule.onNodeWithContentDescription("Swap departure and destination").performClick()
        composeRule.waitForIdle()

        // After swap, both stations remain displayed and searching navigates to Ljubljana AP -> Kranj AP
        composeRule.onNodeWithTag("search_submit_button").performClick()
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Ljubljana AP → Kranj AP").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Ljubljana AP → Kranj AP").assertIsDisplayed()
    }

    @Test
    fun favouritesAddAndRemovePersistsOnHome() {
        // Ensure clean starting state even if emulator already had saved favourites from manual testing
        var guard = 0
        while (composeRule.onAllNodesWithText("Favourites").fetchSemanticsNodes().isNotEmpty() && guard++ < 10) {
            composeRule.onAllNodesWithContentDescription("Remove").onFirst().performClick()
            composeRule.waitForIdle()
        }

        pickStation("From", "kranj ap", "Kranj AP")
        pickStation("To", "ljubljana ap", "Ljubljana AP")
        composeRule.onNodeWithText("Tomorrow").performClick()
        composeRule.onNodeWithTag("search_submit_button").performClick()

        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Kranj AP → Ljubljana AP").fetchSemanticsNodes().isNotEmpty()
        }

        // Star the route
        composeRule.onNodeWithContentDescription("Toggle favourite route").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // Home screen shows Favourites section with our route
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Favourites").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Favourites").assertIsDisplayed()
        composeRule.onAllNodesWithText("Kranj AP → Ljubljana AP").onFirst().assertIsDisplayed()

        // Remove favourite (first Remove icon belongs to Favourites card above Recent searches)
        composeRule.onAllNodesWithContentDescription("Remove").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Favourites").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun languageSwitchChangesUiToSlovenianAndBack() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            composeRule.onAllNodesWithText("Slovenščina").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Slovenščina").performClick()
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Nastavitve").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Nastavitve").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("V bližini").assertIsDisplayed()

        // Ensure we are on Settings tab, then switch back to English
        if (composeRule.onAllNodesWithText("English").fetchSemanticsNodes().isEmpty()) {
            composeRule.onAllNodesWithText("Nastavitve").onFirst().performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithText("English").fetchSemanticsNodes().isNotEmpty()
            }
        }
        composeRule.onNodeWithText("English").performClick()
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Settings").onFirst().assertIsDisplayed()
    }
}
