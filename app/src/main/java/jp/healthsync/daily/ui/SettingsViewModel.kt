package jp.healthsync.daily.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import jp.healthsync.daily.HealthSyncApp
import jp.healthsync.daily.health.HealthAvailability
import jp.healthsync.daily.health.HealthPermissions
import jp.healthsync.daily.location.LocationController
import jp.healthsync.daily.location.LocationPermissions
import jp.healthsync.daily.settings.AuthHeader
import jp.healthsync.daily.settings.SendLogEntry
import jp.healthsync.daily.settings.SyncSettings
import jp.healthsync.daily.summary.TOKYO
import jp.healthsync.daily.sync.SendResult
import jp.healthsync.daily.sync.userMessage
import jp.healthsync.daily.work.LocationUploadScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val webhookUrl: String = "",
    val authHeaderName: String = AuthHeader.DEFAULT_NAME,
    val authHeaderValue: String = "",
    val dirty: Boolean = false,
    val availability: HealthAvailability = HealthAvailability.Unavailable,
    val grantedCount: Int = 0,
    val requestedCount: Int = HealthPermissions.read.size,
    val backgroundGranted: Boolean? = null,
    val sending: Boolean = false,
    val logs: List<SendLogEntry> = emptyList(),
    val banner: String? = null,
    val locationEnabled: Boolean = false,
    val locationForegroundGranted: Boolean = false,
    val locationBackgroundGranted: Boolean = false,
    val lastRecordLabel: String = "まだ記録がありません",
    val lastUploadLabel: String = "まだアップロードしていません",
    val lastUploadDetail: String? = null,
    val driveConnected: Boolean = false,
    val pendingLocationDays: Int = 0,
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = (application as HealthSyncApp).graph
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            loadSettings()
            refreshHealth()
            refreshLocation()
        }
    }

    fun onWebhookChange(value: String) = _state.update { it.copy(webhookUrl = value, dirty = true) }

    fun onHeaderNameChange(value: String) = _state.update { it.copy(authHeaderName = value, dirty = true) }

    fun onHeaderValueChange(value: String) = _state.update { it.copy(authHeaderValue = value, dirty = true) }

    fun dismissBanner() = _state.update { it.copy(banner = null) }

    fun refreshHealth() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { graph.health.snapshot() }
            val logs = withContext(Dispatchers.IO) { graph.settings.logs() }
            _state.update {
                it.copy(
                    availability = snapshot.availability,
                    grantedCount = snapshot.grantedCount,
                    requestedCount = snapshot.requestedCount,
                    backgroundGranted = snapshot.backgroundGranted,
                    logs = logs,
                )
            }
        }
    }

    fun refreshLocation() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { locationSnapshot() }
            _state.update { it.copy(
                locationEnabled = snapshot.locationEnabled,
                locationForegroundGranted = snapshot.locationForegroundGranted,
                locationBackgroundGranted = snapshot.locationBackgroundGranted,
                lastRecordLabel = snapshot.lastRecordLabel,
                lastUploadLabel = snapshot.lastUploadLabel,
                lastUploadDetail = snapshot.lastUploadDetail,
                driveConnected = snapshot.driveConnected,
                pendingLocationDays = snapshot.pendingLocationDays,
            ) }
        }
    }

    fun onPermissionsResult(granted: Set<String>) {
        val count = granted.count { it in HealthPermissions.read }
        _state.update { it.copy(banner = "読み取り権限を $count 件許可しました") }
        refreshHealth()
    }

    fun onLocationPermissionResult() {
        refreshLocation()
    }

    fun locationToggleRequested(): Boolean = graph.locationSettings.isEnabled()

    fun setLocationEnabled(enabled: Boolean) {
        graph.locationSettings.setEnabled(enabled)
        if (enabled) {
            _state.update { it.copy(locationEnabled = true, banner = "位置の記録をオンにしました") }
        } else {
            LocationController.stop(getApplication())
            _state.update { it.copy(locationEnabled = false, banner = "位置の記録をオフにしました") }
        }
        refreshLocation()
    }

    fun startLocationIfReady() {
        val app = getApplication<Application>()
        if (!graph.locationSettings.isEnabled()) return
        if (!LocationPermissions.canRecord(app)) {
            _state.update { it.copy(banner = "位置情報の許可が必要です") }
            refreshLocation()
            return
        }
        LocationController.start(app)
        refreshLocation()
    }

    fun onDriveAuthorized(ok: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { graph.locationSettings.setDriveConnected(ok) }
            _state.update {
                it.copy(
                    driveConnected = ok,
                    banner = if (ok) "Google Drive に接続しました" else "Google Drive の接続が完了しませんでした",
                )
            }
            if (ok) LocationUploadScheduler.enqueueNow(getApplication())
            refreshLocation()
        }
    }

    fun uploadLocationNow() {
        viewModelScope.launch {
            LocationUploadScheduler.enqueueNow(getApplication())
            _state.update { it.copy(banner = "位置ファイルのアップロードを予約しました") }
            refreshLocation()
        }
    }

    fun save() {
        viewModelScope.launch {
            persist()
            _state.update { it.copy(banner = "設定を保存しました") }
        }
    }

    fun sendToday() = sendOne(LocalDate.now(TOKYO))

    fun sendYesterday() = sendOne(LocalDate.now(TOKYO).minusDays(1))

    fun sendLast7Days() {
        viewModelScope.launch {
            if (_state.value.sending) return@launch
            _state.update { it.copy(sending = true, banner = "過去7日を送信しています…") }
            persist()
            val results = withContext(Dispatchers.IO) { graph.coordinator.sendRecentDays(7) }
            val ok = results.count { it is SendResult.Ok }
            val logs = withContext(Dispatchers.IO) { graph.settings.logs() }
            _state.update {
                it.copy(
                    sending = false,
                    logs = logs,
                    banner = "過去7日: 成功 $ok / 失敗 ${results.size - ok}",
                )
            }
        }
    }

    fun permissionsToRequest(): Set<String> = HealthPermissions.requestSet(getApplication())

    private fun sendOne(date: LocalDate) {
        viewModelScope.launch {
            if (_state.value.sending) return@launch
            _state.update { it.copy(sending = true, banner = "$date を送信しています…") }
            persist()
            val result = withContext(Dispatchers.IO) { graph.coordinator.sendDate(date) }
            val logs = withContext(Dispatchers.IO) { graph.settings.logs() }
            _state.update {
                it.copy(sending = false, logs = logs, banner = result.userMessage())
            }
        }
    }

    private suspend fun persist() {
        val current = _state.value
        val settings = SyncSettings(
            webhookUrl = current.webhookUrl.trim(),
            authHeaderName = current.authHeaderName.trim(),
            authHeaderValue = current.authHeaderValue.trim(),
        )
        withContext(Dispatchers.IO) { graph.settings.save(settings) }
        _state.update {
            it.copy(
                webhookUrl = settings.webhookUrl,
                authHeaderName = settings.authHeaderName,
                authHeaderValue = settings.authHeaderValue,
                dirty = false,
            )
        }
    }

    private suspend fun loadSettings() {
        val loaded = withContext(Dispatchers.IO) { graph.settings.load() }
        _state.update { current ->
            if (current.dirty) {
                current
            } else {
                current.copy(
                    webhookUrl = loaded.webhookUrl,
                    authHeaderName = loaded.authHeaderName,
                    authHeaderValue = loaded.authHeaderValue,
                )
            }
        }
    }

    private fun locationSnapshot(): SettingsUiState {
        val app = getApplication<Application>()
        return SettingsUiState(
            locationEnabled = graph.locationSettings.isEnabled(),
            locationForegroundGranted = LocationPermissions.hasForeground(app),
            locationBackgroundGranted = LocationPermissions.hasBackground(app),
            lastRecordLabel = formatInstant(graph.locationStore.lastRecordAt(), "まだ記録がありません"),
            lastUploadLabel = formatInstant(graph.locationStore.lastUploadAt(), "まだアップロードしていません"),
            lastUploadDetail = graph.locationStore.lastUploadDetail(),
            driveConnected = graph.locationSettings.isDriveConnected(),
            pendingLocationDays = graph.locationStore.pendingDayCount(),
        )
    }

    private fun formatInstant(instant: Instant?, empty: String): String {
        if (instant == null) return empty
        val time = OffsetDateTime.ofInstant(instant, TOKYO)
        return DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").format(time) + "（日本時間）"
    }
}
