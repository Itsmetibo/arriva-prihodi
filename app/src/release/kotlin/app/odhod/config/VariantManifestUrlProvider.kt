package app.odhod.config

import android.content.Context
import app.odhod.BuildConfig

/**
 * Release manifest URL provider: always uses the single compiled [BuildConfig.DATA_MANIFEST_URL].
 */
class VariantManifestUrlProvider(@Suppress("UNUSED_PARAMETER") context: Context) : ManifestUrlProvider {
    override fun getManifestUrl(): String = BuildConfig.DATA_MANIFEST_URL
}
