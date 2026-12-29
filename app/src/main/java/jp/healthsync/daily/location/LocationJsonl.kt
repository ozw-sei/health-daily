package jp.healthsync.daily.location

import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime

/**
 * One JSON object per line. Timestamps are ISO-8601 with the Tokyo offset.
 * Coordinates stay in this file format only; they are never written to the health webhook.
 */
object LocationJsonl {
    fun encode(point: LocationPoint): String {
        val parts = mutableListOf(
            "\"timestamp\":${quote(point.timestampJst())}",
            "\"lat\":${number(point.latitude)}",
            "\"lon\":${number(point.longitude)}",
            "\"accuracy_m\":${point.accuracyM?.let(::number) ?: "null"}",
        )
        if (!point.provider.isNullOrBlank()) {
            parts += "\"provider\":${quote(point.provider)}"
        }
        if (point.speedMps != null) {
            parts += "\"speed_mps\":${number(point.speedMps)}"
        }
        return parts.joinToString(prefix = "{", postfix = "}", separator = ",")
    }

    fun encodeDay(points: List<LocationPoint>): String {
        if (points.isEmpty()) return ""
        return points.joinToString(separator = "\n", postfix = "\n") { encode(it) }
    }

    fun decodeLine(line: String): LocationPoint? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val fields = parseObject(trimmed) ?: return null
            val timestamp = fields["timestamp"] as? String ?: return null
            val recordedAt = OffsetDateTime.parse(timestamp).toInstant()
            val lat = numberField(fields["lat"]) ?: return null
            val lon = numberField(fields["lon"]) ?: return null
            LocationPoint(
                recordedAt = recordedAt,
                latitude = lat,
                longitude = lon,
                accuracyM = numberField(fields["accuracy_m"]),
                provider = (fields["provider"] as? String)?.takeIf { it.isNotBlank() },
                speedMps = numberField(fields["speed_mps"]),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun decodeDay(text: String): List<LocationPoint> {
        return text.lineSequence().mapNotNull(::decodeLine).toList()
    }

    fun parseTimestamp(raw: String): Instant? {
        return try {
            OffsetDateTime.parse(raw).toInstant()
        } catch (_: Exception) {
            try {
                Instant.parse(raw)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun numberField(value: Any?): Double? = when (value) {
        null -> null
        is Number -> value.toDouble()
        else -> null
    }

    private fun number(value: Double): String {
        return BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
    }

    private fun quote(value: String): String {
        val out = StringBuilder(value.length + 2)
        out.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch.code < 0x20) {
                    out.append("\\u")
                    out.append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    out.append(ch)
                }
            }
        }
        out.append('"')
        return out.toString()
    }

    /** Minimal object parser for the flat JSON this encoder writes. */
    internal fun parseObject(raw: String): Map<String, Any?>? {
        val text = raw.trim()
        if (!text.startsWith("{") || !text.endsWith("}")) return null
        val body = text.substring(1, text.length - 1).trim()
        if (body.isEmpty()) return emptyMap()
        val out = linkedMapOf<String, Any?>()
        var index = 0
        while (index < body.length) {
            while (index < body.length && body[index].isWhitespace()) index++
            if (index >= body.length) break
            val key = readString(body, index) ?: return null
            index = key.second
            while (index < body.length && body[index].isWhitespace()) index++
            if (index >= body.length || body[index] != ':') return null
            index++
            while (index < body.length && body[index].isWhitespace()) index++
            val value = readValue(body, index) ?: return null
            out[key.first] = value.first
            index = value.second
            while (index < body.length && body[index].isWhitespace()) index++
            if (index < body.length) {
                if (body[index] != ',') return null
                index++
            }
        }
        return out
    }

    private fun readValue(text: String, start: Int): Pair<Any?, Int>? {
        if (start >= text.length) return null
        return when (text[start]) {
            '"' -> readString(text, start)
            'n' -> if (text.startsWith("null", start)) null to (start + 4) else null
            't' -> if (text.startsWith("true", start)) true to (start + 4) else null
            'f' -> if (text.startsWith("false", start)) false to (start + 5) else null
            else -> readNumber(text, start)
        }
    }

    private fun readString(text: String, start: Int): Pair<String, Int>? {
        if (start >= text.length || text[start] != '"') return null
        val out = StringBuilder()
        var index = start + 1
        while (index < text.length) {
            val ch = text[index]
            when (ch) {
                '"' -> return out.toString() to (index + 1)
                '\\' -> {
                    if (index + 1 >= text.length) return null
                    when (val escaped = text[index + 1]) {
                        '"', '\\', '/' -> out.append(escaped)
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (index + 5 >= text.length) return null
                            val hex = text.substring(index + 2, index + 6)
                            out.append(hex.toInt(16).toChar())
                            index += 4
                        }
                        else -> return null
                    }
                    index += 2
                }
                else -> {
                    out.append(ch)
                    index++
                }
            }
        }
        return null
    }

    private fun readNumber(text: String, start: Int): Pair<Double, Int>? {
        var index = start
        if (index < text.length && (text[index] == '-' || text[index] == '+')) index++
        val begin = start
        var sawDigit = false
        while (index < text.length && (text[index].isDigit() || text[index] == '.' || text[index] == 'e' || text[index] == 'E' || text[index] == '+' || text[index] == '-')) {
            if (text[index].isDigit()) sawDigit = true
            index++
        }
        if (!sawDigit) return null
        val raw = text.substring(begin, index)
        val value = raw.toDoubleOrNull() ?: return null
        return value to index
    }
}
