package app.odhod.data.appupdate

import app.odhod.BuildConfig
import app.odhod.data.settings.UpdateStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Clock

data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        return patch.compareTo(other.patch)
    }

    companion object {
        private val PATTERN = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)$")

        fun parse(raw: String): SemVer? {
            val cleaned = raw.trim().removePrefix("app-v").removePrefix("v")
            val match = PATTERN.matchEntire(cleaned) ?: return null
            return SemVer(
                major = match.groupValues[1].toInt(),
                minor = match.groupValues[2].toInt(),
                patch = match.groupValues[3].toInt(),
            )
        }
    }
}

@Serializable
internal data class GitHubReleaseAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
)

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GitHubReleaseAssetDto> = emptyList(),
)

data class AvailableAppUpdate(
    val tagName: String,
    val versionName: String,
    val downloadUrl: String,
)

/**
 * Checks `GET /repos/<owner>/arriva-prihodi/releases` weekly, filtering out drafts, prereleases
 * (such as `data-latest`), and non-`app-v*` tags, comparing versions semantically.
 * Never auto-installs; surfaces a dismissible link to the APK / release page.
 */
class AppUpdateChecker(
    private val okHttpClient: OkHttpClient,
    private val stateStore: UpdateStateStore,
    private val releasesUrl: String = BuildConfig.GITHUB_RELEASES_URL,
    private val installedVersionName: String = BuildConfig.VERSION_NAME,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkIfDue(intervalMs: Long = 7L * 24L * 60L * 60L * 1000L): AvailableAppUpdate? {
        val last = stateStore.getLastAppUpdateCheckEpochMs()
        if (clock.millis() - last < intervalMs) return null
        return checkNow()
    }

    suspend fun checkNow(): AvailableAppUpdate? = withContext(Dispatchers.IO) {
        val installed = SemVer.parse(installedVersionName) ?: return@withContext null
        val body = try {
            val req = Request.Builder()
                .url(releasesUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ArrivaPrihodi/$installedVersionName")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                resp.body.string()
            }
        } catch (_: Throwable) {
            return@withContext null
        }

        val releases = runCatching { json.decodeFromString<List<GitHubReleaseDto>>(body) }.getOrNull()
            ?: return@withContext null

        val best = findNewestUpdate(releases, installed)
        stateStore.setLastAppUpdateCheckEpochMs(clock.millis())
        if (best != null) {
            stateStore.setAvailableAppRelease(best.tagName, best.downloadUrl)
        } else {
            stateStore.setAvailableAppRelease(null, null)
        }
        best
    }

    companion object {
        internal fun findNewestUpdate(
            releases: List<GitHubReleaseDto>,
            installedVersion: SemVer,
        ): AvailableAppUpdate? {
            var bestVer: SemVer? = null
            var bestDto: GitHubReleaseDto? = null
            for (r in releases) {
                if (r.draft || r.prerelease) continue
                if (!r.tagName.startsWith("app-v")) continue
                val parsed = SemVer.parse(r.tagName) ?: continue
                if (parsed > installedVersion && (bestVer == null || parsed > bestVer)) {
                    bestVer = parsed
                    bestDto = r
                }
            }
            val dto = bestDto ?: return null
            val apkUrl = dto.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }?.browserDownloadUrl
            val url = apkUrl ?: dto.htmlUrl
            if (url.isBlank()) return null
            return AvailableAppUpdate(
                tagName = dto.tagName,
                versionName = dto.tagName.removePrefix("app-v"),
                downloadUrl = url,
            )
        }
    }
}
