package app.odhod.config

import android.content.Context
import app.odhod.BuildConfig
import java.io.File

/**
 * Debug-only manifest URL provider for Emulator Check 8.
 *
 * Reads `<filesDir>/debug_manifest_url.txt` if present (writable via
 * `adb shell run-as app.odhod`), otherwise falls back to [BuildConfig.DATA_MANIFEST_URL].
 * Completely absent from release builds.
 */
class VariantManifestUrlProvider(private val context: Context) : ManifestUrlProvider {
    override fun getManifestUrl(): String {
        val overrideFile = File(context.filesDir, "debug_manifest_url.txt")
        if (overrideFile.isFile) {
            val url = runCatching { overrideFile.readText().trim() }.getOrNull()
            if (!url.isNullOrBlank()) return url
        }
        return BuildConfig.DATA_MANIFEST_URL
    }
}
