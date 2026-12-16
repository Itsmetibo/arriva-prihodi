package app.odhod.config

import android.content.Context

object MapConfig {
    /** Single configuration constant for the keyless OpenFreeMap Liberty vector style. */
    const val STYLE_URL: String = "https://tiles.openfreemap.org/styles/liberty"
}

object ExternalLinks {
    /** Opened only via explicit ACTION_VIEW intent from the About screen (never fetched). */
    const val ARRIVA_TICKET_PRICES_URL: String = "https://arriva.si"
}

interface ManifestUrlProvider {
    fun getManifestUrl(): String
}

interface PostSwapHooks {
    suspend fun onTimetableSwapped()
}

class NoOpPostSwapHooks : PostSwapHooks {
    override suspend fun onTimetableSwapped() = Unit
}
