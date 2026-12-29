package jp.healthsync.daily.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

data class SyncSettings(
    val webhookUrl: String,
    val authHeaderName: String,
    val authHeaderValue: String,
)

data class SendLogEntry(
    val at: String,
    val date: String,
    val status: Int?,
    val ok: Boolean,
    val detail: String,
)

/**
 * Webhook URL and the auth header live in EncryptedSharedPreferences.
 * Preference keys are AES-256-SIV and values are AES-256-GCM, with an
 * AES-256-GCM master key in the Android Keystore. The header value is never
 * written to the send log.
 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences by lazy { open(context.applicationContext) }

    fun load(): SyncSettings {
        val name = if (prefs.contains(KEY_HEADER_NAME)) {
            prefs.getString(KEY_HEADER_NAME, "").orEmpty()
        } else {
            AuthHeader.DEFAULT_NAME
        }
        return SyncSettings(
            webhookUrl = prefs.getString(KEY_URL, "").orEmpty(),
            authHeaderName = name,
            authHeaderValue = prefs.getString(KEY_HEADER_VALUE, "").orEmpty(),
        )
    }

    fun historyGrantDate(): LocalDate? {
        val raw = prefs.getString(KEY_HISTORY_GRANT, null) ?: return null
        return runCatching { LocalDate.parse(raw) }.getOrNull()
    }

    fun rememberHistoryGrantDate(date: LocalDate) {
        if (prefs.contains(KEY_HISTORY_GRANT)) return
        prefs.edit().putString(KEY_HISTORY_GRANT, date.toString()).commit()
    }

    fun healthSendSucceeded(date: LocalDate): Boolean {
        return prefs.getStringSet(KEY_HEALTH_OK, emptySet()).orEmpty().contains(date.toString())
    }

    fun markHealthSendSucceeded(dates: Collection<LocalDate>) {
        if (dates.isEmpty()) return
        val updated = prefs.getStringSet(KEY_HEALTH_OK, emptySet()).orEmpty().toMutableSet()
        dates.forEach { updated += it.toString() }
        val kept = updated.sorted().takeLast(MAX_HEALTH_OK).toSet()
        prefs.edit().putStringSet(KEY_HEALTH_OK, kept).commit()
    }

    fun save(settings: SyncSettings) {
        prefs.edit()
            .putString(KEY_URL, settings.webhookUrl.trim())
            .putString(KEY_HEADER_NAME, settings.authHeaderName.trim())
            .putString(KEY_HEADER_VALUE, settings.authHeaderValue.trim())
            .commit()
    }

    /** Failure notifications default to on until the user turns them off. */
    fun failureNotificationsEnabled(): Boolean {
        return prefs.getBoolean(KEY_FAILURE_NOTIFY, true)
    }

    fun setFailureNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FAILURE_NOTIFY, enabled).commit()
    }

    fun logs(): List<SendLogEntry> {
        val raw = prefs.getString(KEY_LOG, null) ?: return emptyList()
        val array = JSONArray(raw)
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    SendLogEntry(
                        at = item.optString("at"),
                        date = item.optString("date"),
                        status = if (item.isNull("status")) null else item.optInt("status"),
                        ok = item.optBoolean("ok"),
                        detail = item.optString("detail"),
                    ),
                )
            }
        }
    }

    fun appendLog(entry: SendLogEntry) {
        val updated = listOf(entry) + logs()
        val array = JSONArray()
        updated.take(MAX_LOGS).forEach { item ->
            array.put(
                JSONObject().apply {
                    put("at", item.at)
                    put("date", item.date)
                    put("status", item.status ?: JSONObject.NULL)
                    put("ok", item.ok)
                    put("detail", item.detail.take(MAX_DETAIL))
                },
            )
        }
        prefs.edit().putString(KEY_LOG, array.toString()).commit()
    }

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
        const val FILE_NAME = "health_daily_secure"
        const val KEY_URL = "webhook_url"
        const val KEY_HEADER_NAME = "auth_header_name"
        const val KEY_HEADER_VALUE = "auth_header_value"
        const val KEY_LOG = "send_log"
        const val KEY_HISTORY_GRANT = "history_grant_date"
        const val KEY_HEALTH_OK = "health_send_ok"
        const val KEY_FAILURE_NOTIFY = "failure_notifications"
        const val MAX_HEALTH_OK = 60
        const val MAX_LOGS = 20
        const val MAX_DETAIL = 200
    }
}
