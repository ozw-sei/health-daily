package jp.healthsync.daily.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import jp.healthsync.daily.HealthSyncApp
import jp.healthsync.daily.sync.SendKind
import jp.healthsync.daily.sync.WorkDecision
import jp.healthsync.daily.sync.decideSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocationUploadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = (applicationContext as HealthSyncApp).graph
        val decision = try {
            val kind = withContext(Dispatchers.IO) { graph.locationUploader.uploadPending() }
            decideSync(kind, runAttemptCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            decideSync(SendKind.NETWORK, runAttemptCount)
        }
        if (decision != WorkDecision.RETRY && graph.locationStore.daysNeedingUpload().isNotEmpty()) {
            FailedQueueRetryScheduler.enqueue(applicationContext)
        }
        return when (decision) {
            WorkDecision.SUCCESS -> Result.success()
            WorkDecision.RETRY -> Result.retry()
            WorkDecision.FAILURE -> Result.failure()
        }
    }
}
