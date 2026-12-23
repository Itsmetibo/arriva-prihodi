package app.odhod.data.appupdate

import app.odhod.data.settings.UpdateStateStore
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppUpdateCheckerTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun semVerComparesNumericallyNotLexicographically() {
        assertTrue(SemVer.parse("app-v1.10.0")!! > SemVer.parse("app-v1.9.0")!!)
        assertTrue(SemVer.parse("2.0.0")!! > SemVer.parse("1.99.9")!!)
        assertNull(SemVer.parse("data-latest"))
    }

    @Test
    fun listsReleases_ignoresPrereleasesAndDrafts_andSelectsHighestSemVerApk() = runTest {
        val body = """
            [
              {
                "tag_name": "data-latest",
                "draft": false,
                "prerelease": true,
                "html_url": "https://github.com/Itsmetibo/arriva-prihodi/releases/tag/data-latest",
                "assets": [{"name": "odhod.db.gz", "browser_download_url": "https://example.invalid/db.gz"}]
              },
              {
                "tag_name": "app-v9.0.0",
                "draft": true,
                "prerelease": false,
                "html_url": "https://example.invalid/draft",
                "assets": []
              },
              {
                "tag_name": "app-v1.9.0",
                "draft": false,
                "prerelease": false,
                "html_url": "https://example.invalid/1.9.0",
                "assets": [{"name": "ArrivaPrihodi-v1.9.0.apk", "browser_download_url": "https://example.invalid/ArrivaPrihodi-v1.9.0.apk"}]
              },
              {
                "tag_name": "app-v1.10.0",
                "draft": false,
                "prerelease": false,
                "html_url": "https://example.invalid/1.10.0",
                "assets": [{"name": "ArrivaPrihodi-v1.10.0.apk", "browser_download_url": "https://example.invalid/ArrivaPrihodi-v1.10.0.apk"}]
              }
            ]
        """.trimIndent()
        server.enqueue(MockResponse(body = body))

        var savedTag: String? = null
        var savedUrl: String? = null
        val store = object : UpdateStateStore {
            override suspend fun getLastTimetableCheckEpochMs() = 0L
            override suspend fun setLastTimetableCheckEpochMs(epochMs: Long) {}
            override suspend fun setSchemaTooNew(value: Boolean) {}
            override suspend fun getLastAppUpdateCheckEpochMs() = 0L
            override suspend fun setLastAppUpdateCheckEpochMs(epochMs: Long) {}
            override suspend fun setAvailableAppRelease(tag: String?, url: String?) {
                savedTag = tag
                savedUrl = url
            }
        }

        val checker = AppUpdateChecker(
            okHttpClient = OkHttpClient(),
            stateStore = store,
            releasesUrl = server.url("/repos/Itsmetibo/arriva-prihodi/releases").toString(),
            installedVersionName = "1.9.0",
        )

        val update = checker.checkNow()
        assertNotNull(update)
        assertEquals("app-v1.10.0", update!!.tagName)
        assertEquals("1.10.0", update.versionName)
        assertEquals("https://example.invalid/ArrivaPrihodi-v1.10.0.apk", update.downloadUrl)
        assertEquals("app-v1.10.0", savedTag)
        assertEquals("https://example.invalid/ArrivaPrihodi-v1.10.0.apk", savedUrl)
    }
}
