package jp.healthsync.daily.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import jp.healthsync.daily.health.HealthAvailability
import jp.healthsync.daily.settings.SendLogEntry
import jp.healthsync.daily.summary.TOKYO
import jp.healthsync.daily.summary.describeNextSync
import jp.healthsync.daily.sync.FailedSend
import jp.healthsync.daily.sync.FailedSendKind

@Composable
fun SettingsRoute(
    viewModel: SettingsViewModel,
    onRequestPermissions: () -> Unit,
    onInstallHealthConnect: () -> Unit,
    onLocationToggle: (Boolean) -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onConnectDrive: () -> Unit,
    onUploadNow: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onFailureNotifyToggle: (Boolean) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.banner) {
        val message = state.banner ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        viewModel.dismissBanner()
    }
    HealthDailyTheme {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            SettingsScreen(
                state = state,
                onWebhookChange = viewModel::onWebhookChange,
                onHeaderNameChange = viewModel::onHeaderNameChange,
                onHeaderValueChange = viewModel::onHeaderValueChange,
                onSave = viewModel::save,
                onSendToday = viewModel::sendToday,
                onSendYesterday = viewModel::sendYesterday,
                onSendWeek = viewModel::sendLast7Days,
                onRangeStartChange = viewModel::onRangeStartChange,
                onRangeEndChange = viewModel::onRangeEndChange,
                onSendRange = viewModel::sendDateRange,
                onRetryFailed = viewModel::retryFailedSends,
                onRequestPermissions = onRequestPermissions,
                onInstallHealthConnect = onInstallHealthConnect,
                onLocationToggle = onLocationToggle,
                onRequestBackgroundLocation = onRequestBackgroundLocation,
                onConnectDrive = onConnectDrive,
                onUploadNow = onUploadNow,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onFailureNotifyToggle = onFailureNotifyToggle,
                onFailedQueueShown = viewModel::onFailedQueueShown,
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
            )
        }
    }
}

@Composable
private fun SettingsScreen(
    state: SettingsUiState,
    onWebhookChange: (String) -> Unit,
    onHeaderNameChange: (String) -> Unit,
    onHeaderValueChange: (String) -> Unit,
    onSave: () -> Unit,
    onSendToday: () -> Unit,
    onSendYesterday: () -> Unit,
    onSendWeek: () -> Unit,
    onRangeStartChange: (String) -> Unit,
    onRangeEndChange: (String) -> Unit,
    onSendRange: () -> Unit,
    onRetryFailed: () -> Unit,
    onRequestPermissions: () -> Unit,
    onInstallHealthConnect: () -> Unit,
    onLocationToggle: (Boolean) -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onConnectDrive: () -> Unit,
    onUploadNow: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onFailureNotifyToggle: (Boolean) -> Unit,
    onFailedQueueShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val failedQueueRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(state.scrollToFailedQueue) {
        if (!state.scrollToFailedQueue) return@LaunchedEffect
        failedQueueRequester.bringIntoView()
        onFailedQueueShown()
    }
    Column(
        modifier = modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("日次ヘルス", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Fitbit、Pixel Watch、asken、MyFitnessPal、EufyLife が Health Connect に書いた今日の記録を、1日1回 JSON で webhook に送ります。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HealthCard(state, onRequestPermissions, onInstallHealthConnect)
            NotificationCard(
                state = state,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onFailureNotifyToggle = onFailureNotifyToggle,
            )
            LocationCard(
                state = state,
                onLocationToggle = onLocationToggle,
                onRequestBackgroundLocation = onRequestBackgroundLocation,
                onConnectDrive = onConnectDrive,
                onUploadNow = onUploadNow,
            )
            WebhookCard(
                state = state,
                onWebhookChange = onWebhookChange,
                onHeaderNameChange = onHeaderNameChange,
                onHeaderValueChange = onHeaderValueChange,
                onSave = onSave,
            )
            SendCard(
                state = state,
                onSendToday = onSendToday,
                onSendYesterday = onSendYesterday,
                onSendWeek = onSendWeek,
                onRangeStartChange = onRangeStartChange,
                onRangeEndChange = onRangeEndChange,
                onSendRange = onSendRange,
                onRetryFailed = onRetryFailed,
            )
            FailedQueueCard(
                entries = state.failedSends,
                modifier = Modifier.bringIntoViewRequester(failedQueueRequester),
            )
            LogCard(state.logs)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun HealthCard(
    state: SettingsUiState,
    onRequestPermissions: () -> Unit,
    onInstallHealthConnect: () -> Unit,
) {
    SectionCard(title = "Health Connect") {
        Text(availabilityText(state.availability), style = MaterialTheme.typography.bodyLarge)
        Text(
            "読み取り許可 ${state.grantedCount} / ${state.requestedCount}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            backgroundText(state.backgroundGranted),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            historyText(state.historyGranted),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "許可されなかった種類は送らず、JSON では null になります。21:00 の自動送信にはバックグラウンド読み取りが必要です。30日より前の再送には履歴の読み取りが必要です。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.availability == HealthAvailability.Available) {
            Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) {
                Text("権限をリクエスト")
            }
        } else if (state.availability == HealthAvailability.UpdateRequired) {
            Button(onClick = onInstallHealthConnect, modifier = Modifier.fillMaxWidth()) {
                Text("Health Connect をインストールまたは更新")
            }
        }
    }
}

@Composable
private fun NotificationCard(
    state: SettingsUiState,
    onRequestNotificationPermission: () -> Unit,
    onFailureNotifyToggle: (Boolean) -> Unit,
) {
    SectionCard(title = "失敗の通知") {
        Text(
            "ヘルス送信や位置の Drive アップロードが、再試行を使い切るか設定エラーで止まったときに端末へ知らせます。途中の再試行では出しません。通知をタップすると失敗した送信の一覧が開きます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(state.notificationStateLabel, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("失敗を通知する", style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = state.failureNotificationsEnabled,
                onCheckedChange = onFailureNotifyToggle,
            )
        }
        if (state.needsNotificationRuntimePermission && !state.notificationPermissionGranted) {
            Button(onClick = onRequestNotificationPermission, modifier = Modifier.fillMaxWidth()) {
                Text("通知を許可")
            }
        } else if (!state.systemNotificationsEnabled) {
            Text(
                "端末の設定でこのアプリの通知をオンにしてください。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LocationCard(
    state: SettingsUiState,
    onLocationToggle: (Boolean) -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onConnectDrive: () -> Unit,
    onUploadNow: () -> Unit,
) {
    SectionCard(title = "位置の記録") {
        Text(
            "約5分ごとに端末内へ位置を残し、約3時間ごとに自分の Google Drive の health-daily/location/ へ、日本時間の日付ごとの JSONL を上げます。webhook には送りません。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("位置を記録する", style = MaterialTheme.typography.bodyLarge)
            Switch(checked = state.locationEnabled, onCheckedChange = onLocationToggle)
        }
        Text(
            if (state.locationForegroundGranted) "位置情報: 許可済み" else "位置情報: 未許可",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            if (state.locationBackgroundGranted) {
                "バックグラウンド位置: 許可済み"
            } else {
                "バックグラウンド位置: 未許可（常に許可が必要です）"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("最終記録: ${state.lastRecordLabel}", style = MaterialTheme.typography.bodyMedium)
        Text("最終アップロード: ${state.lastUploadLabel}", style = MaterialTheme.typography.bodyMedium)
        if (!state.lastUploadDetail.isNullOrBlank()) {
            Text(
                state.lastUploadDetail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "未アップロードの日: ${state.pendingLocationDays}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.locationWorkStatus.forEach { line ->
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!state.locationUploadResult.isNullOrBlank()) {
            Text(
                state.locationUploadResult,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
        if (state.uploadingLocation) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Text(
            if (state.driveConnected) "Google Drive: 接続済み" else "Google Drive: 未接続",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (state.locationEnabled && !state.locationBackgroundGranted) {
            OutlinedButton(onClick = onRequestBackgroundLocation, modifier = Modifier.fillMaxWidth()) {
                Text("位置情報を常に許可する")
            }
        }
        Button(onClick = onConnectDrive, modifier = Modifier.fillMaxWidth()) {
            Text("Google Drive に接続")
        }
        OutlinedButton(
            onClick = onUploadNow,
            enabled = !state.uploadingLocation,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("今すぐアップロード")
        }
    }
}

@Composable
private fun WebhookCard(
    state: SettingsUiState,
    onWebhookChange: (String) -> Unit,
    onHeaderNameChange: (String) -> Unit,
    onHeaderValueChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    var reveal by remember { mutableStateOf(false) }
    SectionCard(title = "送信先") {
        OutlinedTextField(
            value = state.webhookUrl,
            onValueChange = onWebhookChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Webhook URL") },
            placeholder = { Text("https://example.com/hooks/health") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            value = state.authHeaderName,
            onValueChange = onHeaderNameChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("認証ヘッダー名") },
            supportingText = {
                Text("初期値は Authorization です。受信側が別の名前を指定したときだけ変えてください。")
            },
            singleLine = true,
        )
        OutlinedTextField(
            value = state.authHeaderValue,
            onValueChange = onHeaderValueChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("認証ヘッダー値") },
            placeholder = { Text("受信側が渡した文字列をそのまま貼り付け") },
            supportingText = {
                Text("Bearer などの接頭辞も含め、渡された値を加工せずに送ります。空ならヘッダー自体を付けません。端末内では暗号化して保存します。")
            },
            singleLine = true,
            visualTransformation = if (reveal) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                TextButton(onClick = { reveal = !reveal }) {
                    Text(if (reveal) "隠す" else "表示")
                }
            },
        )
        Button(onClick = onSave, enabled = !state.sending, modifier = Modifier.fillMaxWidth()) {
            Text("設定を保存")
        }
    }
}

@Composable
private fun SendCard(
    state: SettingsUiState,
    onSendToday: () -> Unit,
    onSendYesterday: () -> Unit,
    onSendWeek: () -> Unit,
    onRangeStartChange: (String) -> Unit,
    onRangeEndChange: (String) -> Unit,
    onSendRange: () -> Unit,
    onRetryFailed: () -> Unit,
) {
    val sending = state.sending
    SectionCard(title = "送信") {
        Text(
            "自動送信は ${describeNextSync(java.time.ZonedDateTime.now(TOKYO))} 頃です。圏外のときは接続後に送られ、サーバーエラーは間隔を空けて再試行します。失敗した日は成功するまでキューに残します。複数日は最大3日ずつ、古い日から順に送ります。ボタンは保存してから送ります。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (sending) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Button(onClick = onSendToday, enabled = !sending, modifier = Modifier.fillMaxWidth()) {
            Text("今日を今すぐ送信")
        }
        OutlinedButton(onClick = onSendYesterday, enabled = !sending, modifier = Modifier.fillMaxWidth()) {
            Text("昨日を送信")
        }
        OutlinedButton(onClick = onSendWeek, enabled = !sending, modifier = Modifier.fillMaxWidth()) {
            Text("過去7日を送信")
        }
        OutlinedTextField(
            value = state.rangeStart,
            onValueChange = onRangeStartChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("再送の開始日") },
            placeholder = { Text("2026-12-09") },
            singleLine = true,
        )
        OutlinedTextField(
            value = state.rangeEnd,
            onValueChange = onRangeEndChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("再送の終了日") },
            placeholder = { Text("2026-12-28") },
            singleLine = true,
        )
        OutlinedButton(onClick = onSendRange, enabled = !sending, modifier = Modifier.fillMaxWidth()) {
            Text("この期間のヘルスを再送")
        }
        Button(onClick = onRetryFailed, enabled = !sending, modifier = Modifier.fillMaxWidth()) {
            Text("失敗分をまとめて再送")
        }
    }
}

@Composable
private fun FailedQueueCard(entries: List<FailedSend>, modifier: Modifier = Modifier) {
    SectionCard(title = "失敗した送信", modifier = modifier) {
        if (entries.isEmpty()) {
            Text(
                "未送信の失敗はありません。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                "成功するまで残します。最後のエラーを見て、原因を直してからまとめて再送できます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            entries.forEachIndexed { index, entry ->
                if (index > 0) HorizontalDivider()
                FailedQueueRow(entry)
            }
        }
    }
}

@Composable
private fun FailedQueueRow(entry: FailedSend) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (entry.kind == FailedSendKind.HEALTH) "ヘルス ${entry.date}" else "位置 ${entry.date}",
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                entry.httpStatus?.let { "HTTP $it" } ?: "失敗",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text(
            entry.lastError,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "試行 ${entry.attempts} 回",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LogCard(logs: List<SendLogEntry>) {
    SectionCard(title = "最近の送信") {
        if (logs.isEmpty()) {
            Text(
                "まだ送信履歴がありません。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            logs.forEachIndexed { index, entry ->
                if (index > 0) HorizontalDivider()
                LogRow(entry)
            }
        }
    }
}

@Composable
private fun LogRow(entry: SendLogEntry) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(formatLogTime(entry.at), style = MaterialTheme.typography.labelLarge)
            Text(
                statusLabel(entry),
                style = MaterialTheme.typography.labelLarge,
                color = if (entry.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        Text(
            entry.detail,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

private fun availabilityText(availability: HealthAvailability): String = when (availability) {
    HealthAvailability.Available -> "Health Connect は利用できます"
    HealthAvailability.UpdateRequired -> "Health Connect のインストールまたは更新が必要です"
    HealthAvailability.Unavailable -> "この端末では Health Connect を利用できません"
}

private fun backgroundText(granted: Boolean?): String = when (granted) {
    true -> "バックグラウンド読み取り: 許可済み"
    false -> "バックグラウンド読み取り: 未許可"
    null -> "バックグラウンド読み取り: この端末では確認できません"
}

private fun historyText(granted: Boolean?): String = when (granted) {
    true -> "履歴の読み取り: 許可済み"
    false -> "履歴の読み取り: 未許可（30日より前は再送できません）"
    null -> "履歴の読み取り: この端末では確認できません"
}

private fun statusLabel(entry: SendLogEntry): String {
    val code = entry.status?.toString() ?: "—"
    return if (entry.ok) "HTTP $code" else "失敗 $code"
}

private fun formatLogTime(iso: String): String {
    return try {
        val time = OffsetDateTime.parse(iso).atZoneSameInstant(TOKYO)
        DateTimeFormatter.ofPattern("MM/dd HH:mm").format(time)
    } catch (_: Exception) {
        iso
    }
}
