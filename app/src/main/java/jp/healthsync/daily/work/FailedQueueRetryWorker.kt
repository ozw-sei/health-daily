package jp.healthsync.daily.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import jp.healthsync.daily.HealthSyncApp
import jp.healthsync.daily.notify.FailureNotifier
import jp.healthsync.daily.sync.SendKind
import jp.healthsync.daily.sync.WorkDecision
import jp.healthsync.daily.sync.decideQueueRetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Retries the durable failure queue. WorkManager backoff continues for
 * transient errors. Days stay queued until a send succeeds.
 */
class FailedQueueRetryWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = (applicationContext as HealthSyncApp).graph
        val decision = try {
            val health = graph.coordinator.sendQueuedHealth(requireBackgroundRead = true)
            val location = if (graph.locationStore.daysNeedingUpload().isEmpty()) {
                graph.failedSends.syncLocation(emptyList())
                SendKind.OK
            } else {
                withContext(Dispatchers.IO) { graph.locationUploader.uploadPending() }
            }
            decideQueueRetry(health, location)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            WorkDecision.RETRY
        }
        FailureNotifier.afterQueueRetry(applicationContext, decision)
        return when (decision) {
            WorkDecision.SUCCESS -> Result.success()
            WorkDecision.RETRY -> Result.retry()
            WorkDecision.FAILURE -> Result.failure()
        }
    }
}
