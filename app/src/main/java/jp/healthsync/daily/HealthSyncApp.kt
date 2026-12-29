package jp.healthsync.daily

import android.app.Application
import androidx.work.ExistingWorkPolicy
import jp.healthsync.daily.health.HealthDailyReader
import jp.healthsync.daily.location.LocationController
import jp.healthsync.daily.location.LocationFix
import jp.healthsync.daily.location.LocationSettings
import jp.healthsync.daily.location.LocationStore
import jp.healthsync.daily.location.LocationUploader
import jp.healthsync.daily.notify.FailureNotifier
import jp.healthsync.daily.net.WebhookClient
import jp.healthsync.daily.settings.SettingsStore
import jp.healthsync.daily.sync.FailedSendStore
import jp.healthsync.daily.sync.SyncCoordinator
import jp.healthsync.daily.work.FailedQueueRetryScheduler
import jp.healthsync.daily.work.SyncScheduler

class AppGraph(context: android.content.Context) {
    val settings = SettingsStore(context)
    val health = HealthDailyReader(context)
    val webhook = WebhookClient()
    val failedSends = FailedSendStore(context)
    val coordinator = SyncCoordinator(health, webhook, settings, failedSends)
    val locationSettings = LocationSettings(context)
    val locationStore = LocationStore(context)
    val locationFix = LocationFix(context)
    val locationUploader = LocationUploader(context, locationStore, locationSettings, failedSends)
}

class HealthSyncApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        SyncScheduler.enqueue(this, ExistingWorkPolicy.KEEP)
        LocationController.sync(this)
        graph.failedSends.syncLocation(graph.locationStore.daysNeedingUpload())
        if (graph.failedSends.list().isNotEmpty()) {
            FailedQueueRetryScheduler.enqueue(this)
        }
        FailureNotifier.ensureChannel(this)
        FailureNotifier.syncSettled(this)
    }
}
