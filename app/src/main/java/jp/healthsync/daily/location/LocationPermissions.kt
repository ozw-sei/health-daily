package jp.healthsync.daily.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

object LocationPermissions {
    fun foreground(): Array<String> = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    fun hasForeground(context: Context): Boolean {
        return foreground().any { granted(context, it) }
    }

    fun hasFine(context: Context): Boolean = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasBackground(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return hasForeground(context)
        return granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }

    fun needsNotificationPermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun hasNotifications(context: Context): Boolean {
        if (!needsNotificationPermission()) return true
        return granted(context, Manifest.permission.POST_NOTIFICATIONS)
    }

    fun canRecord(context: Context): Boolean = hasForeground(context)

    private fun granted(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
