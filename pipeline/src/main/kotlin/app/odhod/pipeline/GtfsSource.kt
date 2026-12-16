package app.odhod.pipeline

import java.io.Closeable
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * Streaming read-only view over a GTFS dataset (either a `.zip` archive or a directory
 * of `.txt` files for diffable test fixtures).
 *
 * Notice: `shapes.txt` is intentionally never opened or decompressed.
 */
interface GtfsSource : Closeable {
    fun openOptional(fileName: String): InputStream?

    fun openRequired(fileName: String): InputStream =
        openOptional(fileName)
            ?: throw PipelineGateException("Required GTFS file '$fileName' is missing from source")
}

class ZipGtfsSource(private val zipPath: Path) : GtfsSource {
    private val zipFile = ZipFile(zipPath.toFile())

    override fun openOptional(fileName: String): InputStream? {
        if (fileName.equals("shapes.txt", ignoreCase = true)) {
            throw IllegalStateException("shapes.txt must not be read by the v1 pipeline")
        }
        val direct = zipFile.getEntry(fileName)
        if (direct != null) return zipFile.getInputStream(direct)
        // Fallback if files are nested under a single top-level directory inside the zip
        val entries = zipFile.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (!e.isDirectory && e.name.endsWith("/$fileName")) {
                return zipFile.getInputStream(e)
            }
        }
        return null
    }

    override fun close() {
        zipFile.close()
    }
}

class DirectoryGtfsSource(private val dir: Path) : GtfsSource {
    override fun openOptional(fileName: String): InputStream? {
        if (fileName.equals("shapes.txt", ignoreCase = true)) {
            throw IllegalStateException("shapes.txt must not be read by the v1 pipeline")
        }
        val path = dir.resolve(fileName)
        return if (Files.isRegularFile(path)) Files.newInputStream(path) else null
    }

    override fun close() = Unit
}
