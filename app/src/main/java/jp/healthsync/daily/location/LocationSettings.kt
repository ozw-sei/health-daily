package jp.healthsync.daily.location

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * Location recording flags. Drive tokens are never stored; Play Services issues
 * a short-lived access token at upload time.
 */
class LocationSettings(context: Context) {
    private val prefs: SharedPreferences by lazy { open(context.applicationContext) }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).commit()
    }

    fun isDriveConnected(): Boolean = prefs.getBoolean(KEY_DRIVE, false)

    fun setDriveConnected(connected: Boolean) {
        prefs.edit().putBoolean(KEY_DRIVE, connected).commit()
    }

    fun folderId(kind: String): String? = prefs.getString(folderKey(kind), null)?.takeIf { it.isNotBlank() }

    fun setFolderId(kind: String, id: String) {
        prefs.edit().putString(folderKey(kind), id).commit()
    }

    fun fileId(date: String): String? = prefs.getString(fileKey(date), null)?.takeIf { it.isNotBlank() }

    fun setFileId(date: String, id: String) {
        prefs.edit().putString(fileKey(date), id).commit()
    }

    private fun folderKey(kind: String) = "folder_$kind"

    private fun fileKey(date: String) = "file_$date"

    private fun open(context: Context): SharedPreferences {
        val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        return EncryptedSharedPreferences.create(
            FILE_NAME,
            masterKeyAlias,
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private companion object {
        const val FILE_NAME = "health_daily_location"
        const val KEY_ENABLED = "enabled"
        const val KEY_DRIVE = "drive_connected"
    }
}
