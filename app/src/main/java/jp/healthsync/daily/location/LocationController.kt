package jp.healthsync.daily.location

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import jp.healthsync.daily.work.LocationUploadScheduler
import jp.healthsync.daily.work.LocationWatchdogScheduler

object LocationController {
    fun sync(context: Context) {
        val app = context.applicationContext
        val settings = LocationSettings(app)
        if (settings.isEnabled() && LocationPermissions.canRecord(app)) {
            start(app)
        } else {
            stop(app)
        }
        LocationUploadScheduler.ensure(app)
        LocationWatchdogScheduler.ensure(app)
    }

    fun start(context: Context) {
        val app = context.applicationContext
        if (!LocationSettings(app).isEnabled()) return
        if (!LocationPermissions.canRecord(app)) return
        val intent = Intent(app, LocationRecordingService::class.java)
        try {
            ContextCompat.startForegroundService(app, intent)
        } catch (_: Exception) {
            // Android 12+ blocks a background start unless location is allowed all the time.
        }
        LocationWatchdogScheduler.ensure(app)
        LocationUploadScheduler.ensure(app)
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        app.stopService(Intent(app, LocationRecordingService::class.java))
    }
}
