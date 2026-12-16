package app.odhod.pipeline

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Streaming RFC-4180 CSV reader for GTFS `.txt` files.
 * Strips UTF-8 BOM from the header, handles quoted fields and escaped `""`,
 * and avoids loading entire files into memory.
 */
object CsvReader {
    fun forEachRow(inputStream: InputStream, onRow: (headerIndex: Map<String, Int>, fields: List<String>) -> Unit) {
        BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8), 64 * 1024).use { reader ->
            val headerLine = readLogicalCsvLine(reader) ?: return
            val cleanedHeader = if (headerLine.startsWith("\uFEFF")) headerLine.substring(1) else headerLine
            val headers = parseCsvLine(cleanedHeader).map { it.trim() }
            val headerIndex = HashMap<String, Int>(headers.size * 2)
            headers.forEachIndexed { idx, name -> headerIndex[name] = idx }

            while (true) {
                val line = readLogicalCsvLine(reader) ?: break
                if (line.isBlank()) continue
                val fields = parseCsvLine(line)
                onRow(headerIndex, fields)
            }
        }
    }

    private fun readLogicalCsvLine(reader: BufferedReader): String? {
        val first = reader.readLine() ?: return null
        if (!hasUnclosedQuotes(first)) return first
        val sb = StringBuilder(first)
        while (hasUnclosedQuotes(sb)) {
            val next = reader.readLine() ?: break
            sb.append('\n').append(next)
        }
        return sb.toString()
    }

    private fun hasUnclosedQuotes(s: CharSequence): Boolean {
        var inQuotes = false
        var i = 0
        while (i < s.length) {
            if (s[i] == '"') {
                if (inQuotes && i + 1 < s.length && s[i + 1] == '"') {
                    i += 2
                    continue
                }
                inQuotes = !inQuotes
            }
            i++
        }
        return inQuotes
    }

    internal fun parseCsvLine(line: String): List<String> {
        val out = ArrayList<String>(12)
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = line.length
        while (i < len) {
            val ch = line[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && line[i + 1] == '"') {
                        sb.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    sb.append(ch)
                }
            } else {
                when (ch) {
                    ',' -> {
                        out.add(sb.toString())
                        sb.setLength(0)
                    }
                    '"' -> {
                        if (sb.isEmpty()) {
                            inQuotes = true
                        } else {
                            sb.append(ch)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            i++
        }
        out.add(sb.toString())
        return out
    }
}

internal fun List<String>.field(headerIndex: Map<String, Int>, column: String): String {
    val idx = headerIndex[column]
        ?: throw PipelineGateException("Missing required GTFS column '$column' (available: ${headerIndex.keys})")
    return if (idx < size) this[idx] else ""
}

internal fun List<String>.optionalField(headerIndex: Map<String, Int>, column: String): String? {
    val idx = headerIndex[column] ?: return null
    return if (idx < size) this[idx].takeIf { it.isNotEmpty() } else null
}
