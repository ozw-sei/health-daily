package jp.healthsync.daily.work

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager

data class LocationWorkJobStatus(
    val label: String,
    val state: String,
    val runAttemptCount: Int,
    val lastError: String?,
) {
    fun screenText(): String {
        val error = lastError?.takeIf { it.isNotBlank() } ?: "なし"
        return "$label: $state / 試行 $runAttemptCount / 最後のエラー $error"
    }
}

object LocationUploadWorkStatus {
    fun read(context: Context, lastError: String?): List<LocationWorkJobStatus> {
        val manager = WorkManager.getInstance(context)
        return listOf(
            snapshot("今すぐアップロード", manager, LocationUploadScheduler.ONCE_NAME, lastError),
            snapshot("定期アップロード", manager, LocationUploadScheduler.PERIODIC_NAME, lastError),
        )
    }

    private fun snapshot(
        label: String,
        manager: WorkManager,
        uniqueName: String,
        lastError: String?,
    ): LocationWorkJobStatus {
        val infos = try {
            manager.getWorkInfosForUniqueWork(uniqueName).get()
        } catch (_: Exception) {
            emptyList()
        }
        val info = infos.maxByOrNull { stateRank(it.state) }
        val state = info?.state?.name ?: "NONE"
        val attempts = info?.runAttemptCount ?: 0
        val outputError = info?.outputData?.getString(LocationUploadWorker.KEY_ERROR)
        val shownError = when (info?.state) {
            WorkInfo.State.FAILED, WorkInfo.State.BLOCKED, WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING ->
                outputError ?: lastError
            else -> outputError
        }
        return LocationWorkJobStatus(
            label = label,
            state = state,
            runAttemptCount = attempts,
            lastError = shownError,
        )
    }

    private fun stateRank(state: WorkInfo.State): Int = when (state) {
        WorkInfo.State.RUNNING -> 5
        WorkInfo.State.ENQUEUED -> 4
        WorkInfo.State.BLOCKED -> 3
        WorkInfo.State.FAILED -> 2
        WorkInfo.State.SUCCEEDED -> 1
        WorkInfo.State.CANCELLED -> 0
    }
}
