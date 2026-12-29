package jp.healthsync.daily.sync

import java.nio.file.Files
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailedSendTest {
    private val day = LocalDate.of(2026, 12, 9)
    private val next = LocalDate.of(2026, 12, 10)

    @Test
    fun failure_staysUntilSuccessAndKeepsTheLastError() {
        val failed = applyHealthResults(
            current = emptyList(),
            results = listOf(SendResult.HttpError(day, 503, "unavailable")),
            at = "2026-12-09T21:00:00+09:00",
        )
        assertEquals(1, failed.size)
        assertEquals("HTTP 503 unavailable", failed.single().lastError)
        assertEquals(503, failed.single().httpStatus)
        assertEquals(1, failed.single().attempts)

        val retried = applyHealthResults(
            current = failed,
            results = listOf(SendResult.NetworkError(day, "timeout")),
            at = "2026-12-09T21:15:00+09:00",
        )
        assertEquals("timeout", retried.single().lastError)
        assertEquals(2, retried.single().attempts)

        val recovered = applyHealthResults(
            current = retried,
            results = listOf(SendResult.Ok(day, 200)),
            at = "2026-12-10T21:00:00+09:00",
        )
        assertTrue(recovered.isEmpty())
    }

    @Test
    fun exhaustedRetries_doNotDropTheDay() {
        var queue = emptyList<FailedSend>()
        repeat(5) { attempt ->
            queue = applyHealthResults(
                current = queue,
                results = listOf(SendResult.HttpError(day, 500, "boom")),
                at = "2026-12-09T21:0$attempt:00+09:00",
            )
        }
        assertEquals(listOf(day), healthQueueDates(queue))
        assertEquals(5, queue.single().attempts)
        assertEquals(WorkDecision.FAILURE, decideSyncResults(listOf(SendResult.HttpError(day, 500, "boom")), 4))
        assertEquals(WorkDecision.RETRY, decideQueueRetry(SendKind.HTTP_TRANSIENT))
    }

    @Test
    fun mixedBatch_keepsOnlyTheFailedDays() {
        val queue = applyHealthResults(
            current = emptyList(),
            results = listOf(
                SendResult.Ok(day, 200),
                SendResult.HttpError(next, 401, "nope"),
            ),
            at = "2026-12-10T21:00:00+09:00",
        )
        assertEquals(listOf(next), healthQueueDates(queue))
        assertEquals("HTTP 401 nope", queue.single().lastError)
    }

    @Test
    fun locationPendingDays_stayUntilUploadSucceeds() {
        val pending = syncLocationQueue(
            current = emptyList(),
            pendingDates = listOf(next, day),
            lastError = "Drive HTTP 503",
            httpStatus = 503,
            at = "2026-12-29T12:00:00+09:00",
            bumpAttempts = true,
        )
        assertEquals(listOf(day, next), pending.map { it.date })
        assertTrue(pending.all { it.kind == FailedSendKind.LOCATION })
        assertEquals("Drive HTTP 503", pending.first().lastError)

        val afterOne = syncLocationQueue(
            current = pending,
            pendingDates = listOf(next),
            lastError = null,
            httpStatus = null,
            at = "2026-12-29T13:00:00+09:00",
            bumpAttempts = false,
        )
        assertEquals(listOf(next), afterOne.map { it.date })
        assertEquals("Drive HTTP 503", afterOne.single().lastError)
        assertEquals(1, afterOne.single().attempts)
    }

    @Test
    fun codec_roundTripsTabsAndNewlines() {
        val entries = listOf(
            FailedSend(
                kind = FailedSendKind.HEALTH,
                date = day,
                lastError = "HTTP 500 a\tb\nc",
                httpStatus = 500,
                failedAt = "2026-12-09T21:00:00+09:00",
                attempts = 3,
            ),
        )
        assertEquals(entries, decodeFailedSends(encodeFailedSends(entries)))
    }

    @Test
    fun store_survivesReloadAndClearsOnSuccess() {
        val dir = Files.createTempDirectory("failed-sends").toFile()
        val store = FailedSendStore(dir.resolve("failed-sends.txt"))
        store.applyHealthResults(
            listOf(SendResult.NetworkError(day, "offline")),
            at = "2026-12-09T21:00:00+09:00",
        )
        val reloaded = FailedSendStore(dir.resolve("failed-sends.txt"))
        assertEquals(listOf(day), reloaded.healthDates())
        assertEquals("offline", reloaded.list().single().lastError)
        reloaded.applyHealthResults(listOf(SendResult.Ok(day, 204)), at = "2026-12-10T21:00:00+09:00")
        assertTrue(FailedSendStore(dir.resolve("failed-sends.txt")).list().isEmpty())
    }

    @Test
    fun dateRange_coversDecemberGapOldestFirst() {
        val start = LocalDate.of(2026, 12, 9)
        val end = LocalDate.of(2026, 12, 28)
        val dates = datesInclusive(start, end)
        assertEquals(20, dates.size)
        assertEquals(start, dates.first())
        assertEquals(end, dates.last())
        val parsed = parseDateRange("2026-12-09", "2026-12-28", LocalDate.of(2026, 12, 29))
        assertEquals(DateRangeParse.Ok(start, end), parsed)
        val payloads = dates.map { date ->
            DatedPayload(date, """{"schema":"health-daily/v1","date":"$date"}""")
        }
        val batches = outboundBatches(payloads)
        assertEquals(dates, batches.flatMap { it.dates })
        assertTrue(batches.all { it.dates.size <= MAX_BATCH_DAYS })
        assertEquals(start, batches.first().dates.first())
        assertEquals(listOf(3, 3, 3, 3, 3, 3, 2), batches.map { it.dates.size })
    }

    @Test
    fun dateRange_rejectsInvertedOrFutureDates() {
        val today = LocalDate.of(2026, 12, 29)
        assertTrue(parseDateRange("2026-12-28", "2026-12-09", today) is DateRangeParse.Invalid)
        assertTrue(parseDateRange("2026-12-09", "2026-12-30", today) is DateRangeParse.Invalid)
        assertTrue(parseDateRange("nope", "2026-12-28", today) is DateRangeParse.Invalid)
    }

    @Test
    fun historyWindow_blocksDaysOlderThanThirtyWithoutPermission() {
        val today = LocalDate.of(2026, 12, 29)
        val grant = LocalDate.of(2026, 12, 1)
        val earliest = earliestReadableHealthDate(today, historyGranted = false, firstGrantDate = grant)
        assertEquals(LocalDate.of(2026, 11, 1), earliest)
        val later = LocalDate.of(2027, 1, 10)
        assertEquals(
            LocalDate.of(2026, 11, 1),
            earliestReadableHealthDate(later, historyGranted = false, firstGrantDate = grant),
        )
        val split = splitReadableDates(
            listOf(LocalDate.of(2026, 10, 31), LocalDate.of(2026, 12, 9), today),
            earliest,
        )
        assertEquals(listOf(LocalDate.of(2026, 12, 9), today), split.readable)
        assertEquals(listOf(LocalDate.of(2026, 10, 31)), split.blocked)
        assertEquals(null, earliestReadableHealthDate(today, historyGranted = true, firstGrantDate = grant))
        assertEquals(null, earliestReadableHealthDate(today, historyGranted = null, firstGrantDate = grant))
        assertEquals(null, earliestReadableHealthDate(today, historyGranted = false, firstGrantDate = null))
        val open = splitReadableDates(listOf(LocalDate.of(2026, 1, 1), today), null)
        assertEquals(listOf(LocalDate.of(2026, 1, 1), today), open.readable)
        assertTrue(open.blocked.isEmpty())
    }

    @Test
    fun queueRetry_doesNotTreatFinalFailureAsSuccess() {
        assertEquals(
            WorkDecision.FAILURE,
            decideQueueRetry(listOf(SendResult.HttpError(day, 401, "denied")), SendKind.OK),
        )
        assertEquals(
            WorkDecision.RETRY,
            decideQueueRetry(listOf(SendResult.NetworkError(day, "offline")), SendKind.OK),
        )
        assertEquals(
            WorkDecision.SUCCESS,
            decideQueueRetry(emptyList(), SendKind.OK),
        )
        assertFalse(healthQueueDates(emptyList()).isNotEmpty())
    }

    @Test
    fun dailyRetry_sendsOnlyDaysStillQueued() {
        val today = LocalDate.of(2026, 12, 29)
        val failed = LocalDate.of(2026, 12, 28)
        assertEquals(
            listOf(failed, today),
            dailySyncDates(today, listOf(failed), runAttemptCount = 0),
        )
        assertEquals(
            listOf(failed),
            dailySyncDates(today, listOf(failed), runAttemptCount = 1, scheduledSucceeded = true),
        )
        assertEquals(
            listOf(today),
            dailySyncDates(today, emptyList(), runAttemptCount = 2, scheduledSucceeded = false),
        )
        assertTrue(dailySyncDates(today, emptyList(), runAttemptCount = 2, scheduledSucceeded = true).isEmpty())
    }
}
