package jp.healthsync.daily.notify

import java.time.LocalDate
import jp.healthsync.daily.sync.FailedSend
import jp.healthsync.daily.sync.FailedSendKind
import jp.healthsync.daily.sync.WorkDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureNoticeTest {
    private val day = LocalDate.of(2026, 12, 9)
    private val lastGap = LocalDate.of(2026, 12, 22)

    @Test
    fun transientRetry_doesNotNotify() {
        val queue = listOf(health(day, "HTTP 503 unavailable", 503))
        val decisions = decideFailureNotices(
            enabled = true,
            queue = queue,
            healthSettled = runSettled(WorkDecision.RETRY),
            locationSettled = true,
        )
        assertEquals(NoticeOp.KEEP, decisions.single { it.kind == FailureNoticeKind.HEALTH }.op)
        assertEquals(NoticeOp.CLEAR, decisions.single { it.kind == FailureNoticeKind.LOCATION }.op)
        assertFalse(runSettled(WorkDecision.RETRY))
        assertTrue(runSettled(WorkDecision.FAILURE))
        assertTrue(runSettled(WorkDecision.SUCCESS))
    }

    @Test
    fun exhaustedRetries_notifyOnceWithDatesAndHttpStatus() {
        val queue = (0..13).map { offset ->
            health(day.plusDays(offset.toLong()), "HTTP 503 unavailable", 503, attempts = 5)
        }
        val healthDecision = decideFailureNotices(
            enabled = true,
            queue = queue,
            healthSettled = true,
            locationSettled = true,
        ).single { it.kind == FailureNoticeKind.HEALTH }
        assertEquals(NoticeOp.SHOW, healthDecision.op)
        val content = healthDecision.content!!
        assertEquals("ヘルス送信に失敗しました", content.title)
        assertEquals("2026-12-09〜2026-12-22（14日）", formatNoticeDates(content.dates))
        assertEquals("HTTP 503 unavailable", content.shortError)
        assertTrue(content.text.contains("2026-12-09〜2026-12-22"))
        assertTrue(content.text.contains("HTTP 503"))
        assertEquals(HEALTH_FAILURE_NOTIFICATION_ID, notificationId(FailureNoticeKind.HEALTH))
        assertEquals(LOCATION_FAILURE_NOTIFICATION_ID, notificationId(FailureNoticeKind.LOCATION))
    }

    @Test
    fun emptyQueue_clearsAfterSuccessfulResend() {
        val decisions = decideFailureNotices(
            enabled = true,
            queue = emptyList(),
            healthSettled = true,
            locationSettled = true,
        )
        assertTrue(decisions.all { it.op == NoticeOp.CLEAR })
        assertTrue(decisions.all { it.content == null })
    }

    @Test
    fun toggleOff_clearsEvenWhenQueueIsNotEmpty() {
        val queue = listOf(
            health(day, "timeout", null),
            location(lastGap, "Drive HTTP 503", 503),
        )
        val decisions = decideFailureNotices(
            enabled = false,
            queue = queue,
            healthSettled = true,
            locationSettled = true,
        )
        assertTrue(decisions.all { it.op == NoticeOp.CLEAR })
    }

    @Test
    fun kinds_areIndependentAndUseStableIds() {
        val queue = listOf(
            health(day, "HTTP 401 denied", 401),
            location(lastGap, "アップロードに失敗しました / HTTP 503", 503),
        )
        val decisions = decideFailureNotices(
            enabled = true,
            queue = queue,
            healthSettled = true,
            locationSettled = false,
        )
        val healthDecision = decisions.single { it.kind == FailureNoticeKind.HEALTH }
        val locationDecision = decisions.single { it.kind == FailureNoticeKind.LOCATION }
        assertEquals(NoticeOp.SHOW, healthDecision.op)
        assertEquals("ヘルス送信に失敗しました", healthDecision.content!!.title)
        assertEquals(NoticeOp.KEEP, locationDecision.op)
        assertNull(locationDecision.content)
    }

    @Test
    fun locationFinalFailure_showsDriveError() {
        val queue = listOf(location(day, "Google Drive の再接続が必要です", 401))
        val content = decideFailureNotices(
            enabled = true,
            queue = queue,
            healthSettled = true,
            locationSettled = true,
        ).single { it.kind == FailureNoticeKind.LOCATION }.content!!
        assertEquals("位置アップロードの設定を確認してください", content.title)
        assertEquals("2026-12-09", formatNoticeDates(content.dates))
        assertTrue(content.shortError.contains("HTTP 401"))
        assertTrue(content.shortError.contains("再接続"))
    }

    @Test
    fun healthConnectBackgroundMissing_isAConfigNotice() {
        val entry = health(
            day,
            "バックグラウンド読み取りが未許可のため、読めないデータを空のまま送らずキューに残します。",
            null,
        )
        assertTrue(isConfigFailure(entry))
        val content = buildFailureNotice(FailureNoticeKind.HEALTH, listOf(entry))
        assertEquals("ヘルス送信の設定を確認してください", content.title)
        assertTrue(content.shortError.contains("バックグラウンド読み取り"))
    }

    @Test
    fun webhookConfigError_notifiesWithoutHttpStatus() {
        val entry = health(day, "Webhook URL が未設定です", null)
        assertEquals("Webhook URL が未設定です", shortNoticeError(entry))
        assertTrue(isConfigFailure(entry))
    }

    @Test
    fun sparseDates_areListedWithoutInventingARange() {
        val dates = listOf(
            LocalDate.of(2026, 12, 9),
            LocalDate.of(2026, 12, 11),
            LocalDate.of(2026, 12, 20),
        )
        assertEquals("2026-12-09、2026-12-11、2026-12-20", formatNoticeDates(dates))
        val many = (0..5).map { LocalDate.of(2026, 12, 1).plusDays((it * 2).toLong()) }
        assertEquals("2026-12-01、2026-12-03、2026-12-05 ほか3日", formatNoticeDates(many))
    }

    @Test
    fun clearingOneKind_leavesTheOther() {
        val queue = listOf(location(day, "timeout", null))
        val decisions = decideFailureNotices(
            enabled = true,
            queue = queue,
            healthSettled = true,
            locationSettled = true,
        )
        assertEquals(NoticeOp.CLEAR, decisions.single { it.kind == FailureNoticeKind.HEALTH }.op)
        assertEquals(NoticeOp.SHOW, decisions.single { it.kind == FailureNoticeKind.LOCATION }.op)
        assertEquals("位置アップロードに失敗しました", decisions.single { it.kind == FailureNoticeKind.LOCATION }.content!!.title)
    }

    private fun health(
        date: LocalDate,
        error: String,
        status: Int?,
        attempts: Int = 1,
    ) = FailedSend(
        kind = FailedSendKind.HEALTH,
        date = date,
        lastError = error,
        httpStatus = status,
        failedAt = "2026-12-22T21:00:00+09:00",
        attempts = attempts,
    )

    private fun location(
        date: LocalDate,
        error: String,
        status: Int?,
    ) = FailedSend(
        kind = FailedSendKind.LOCATION,
        date = date,
        lastError = error,
        httpStatus = status,
        failedAt = "2026-12-29T12:00:00+09:00",
        attempts = 1,
    )
}
