package jp.healthsync.daily.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import jp.healthsync.daily.HealthSyncApp
import jp.healthsync.daily.notify.FailureNotifier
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
        var lastError: String? = null
        val decision = try {
            val report = withContext(Dispatchers.IO) { graph.locationUploader.uploadPendingReport() }
            if (!report.ok) lastError = report.screenText()
            decideSync(report.kind, runAttemptCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            lastError = error.message ?: error.javaClass.simpleName
            decideSync(SendKind.NETWORK, runAttemptCount)
        }
        if (decision != WorkDecision.RETRY && graph.locationStore.daysNeedingUpload().isNotEmpty()) {
            FailedQueueRetryScheduler.enqueue(applicationContext)
        }
        FailureNotifier.afterLocationRun(applicationContext, decision)
        val output = workDataOf(KEY_ERROR to lastError.orEmpty())
        return when (decision) {
            WorkDecision.SUCCESS -> Result.success()
            WorkDecision.RETRY -> Result.retry()
            WorkDecision.FAILURE -> Result.failure(output)
        }
    }

    companion object {
        const val KEY_ERROR = "location_upload_error"
    }
}
