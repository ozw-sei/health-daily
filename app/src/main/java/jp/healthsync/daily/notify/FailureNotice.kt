package jp.healthsync.daily.notify

import java.time.LocalDate
import jp.healthsync.daily.sync.FailedSend
import jp.healthsync.daily.sync.FailedSendKind
import jp.healthsync.daily.sync.WorkDecision

/** Stable notification ids. One tray item per kind, updated in place. */
const val HEALTH_FAILURE_NOTIFICATION_ID = 1101
const val LOCATION_FAILURE_NOTIFICATION_ID = 1102

const val FAILURE_NOTIFICATION_CHANNEL_ID = "send-errors"
const val FAILURE_NOTIFICATION_GROUP = "jp.healthsync.daily.SEND_ERRORS"

enum class FailureNoticeKind {
    HEALTH,
    LOCATION,
}

enum class NoticeOp {
    SHOW,
    CLEAR,
    KEEP,
}

data class FailureNoticeContent(
    val kind: FailureNoticeKind,
    val title: String,
    val text: String,
    val dates: List<LocalDate>,
    val shortError: String,
)

data class NoticeDecision(
    val kind: FailureNoticeKind,
    val op: NoticeOp,
    val content: FailureNoticeContent? = null,
)

fun notificationId(kind: FailureNoticeKind): Int = when (kind) {
    FailureNoticeKind.HEALTH -> HEALTH_FAILURE_NOTIFICATION_ID
    FailureNoticeKind.LOCATION -> LOCATION_FAILURE_NOTIFICATION_ID
}

fun failedSendKind(kind: FailureNoticeKind): FailedSendKind = when (kind) {
    FailureNoticeKind.HEALTH -> FailedSendKind.HEALTH
    FailureNoticeKind.LOCATION -> FailedSendKind.LOCATION
}

/**
 * A WorkManager run is settled when it will not retry again: success, or a
 * final failure after retries are exhausted / a non-transient error.
 * Transient [WorkDecision.RETRY] is not settled, so the tray stays quiet.
 */
fun runSettled(decision: WorkDecision): Boolean = decision != WorkDecision.RETRY

/**
 * Decide whether to show, clear, or leave each failure notification.
 *
 * - Toggle off: clear both kinds.
 * - Empty queue for a kind: clear that kind (successful resend).
 * - Non-empty queue and the run is still retrying: keep the current tray item.
 * - Non-empty queue and the run is settled: show or update that kind.
 */
fun decideFailureNotices(
    enabled: Boolean,
    queue: List<FailedSend>,
    healthSettled: Boolean,
    locationSettled: Boolean,
): List<NoticeDecision> {
    return listOf(
        decideKindNotice(
            enabled = enabled,
            kind = FailureNoticeKind.HEALTH,
            entries = queue.filter { it.kind == FailedSendKind.HEALTH },
            runSettled = healthSettled,
        ),
        decideKindNotice(
            enabled = enabled,
            kind = FailureNoticeKind.LOCATION,
            entries = queue.filter { it.kind == FailedSendKind.LOCATION },
            runSettled = locationSettled,
        ),
    )
}

fun decideKindNotice(
    enabled: Boolean,
    kind: FailureNoticeKind,
    entries: List<FailedSend>,
    runSettled: Boolean,
): NoticeDecision {
    if (!enabled) return NoticeDecision(kind, NoticeOp.CLEAR)
    if (entries.isEmpty()) return NoticeDecision(kind, NoticeOp.CLEAR)
    if (!runSettled) return NoticeDecision(kind, NoticeOp.KEEP)
    return NoticeDecision(kind, NoticeOp.SHOW, buildFailureNotice(kind, entries))
}

fun buildFailureNotice(
    kind: FailureNoticeKind,
    entries: List<FailedSend>,
): FailureNoticeContent {
    val ofKind = entries.filter { it.kind == failedSendKind(kind) }.sortedBy { it.date }
    val dates = ofKind.map { it.date }.distinct()
    val error = shortNoticeError(ofKind)
    val title = noticeTitle(kind, ofKind)
    val dateLabel = formatNoticeDates(dates)
    val text = if (dateLabel.isEmpty()) error else "$dateLabel  $error"
    return FailureNoticeContent(
        kind = kind,
        title = title,
        text = text,
        dates = dates,
        shortError = error,
    )
}

fun noticeTitle(kind: FailureNoticeKind, entries: List<FailedSend>): String {
    val config = entries.any { isConfigFailure(it) }
    return when (kind) {
        FailureNoticeKind.HEALTH ->
            if (config) "ヘルス送信の設定を確認してください" else "ヘルス送信に失敗しました"
        FailureNoticeKind.LOCATION ->
            if (config) "位置アップロードの設定を確認してください" else "位置アップロードに失敗しました"
    }
}

fun isConfigFailure(entry: FailedSend): Boolean {
    val text = entry.lastError
    return CONFIG_MARKERS.any { marker -> text.contains(marker) }
}

fun shortNoticeError(entries: List<FailedSend>): String {
    val latest = entries.maxWithOrNull(compareBy<FailedSend> { it.failedAt }.thenBy { it.date })
        ?: return "失敗"
    return shortNoticeError(latest)
}

fun shortNoticeError(entry: FailedSend): String {
    val status = entry.httpStatus
    val raw = entry.lastError.trim().replace('\n', ' ')
    if (status != null) {
        val reason = raw.removePrefix("HTTP $status").trim()
        return if (reason.isEmpty()) {
            "HTTP $status"
        } else {
            "HTTP $status ${reason.take(SHORT_ERROR_REASON)}"
        }
    }
    return raw.take(SHORT_ERROR_MAX).ifEmpty { "失敗" }
}

fun formatNoticeDates(dates: List<LocalDate>): String {
    val sorted = dates.distinct().sorted()
    if (sorted.isEmpty()) return ""
    if (sorted.size == 1) return sorted.first().toString()
    val consecutive = sorted.zipWithNext().all { (first, second) -> first.plusDays(1) == second }
    if (consecutive) return "${sorted.first()}〜${sorted.last()}（${sorted.size}日）"
    if (sorted.size <= 4) return sorted.joinToString("、")
    return sorted.take(3).joinToString("、") + " ほか${sorted.size - 3}日"
}

private val CONFIG_MARKERS = listOf(
    "再接続",
    "バックグラウンド読み取り",
    "未設定",
    "権限",
    "Health Connect",
    "URL",
    "認証ヘッダー",
)

private const val SHORT_ERROR_MAX = 80
private const val SHORT_ERROR_REASON = 60
