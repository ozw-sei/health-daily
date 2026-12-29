package jp.healthsync.daily.location

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import jp.healthsync.daily.HealthSyncApp
import jp.healthsync.daily.MainActivity
import jp.healthsync.daily.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that stores a balanced-power fix about every five minutes.
 * Fused updates are batched; a timer fills gaps when the provider stays quiet.
 */
class LocationRecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null
    private var callback: LocationCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (application as HealthSyncApp).graph
        if (!graph.locationSettings.isEnabled() || !LocationPermissions.canRecord(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        startUpdates()
        startTicker()
        return START_STICKY
    }

    override fun onDestroy() {
        stopUpdates()
        ticker?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun startInForeground() {
        ensureChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        if (callback != null) return
        if (!LocationPermissions.hasForeground(this)) return
        val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, LOCATION_INTERVAL_MS)
            .setMinUpdateIntervalMillis(LOCATION_MIN_GAP_MS)
            .setMaxUpdateDelayMillis(LOCATION_INTERVAL_MS * 2)
            .setWaitForAccurateLocation(false)
            .build()
        val next = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val store = (application as HealthSyncApp).graph.locationStore
                result.locations.forEach { location ->
                    store.append(location.toPoint())
                }
            }
        }
        callback = next
        try {
            LocationServices.getFusedLocationProviderClient(this)
                .requestLocationUpdates(request, next, Looper.getMainLooper())
        } catch (_: Exception) {
            callback = null
        }
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            val graph = (application as HealthSyncApp).graph
            while (isActive) {
                if (!graph.locationSettings.isEnabled()) {
                    stopSelf()
                    return@launch
                }
                val last = graph.locationStore.lastRecordAt()
                val stale = last == null || System.currentTimeMillis() - last.toEpochMilli() >= LOCATION_INTERVAL_MS
                if (stale) {
                    val point = graph.locationFix.current()
                    if (point != null) graph.locationStore.append(point)
                }
                delay(LOCATION_INTERVAL_MS)
            }
        }
    }

    private fun stopUpdates() {
        val current = callback ?: return
        try {
            LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(current)
        } catch (_: Exception) {
            // Play Services may already be gone.
        }
        callback = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "位置の記録",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "約5分ごとに位置を端末内へ記録します"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val launch = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("位置を記録しています")
            .setContentText("約5分ごと。webhook には送りません。")
            .setContentIntent(launch)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "location-recording"
        const val NOTIFICATION_ID = 42
    }
}
