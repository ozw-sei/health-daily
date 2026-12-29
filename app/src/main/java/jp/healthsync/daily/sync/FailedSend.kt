package jp.healthsync.daily.sync

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Health Connect, without history permission, hides records older than this. */
const val HEALTH_CONNECT_HISTORY_DAYS = 30L

const val UNREADABLE_HISTORY_ERROR =
    "Health Connect はこの日を読めません。履歴の読み取りを許可するか、読める期間だけ再送してください。"

enum class FailedSendKind {
    HEALTH,
    LOCATION,
}

data class FailedSend(
    val kind: FailedSendKind,
    val date: LocalDate,
    val lastError: String,
    val httpStatus: Int?,
    val failedAt: String,
    val attempts: Int,
)

fun SendResult.failureDetail(): String? = when (this) {
    is SendResult.Ok -> null
    is SendResult.HttpError -> {
        val body = body.trim()
        if (body.isEmpty()) "HTTP $status" else "HTTP $status $body"
    }
    is SendResult.NetworkError -> message.ifBlank { "ネットワークエラー" }
    is SendResult.ConfigError -> message
}

fun SendResult.httpStatusOrNull(): Int? = when (this) {
    is SendResult.Ok -> status
    is SendResult.HttpError -> status
    is SendResult.NetworkError, is SendResult.ConfigError -> null
}

/**
 * Success removes that health day. Any other result keeps the day and stores
 * the latest HTTP status or exception text. Attempts count up across retries.
 */
fun applyHealthResults(
    current: List<FailedSend>,
    results: List<SendResult>,
    at: String,
): List<FailedSend> {
    val byKey = current.associateBy { it.kind to it.date }.toMutableMap()
    for (result in results) {
        val key = FailedSendKind.HEALTH to result.date
        if (result is SendResult.Ok) {
            byKey.remove(key)
            continue
        }
        val previous = byKey[key]
        byKey[key] = FailedSend(
            kind = FailedSendKind.HEALTH,
            date = result.date,
            lastError = (result.failureDetail() ?: "送信に失敗しました").take(MAX_FAILED_ERROR),
            httpStatus = result.httpStatusOrNull(),
            failedAt = at,
            attempts = (previous?.attempts ?: 0) + 1,
        )
    }
    return sortFailedSends(byKey.values)
}

/**
 * Location days still waiting for Drive stay in the queue. A new error replaces
 * the stored text. Days that are no longer pending are removed.
 */
fun syncLocationQueue(
    current: List<FailedSend>,
    pendingDates: List<LocalDate>,
    lastError: String?,
    httpStatus: Int?,
    at: String,
    bumpAttempts: Boolean,
): List<FailedSend> {
    val pending = pendingDates.toSet()
    val keptHealth = current.filter { it.kind == FailedSendKind.HEALTH }
    val previousLocation = current.filter { it.kind == FailedSendKind.LOCATION }.associateBy { it.date }
    val location = pending.sorted().map { date ->
        val previous = previousLocation[date]
        val error = lastError?.trim()?.takeIf { it.isNotEmpty() }
            ?: previous?.lastError
            ?: "まだ Drive にアップロードしていません"
        FailedSend(
            kind = FailedSendKind.LOCATION,
            date = date,
            lastError = error.take(MAX_FAILED_ERROR),
            httpStatus = httpStatus ?: previous?.httpStatus,
            failedAt = if (bumpAttempts || previous == null) at else previous.failedAt,
            attempts = when {
                bumpAttempts -> (previous?.attempts ?: 0) + 1
                previous != null -> previous.attempts
                else -> 0
            },
        )
    }
    return sortFailedSends(keptHealth + location)
}

fun sortFailedSends(entries: Collection<FailedSend>): List<FailedSend> {
    return entries.sortedWith(compareBy({ it.kind.ordinal }, { it.date }))
}

fun healthQueueDates(entries: List<FailedSend>): List<LocalDate> {
    return entries.filter { it.kind == FailedSendKind.HEALTH }.map { it.date }.distinct().sorted()
}

fun datesInclusive(start: LocalDate, end: LocalDate): List<LocalDate> {
    require(!start.isAfter(end)) { "start must be on or before end" }
    val days = ChronoUnit.DAYS.between(start, end).toInt()
    return (0..days).map { offset -> start.plusDays(offset.toLong()) }
}

/**
 * History permission lifts the limit. If the feature is unavailable, do not
 * invent a denial. Without permission, Health Connect keeps data from 30 days
 * before the first grant, not a rolling window that moves every day.
 */
fun earliestReadableHealthDate(
    today: LocalDate,
    historyGranted: Boolean?,
    firstGrantDate: LocalDate? = null,
): LocalDate? {
    if (historyGranted != false) return null
    val anchor = firstGrantDate ?: return null
    return anchor.minusDays(HEALTH_CONNECT_HISTORY_DAYS)
}

fun dailySyncDates(
    scheduled: LocalDate,
    queued: List<LocalDate>,
    runAttemptCount: Int,
    scheduledSucceeded: Boolean = false,
): List<LocalDate> {
    val remaining = uniqueDatesAscending(queued)
    if (runAttemptCount > 0 && scheduledSucceeded) return remaining
    return uniqueDatesAscending(listOf(scheduled) + remaining)
}

data class ReadableSplit(
    val readable: List<LocalDate>,
    val blocked: List<LocalDate>,
)

fun splitReadableDates(dates: List<LocalDate>, earliest: LocalDate?): ReadableSplit {
    val unique = uniqueDatesAscending(dates)
    if (earliest == null) return ReadableSplit(unique, emptyList())
    return ReadableSplit(
        readable = unique.filter { !it.isBefore(earliest) },
        blocked = unique.filter { it.isBefore(earliest) },
    )
}

sealed class DateRangeParse {
    data class Ok(val start: LocalDate, val end: LocalDate) : DateRangeParse()
    data class Invalid(val message: String) : DateRangeParse()
}

fun parseDateRange(startRaw: String, endRaw: String, today: LocalDate): DateRangeParse {
    val start = parseIsoDate(startRaw) ?: return DateRangeParse.Invalid("開始日は YYYY-MM-DD で入れてください")
    val end = parseIsoDate(endRaw) ?: return DateRangeParse.Invalid("終了日は YYYY-MM-DD で入れてください")
    if (start.isAfter(end)) return DateRangeParse.Invalid("開始日は終了日以前にしてください")
    if (end.isAfter(today)) return DateRangeParse.Invalid("終了日は今日以前にしてください")
    val span = ChronoUnit.DAYS.between(start, end) + 1
    if (span > MAX_RANGE_DAYS) {
        return DateRangeParse.Invalid("一度に再送できるのは最大 ${MAX_RANGE_DAYS} 日です")
    }
    return DateRangeParse.Ok(start, end)
}

fun parseIsoDate(raw: String): LocalDate? {
    return try {
        LocalDate.parse(raw.trim())
    } catch (_: Exception) {
        null
    }
}

fun encodeFailedSends(entries: List<FailedSend>): String {
    val lines = mutableListOf(FAILED_SEND_HEADER)
    for (entry in sortFailedSends(entries)) {
        lines += listOf(
            entry.kind.name,
            entry.date.toString(),
            entry.httpStatus?.toString().orEmpty(),
            entry.attempts.toString(),
            entry.failedAt,
            escapeField(entry.lastError),
        ).joinToString("\t")
    }
    return lines.joinToString(separator = "\n", postfix = "\n")
}

fun decodeFailedSends(raw: String): List<FailedSend> {
    if (raw.isBlank()) return emptyList()
    val out = mutableListOf<FailedSend>()
    for (line in raw.lineSequence()) {
        if (line.isBlank() || line == FAILED_SEND_HEADER) continue
        val parts = line.split('\t')
        if (parts.size < 6) continue
        val kind = runCatching { FailedSendKind.valueOf(parts[0]) }.getOrNull() ?: continue
        val date = parseIsoDate(parts[1]) ?: continue
        val status = parts[2].toIntOrNull()
        val attempts = parts[3].toIntOrNull() ?: 0
        out += FailedSend(
            kind = kind,
            date = date,
            lastError = unescapeField(parts.drop(5).joinToString("\t")).take(MAX_FAILED_ERROR),
            httpStatus = status,
            failedAt = parts[4],
            attempts = attempts.coerceAtLeast(0),
        )
    }
    return sortFailedSends(out)
}

private fun escapeField(value: String): String {
    return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "")
}

private fun unescapeField(value: String): String {
    val out = StringBuilder(value.length)
    var index = 0
    while (index < value.length) {
        val ch = value[index]
        if (ch == '\\' && index + 1 < value.length) {
            when (value[index + 1]) {
                '\\' -> out.append('\\')
                't' -> out.append('\t')
                'n' -> out.append('\n')
                else -> out.append(value[index + 1])
            }
            index += 2
        } else {
            out.append(ch)
            index++
        }
    }
    return out.toString()
}

internal const val MAX_FAILED_ERROR = 240
internal const val MAX_RANGE_DAYS = 366
private const val FAILED_SEND_HEADER = "# health-daily failed sends v1"
