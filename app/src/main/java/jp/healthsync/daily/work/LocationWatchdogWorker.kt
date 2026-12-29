package jp.healthsync.daily.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import jp.healthsync.daily.HealthSyncApp
import jp.healthsync.daily.location.LOCATION_INTERVAL_MS
import jp.healthsync.daily.location.LocationController
import jp.healthsync.daily.location.LocationPermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Restarts the foreground service after Doze or process death, and records a
 * point when the last stored fix is older than the target interval.
 */
class LocationWatchdogWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = (applicationContext as HealthSyncApp).graph
        if (!graph.locationSettings.isEnabled()) return Result.success()
        if (!LocationPermissions.canRecord(applicationContext)) return Result.success()
        if (LocationPermissions.hasBackground(applicationContext)) {
            LocationController.start(applicationContext)
        }
        val last = graph.locationStore.lastRecordAt()
        val stale = last == null || System.currentTimeMillis() - last.toEpochMilli() >= LOCATION_INTERVAL_MS
        if (stale && LocationPermissions.hasBackground(applicationContext)) {
            val point = withContext(Dispatchers.IO) { graph.locationFix.current() }
            if (point != null) graph.locationStore.append(point)
        }
        return Result.success()
    }
}
