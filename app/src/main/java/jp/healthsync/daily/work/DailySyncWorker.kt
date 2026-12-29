package jp.healthsync.daily.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import java.time.LocalDate
import java.time.format.DateTimeParseException
import jp.healthsync.daily.HealthSyncApp
import jp.healthsync.daily.notify.FailureNotifier
import jp.healthsync.daily.summary.TOKYO
import jp.healthsync.daily.sync.SendResult
import jp.healthsync.daily.sync.WorkDecision
import jp.healthsync.daily.sync.decideSyncResults
import kotlinx.coroutines.CancellationException

class DailySyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val date = readDate()
        val graph = (applicationContext as HealthSyncApp).graph
        val decision = try {
            val sent = graph.coordinator.sendDailyCatchUp(date, runAttemptCount)
            if (sent.isEmpty()) WorkDecision.SUCCESS else decideSyncResults(sent, runAttemptCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            graph.failedSends.applyHealthResults(
                listOf(SendResult.NetworkError(date, "自動送信に失敗しました")),
            )
            decideSyncResults(listOf(SendResult.NetworkError(date, "")), runAttemptCount)
        }
        if (decision != WorkDecision.RETRY) {
            SyncScheduler.enqueue(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
            if (graph.failedSends.healthDates().isNotEmpty()) {
                FailedQueueRetryScheduler.enqueue(applicationContext)
            }
        }
        FailureNotifier.afterHealthRun(applicationContext, decision)
        return when (decision) {
            WorkDecision.SUCCESS -> Result.success()
            WorkDecision.RETRY -> Result.retry()
            WorkDecision.FAILURE -> Result.failure()
        }
    }

    private fun readDate(): LocalDate {
        val raw = inputData.getString(SyncScheduler.KEY_DATE)
        if (raw != null) {
            try {
                return LocalDate.parse(raw)
            } catch (_: DateTimeParseException) {
                // Fall through to "today" in Tokyo.
            }
        }
        return LocalDate.now(TOKYO)
    }
}
