package jp.healthsync.daily.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts recording after reboot or an app update when the toggle is still on. */
class LocationBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        LocationController.sync(context)
    }
}
