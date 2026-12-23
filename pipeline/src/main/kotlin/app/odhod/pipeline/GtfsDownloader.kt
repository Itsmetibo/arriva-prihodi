package app.odhod.pipeline

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.Properties
import java.util.zip.ZipFile

data class DownloadedGtfs(
    val zipPath: Path,
    val sha256: String,
    val fromCache304: Boolean,
)

/**
 * Downloads the official DUJPP GTFS zip respecting `ETag` and `Last-Modified`,
 * with 3 retries and exponential backoff.
 */
class GtfsDownloader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(30))
        .readTimeout(Duration.ofSeconds(120))
        .callTimeout(Duration.ofMinutes(5))
        .followRedirects(true)
        .build(),
    private val maxAttempts: Int = 3,
    private val initialBackoffMs: Long = 2_000L,
    private val sleepFn: (Long) -> Unit = { Thread.sleep(it) },
) {
    fun download(url: String, cacheDir: Path): DownloadedGtfs {
        Files.createDirectories(cacheDir)
        val zipPath = cacheDir.resolve("dujpp-ijpp.zip")
        val metaPath = cacheDir.resolve("dujpp-ijpp.zip.meta")
        val meta = loadMeta(metaPath)

        var lastError: Throwable? = null
        var backoffMs = initialBackoffMs

        for (attempt in 1..maxAttempts) {
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", "ArrivaPrihodiPipeline/1.0 (+https://github.com/Itsmetibo/arriva-prihodi)")

                if (Files.isRegularFile(zipPath)) {
                    meta.getProperty("etag")?.takeIf { it.isNotBlank() }?.let {
                        reqBuilder.header("If-None-Match", it)
                    }
                    meta.getProperty("lastModified")?.takeIf { it.isNotBlank() }?.let {
                        reqBuilder.header("If-Modified-Since", it)
                    }
                }

                client.newCall(reqBuilder.build()).execute().use { response ->
                    when {
                        response.code == 304 && Files.isRegularFile(zipPath) -> {
                            return DownloadedGtfs(
                                zipPath = zipPath,
                                sha256 = sha256File(zipPath),
                                fromCache304 = true,
                            )
                        }
                        response.isSuccessful -> {
                            val body = response.body
                            val expectedLength = body.contentLength()
                            val tmpPath = cacheDir.resolve("dujpp-ijpp.zip.tmp")
                            val digest = MessageDigest.getInstance("SHA-256")
                            var totalBytes = 0L
                            try {
                                body.byteStream().use { input ->
                                    Files.newOutputStream(tmpPath).use { output ->
                                        val buf = ByteArray(64 * 1024)
                                        while (true) {
                                            val n = input.read(buf)
                                            if (n <= 0) break
                                            digest.update(buf, 0, n)
                                            output.write(buf, 0, n)
                                            totalBytes += n
                                        }
                                    }
                                }
                                if (expectedLength >= 0L && totalBytes != expectedLength) {
                                    throw IOException(
                                        "Truncated download from $url: expected $expectedLength bytes, got $totalBytes"
                                    )
                                }
                                // Verify the zip central directory before accepting (retries if server truncated or served HTML/partial zip)
                                try {
                                    ZipFile(tmpPath.toFile()).use { zf ->
                                        if (zf.size() == 0) {
                                            throw IOException("Downloaded zip from $url contains 0 entries")
                                        }
                                    }
                                } catch (ze: IOException) {
                                    throw IOException(
                                        "Downloaded payload from $url ($totalBytes bytes) is not a valid zip: ${ze.message}",
                                        ze,
                                    )
                                }
                                Files.move(tmpPath, zipPath, StandardCopyOption.REPLACE_EXISTING)
                            } catch (e: Throwable) {
                                Files.deleteIfExists(tmpPath)
                                throw e
                            }

                            val newMeta = Properties()
                            response.header("ETag")?.let { newMeta.setProperty("etag", it) }
                            response.header("Last-Modified")?.let { newMeta.setProperty("lastModified", it) }
                            saveMeta(metaPath, newMeta)

                            return DownloadedGtfs(
                                zipPath = zipPath,
                                sha256 = digest.digest().toHexLower(),
                                fromCache304 = false,
                            )
                        }
                        response.code == 429 || response.code in 500..599 -> {
                            throw IOException("Transient HTTP ${response.code} from $url")
                        }
                        else -> {
                            throw PipelineGateException("HTTP ${response.code} downloading GTFS from $url")
                        }
                    }
                }
            } catch (e: PipelineGateException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                if (attempt < maxAttempts) {
                    System.err.println(
                        "[pipeline] Download attempt $attempt/$maxAttempts failed (${e.message}); retrying in ${backoffMs}ms..."
                    )
                    sleepFn(backoffMs)
                    backoffMs *= 3
                }
            }
        }

        throw PipelineGateException(
            "Failed to download GTFS from $url after $maxAttempts attempts: ${lastError?.message}",
            lastError,
        )
    }

    private fun loadMeta(metaPath: Path): Properties {
        val props = Properties()
        if (Files.isRegularFile(metaPath)) {
            Files.newInputStream(metaPath).use { props.load(it) }
        }
        return props
    }

    private fun saveMeta(metaPath: Path, props: Properties) {
        Files.newOutputStream(metaPath).use { props.store(it, "DUJPP GTFS HTTP cache metadata") }
    }
}

internal fun sha256File(path: Path): String {
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(path).use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().toHexLower()
}

internal fun ByteArray.toHexLower(): String {
    val chars = CharArray(size * 2)
    val digits = "0123456789abcdef"
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        chars[i * 2] = digits[v ushr 4]
        chars[i * 2 + 1] = digits[v and 0x0F]
    }
    return String(chars)
}
