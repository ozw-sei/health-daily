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
import jp.healthsync.daily.notify.FailureNotifier
import jp.healthsync.daily.notify.NotificationPermissions
import jp.healthsync.daily.settings.AuthHeader
import jp.healthsync.daily.settings.SendLogEntry
import jp.healthsync.daily.settings.SyncSettings
import jp.healthsync.daily.summary.TOKYO
import jp.healthsync.daily.sync.DateRangeParse
import jp.healthsync.daily.sync.FailedSend
import jp.healthsync.daily.sync.SendKind
import jp.healthsync.daily.sync.SendResult
import jp.healthsync.daily.sync.parseDateRange
import jp.healthsync.daily.sync.userMessage
import jp.healthsync.daily.work.FailedQueueRetryScheduler
import jp.healthsync.daily.work.LocationUploadWorkStatus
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
    val historyGranted: Boolean? = null,
    val sending: Boolean = false,
    val logs: List<SendLogEntry> = emptyList(),
    val failedSends: List<FailedSend> = emptyList(),
    val rangeStart: String = "",
    val rangeEnd: String = "",
    val banner: String? = null,
    val locationEnabled: Boolean = false,
    val locationForegroundGranted: Boolean = false,
    val locationBackgroundGranted: Boolean = false,
    val lastRecordLabel: String = "まだ記録がありません",
    val lastUploadLabel: String = "まだアップロードしていません",
    val lastUploadDetail: String? = null,
    val driveConnected: Boolean = false,
    val pendingLocationDays: Int = 0,
    val uploadingLocation: Boolean = false,
    val locationUploadResult: String? = null,
    val locationWorkStatus: List<String> = emptyList(),
    val failureNotificationsEnabled: Boolean = true,
    val notificationPermissionGranted: Boolean = true,
    val systemNotificationsEnabled: Boolean = true,
    val notificationStateLabel: String = "",
    val needsNotificationRuntimePermission: Boolean = false,
    val scrollToFailedQueue: Boolean = false,
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = (application as HealthSyncApp).graph
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        val today = LocalDate.now(TOKYO)
        _state.update {
            it.copy(
                rangeStart = today.minusDays(20).toString(),
                rangeEnd = today.minusDays(1).toString(),
            )
        }
        viewModelScope.launch {
            loadSettings()
            refreshHealth()
            refreshLocation()
            refreshNotifications()
        }
    }

    fun onWebhookChange(value: String) = _state.update { it.copy(webhookUrl = value, dirty = true) }

    fun onHeaderNameChange(value: String) = _state.update { it.copy(authHeaderName = value, dirty = true) }

    fun onHeaderValueChange(value: String) = _state.update { it.copy(authHeaderValue = value, dirty = true) }

    fun onRangeStartChange(value: String) = _state.update { it.copy(rangeStart = value) }

    fun onRangeEndChange(value: String) = _state.update { it.copy(rangeEnd = value) }

    fun dismissBanner() = _state.update { it.copy(banner = null) }

    fun refreshHealth() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { graph.health.snapshot() }
            val logs = withContext(Dispatchers.IO) { graph.settings.logs() }
            val failed = withContext(Dispatchers.IO) { currentQueue() }
            _state.update {
                it.copy(
                    availability = snapshot.availability,
                    grantedCount = snapshot.grantedCount,
                    requestedCount = snapshot.requestedCount,
                    backgroundGranted = snapshot.backgroundGranted,
                    historyGranted = snapshot.historyGranted,
                    logs = logs,
                    failedSends = failed,
                )
            }
        }
    }

    fun refreshNotifications() {
        val app = getApplication<Application>()
        _state.update {
            it.copy(
                failureNotificationsEnabled = graph.settings.failureNotificationsEnabled(),
                notificationPermissionGranted = NotificationPermissions.hasPostPermission(app),
                systemNotificationsEnabled = NotificationPermissions.areEnabled(app),
                notificationStateLabel = NotificationPermissions.stateLabel(app),
                needsNotificationRuntimePermission = NotificationPermissions.needsRuntimePermission(),
            )
        }
    }

    fun setFailureNotificationsEnabled(enabled: Boolean) {
        graph.settings.setFailureNotificationsEnabled(enabled)
        if (!enabled) {
            FailureNotifier.clearAll(getApplication())
        } else {
            FailureNotifier.syncSettled(getApplication())
        }
        _state.update {
            it.copy(
                failureNotificationsEnabled = enabled,
                banner = if (enabled) "失敗の通知をオンにしました" else "失敗の通知をオフにしました",
            )
        }
        refreshNotifications()
    }

    fun onNotificationPermissionResult() {
        refreshNotifications()
        if (graph.settings.failureNotificationsEnabled()) {
            FailureNotifier.syncSettled(getApplication())
        }
    }

    fun requestScrollToFailedQueue() {
        _state.update { it.copy(scrollToFailedQueue = true) }
    }

    fun onFailedQueueShown() {
        _state.update { it.copy(scrollToFailedQueue = false) }
    }

    fun refreshLocation() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { locationSnapshot() }
            val failed = withContext(Dispatchers.IO) { currentQueue() }
            _state.update { current ->
                current.copy(
                    locationEnabled = snapshot.locationEnabled,
                    locationForegroundGranted = snapshot.locationForegroundGranted,
                    locationBackgroundGranted = snapshot.locationBackgroundGranted,
                    lastRecordLabel = snapshot.lastRecordLabel,
                    lastUploadLabel = snapshot.lastUploadLabel,
                    lastUploadDetail = snapshot.lastUploadDetail,
                    driveConnected = snapshot.driveConnected,
                    pendingLocationDays = snapshot.pendingLocationDays,
                    locationWorkStatus = snapshot.locationWorkStatus,
                    failedSends = failed,
                )
            }
        }
    }

    fun onPermissionsResult(granted: Set<String>) {
        val count = granted.count { it in HealthPermissions.read }
        if (count > 0) {
            graph.settings.rememberHistoryGrantDate(LocalDate.now(TOKYO))
        }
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
            if (ok) uploadLocationNow()
            refreshLocation()
        }
    }

    fun uploadLocationNow() {
        viewModelScope.launch {
            if (_state.value.uploadingLocation) return@launch
            _state.update {
                it.copy(
                    uploadingLocation = true,
                    locationUploadResult = "位置ファイルをアップロードしています…",
                    banner = "位置ファイルをアップロードしています…",
                )
            }
            val report = withContext(Dispatchers.IO) { graph.locationUploader.uploadPendingReport() }
            val work = withContext(Dispatchers.IO) {
                LocationUploadWorkStatus.read(getApplication(), graph.locationStore.lastUploadDetail())
                    .map { it.screenText() }
            }
            val failed = withContext(Dispatchers.IO) { currentQueue() }
            _state.update {
                it.copy(
                    uploadingLocation = false,
                    locationUploadResult = report.screenText(),
                    locationWorkStatus = work,
                    failedSends = failed,
                    banner = report.screenText(),
                )
            }
            if (!report.ok) {
                FailedQueueRetryScheduler.enqueue(getApplication())
            }
            FailureNotifier.syncSettled(getApplication())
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
            finishSend(results, "過去7日: 成功 ${results.count { it is SendResult.Ok }} / 失敗 ${results.count { it !is SendResult.Ok }}")
        }
    }

    fun sendDateRange() {
        viewModelScope.launch {
            if (_state.value.sending) return@launch
            val today = LocalDate.now(TOKYO)
            when (val parsed = parseDateRange(_state.value.rangeStart, _state.value.rangeEnd, today)) {
                is DateRangeParse.Invalid -> {
                    _state.update { it.copy(banner = parsed.message) }
                }
                is DateRangeParse.Ok -> {
                    _state.update {
                        it.copy(sending = true, banner = "${parsed.start}〜${parsed.end} を再送しています…")
                    }
                    persist()
                    val results = withContext(Dispatchers.IO) {
                        graph.coordinator.sendDateRange(parsed.start, parsed.end, today)
                    }
                    val ok = results.count { it is SendResult.Ok }
                    finishSend(results, "${parsed.start}〜${parsed.end}: 成功 $ok / 失敗 ${results.size - ok}")
                }
            }
        }
    }

    fun retryFailedSends() {
        viewModelScope.launch {
            if (_state.value.sending) return@launch
            _state.update { it.copy(sending = true, banner = "失敗分をまとめて再送しています…") }
            persist()
            val health = withContext(Dispatchers.IO) { graph.coordinator.sendQueuedHealth() }
            val locationKind = withContext(Dispatchers.IO) {
                if (graph.locationStore.daysNeedingUpload().isEmpty()) {
                    graph.failedSends.syncLocation(emptyList())
                    SendKind.OK
                } else {
                    graph.locationUploader.uploadPending()
                }
            }
            val logs = withContext(Dispatchers.IO) { graph.settings.logs() }
            val failed = withContext(Dispatchers.IO) { currentQueue() }
            val healthOk = health.count { it is SendResult.Ok }
            val locationLabel = if (locationKind == SendKind.OK) "位置は完了" else "位置は未完了"
            _state.update {
                it.copy(
                    sending = false,
                    logs = logs,
                    failedSends = failed,
                    banner = "再送: ヘルス成功 $healthOk / ${health.size}、$locationLabel",
                )
            }
            scheduleQueueRetryIfNeeded()
            FailureNotifier.syncSettled(getApplication())
            refreshLocation()
        }
    }

    fun permissionsToRequest(): Set<String> = HealthPermissions.requestSet(getApplication())

    private fun sendOne(date: LocalDate) {
        viewModelScope.launch {
            if (_state.value.sending) return@launch
            _state.update { it.copy(sending = true, banner = "$date を送信しています…") }
            persist()
            val result = withContext(Dispatchers.IO) { graph.coordinator.sendDate(date) }
            finishSend(listOf(result), result.userMessage())
        }
    }

    private suspend fun finishSend(results: List<SendResult>, banner: String) {
        val logs = withContext(Dispatchers.IO) { graph.settings.logs() }
        val failed = withContext(Dispatchers.IO) { currentQueue() }
        _state.update {
            it.copy(sending = false, logs = logs, failedSends = failed, banner = banner)
        }
        scheduleQueueRetryIfNeeded()
        FailureNotifier.syncSettled(getApplication())
    }

    private fun scheduleQueueRetryIfNeeded() {
        if (graph.failedSends.list().isNotEmpty() || graph.locationStore.daysNeedingUpload().isNotEmpty()) {
            FailedQueueRetryScheduler.enqueue(getApplication())
        }
    }

    private fun currentQueue(): List<FailedSend> {
        graph.failedSends.syncLocation(graph.locationStore.daysNeedingUpload())
        return graph.failedSends.list()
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
        val lastError = graph.locationStore.lastUploadDetail()
        return SettingsUiState(
            locationEnabled = graph.locationSettings.isEnabled(),
            locationForegroundGranted = LocationPermissions.hasForeground(app),
            locationBackgroundGranted = LocationPermissions.hasBackground(app),
            lastRecordLabel = formatInstant(graph.locationStore.lastRecordAt(), "まだ記録がありません"),
            lastUploadLabel = formatInstant(graph.locationStore.lastUploadAt(), "まだアップロードしていません"),
            lastUploadDetail = lastError,
            driveConnected = graph.locationSettings.isDriveConnected(),
            pendingLocationDays = graph.locationStore.pendingDayCount(),
            locationWorkStatus = LocationUploadWorkStatus.read(app, lastError).map { it.screenText() },
        )
    }

    private fun formatInstant(instant: Instant?, empty: String): String {
        if (instant == null) return empty
        val time = OffsetDateTime.ofInstant(instant, TOKYO)
        return DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").format(time) + "（日本時間）"
    }
}
