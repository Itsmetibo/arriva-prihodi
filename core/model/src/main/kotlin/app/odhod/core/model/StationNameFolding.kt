package app.odhod.core.model

import java.text.Normalizer
import java.util.Locale

/**
 * Diacritic-insensitive station name folding for offline autocomplete.
 *
 * Lowercases with [Locale.ROOT] first, explicitly maps `đ -> d` (since U+0111 does not
 * decompose under NFD), then strips all NFD combining diacritical marks (`č -> c`, `š -> s`,
 * `ž -> z`, `ć -> c`, and any other accented Latin characters).
 */
object StationNameFolding {
    private val COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_SPACE = Regex("\\s+")

    fun fold(raw: String): String {
        val lowered = raw.trim().lowercase(Locale.ROOT)
        val preMapped = lowered
            .replace('đ', 'd')
            .replace('ł', 'l')
        val decomposed = Normalizer.normalize(preMapped, Normalizer.Form.NFD)
        val stripped = COMBINING_MARKS.replace(decomposed, "")
        return MULTI_SPACE.replace(stripped, " ")
    }
}
