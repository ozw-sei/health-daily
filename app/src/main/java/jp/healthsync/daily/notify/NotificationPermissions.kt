package jp.healthsync.daily.notify

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object NotificationPermissions {
    fun needsRuntimePermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun hasPostPermission(context: Context): Boolean {
        if (!needsRuntimePermission()) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun areEnabled(context: Context): Boolean {
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun canPost(context: Context): Boolean = hasPostPermission(context) && areEnabled(context)

    fun stateLabel(context: Context): String {
        if (!needsRuntimePermission()) {
            return if (areEnabled(context)) {
                "通知: この Android では実行時の許可は不要です（通知は有効）"
            } else {
                "通知: 端末の設定でこのアプリの通知がオフです"
            }
        }
        return when {
            !hasPostPermission(context) -> "通知: 未許可"
            !areEnabled(context) -> "通知: 許可済みですが、端末の設定でオフです"
            else -> "通知: 許可済み"
        }
    }
}
