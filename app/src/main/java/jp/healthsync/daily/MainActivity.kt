package jp.healthsync.daily

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.health.connect.client.PermissionController
import com.google.android.gms.auth.api.identity.Identity
import jp.healthsync.daily.drive.DriveAuth
import jp.healthsync.daily.drive.DriveAuthResult
import jp.healthsync.daily.location.LocationPermissions
import jp.healthsync.daily.notify.FailureNotifier
import jp.healthsync.daily.notify.NotificationPermissions
import jp.healthsync.daily.ui.SettingsRoute
import jp.healthsync.daily.ui.SettingsViewModel
import jp.healthsync.daily.work.FailedQueueRetryScheduler

class MainActivity : ComponentActivity() {
    private val viewModel: SettingsViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted ->
        viewModel.onPermissionsResult(granted)
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onLocationPermissionResult()
        continueLocationSetup()
    }

    private val backgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.onLocationPermissionResult()
        continueLocationSetup()
    }

    private val notificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.onLocationPermissionResult()
        continueLocationSetup()
    }

    private val failureNotificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.onNotificationPermissionResult()
    }

    private val driveAuthLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        try {
            val result = Identity.getAuthorizationClient(this)
                .getAuthorizationResultFromIntent(activityResult.data)
            viewModel.onDriveAuthorized(DriveAuth.interpret(result) is DriveAuthResult.Token)
        } catch (_: Exception) {
            viewModel.onDriveAuthorized(false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SettingsRoute(
                viewModel = viewModel,
                onRequestPermissions = {
                    val permissions = viewModel.permissionsToRequest()
                    if (permissions.isEmpty()) {
                        openHealthConnect()
                    } else {
                        permissionLauncher.launch(permissions)
                    }
                },
                onInstallHealthConnect = { openHealthConnect() },
                onLocationToggle = { enabled ->
                    if (enabled) {
                        viewModel.setLocationEnabled(true)
                        continueLocationSetup()
                    } else {
                        viewModel.setLocationEnabled(false)
                    }
                },
                onRequestBackgroundLocation = { requestBackgroundLocation() },
                onConnectDrive = { connectDrive() },
                onUploadNow = { viewModel.uploadLocationNow() },
                onRequestNotificationPermission = { requestFailureNotificationPermission() },
                onFailureNotifyToggle = { enabled -> onFailureNotifyToggle(enabled) },
            )
        }
        handleLaunchIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshHealth()
        viewModel.refreshLocation()
        viewModel.refreshNotifications()
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val showQueue = intent.getBooleanExtra(FailureNotifier.EXTRA_SHOW_FAILED_QUEUE, false) ||
            intent.action == FailureNotifier.ACTION_SHOW_FAILED_QUEUE ||
            intent.action == FailureNotifier.ACTION_RETRY_FAILED
        val retry = intent.getBooleanExtra(FailureNotifier.EXTRA_RETRY_FAILED, false) ||
            intent.action == FailureNotifier.ACTION_RETRY_FAILED
        if (showQueue) viewModel.requestScrollToFailedQueue()
        if (retry) FailedQueueRetryScheduler.enqueueReplace(this)
        intent.removeExtra(FailureNotifier.EXTRA_SHOW_FAILED_QUEUE)
        intent.removeExtra(FailureNotifier.EXTRA_RETRY_FAILED)
        intent.action = Intent.ACTION_MAIN
    }

    private fun onFailureNotifyToggle(enabled: Boolean) {
        viewModel.setFailureNotificationsEnabled(enabled)
        if (enabled) requestFailureNotificationPermission()
    }

    private fun requestFailureNotificationPermission() {
        if (!NotificationPermissions.needsRuntimePermission()) {
            viewModel.onNotificationPermissionResult()
            return
        }
        if (NotificationPermissions.hasPostPermission(this)) {
            viewModel.onNotificationPermissionResult()
            return
        }
        failureNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun continueLocationSetup() {
        if (!viewModel.locationToggleRequested()) return
        if (!LocationPermissions.hasForeground(this)) {
            locationPermissionLauncher.launch(LocationPermissions.foreground())
            return
        }
        if (LocationPermissions.needsNotificationPermission() && !LocationPermissions.hasNotifications(this)) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !LocationPermissions.hasBackground(this)) {
            requestBackgroundLocation()
        }
        viewModel.startLocationIfReady()
    }

    private fun requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (LocationPermissions.hasBackground(this)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                },
            )
        } else {
            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    private fun connectDrive() {
        Identity.getAuthorizationClient(this)
            .authorize(DriveAuth.request())
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pending = result.pendingIntent ?: return@addOnSuccessListener
                    driveAuthLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    viewModel.onDriveAuthorized(!result.accessToken.isNullOrBlank())
                }
            }
            .addOnFailureListener {
                viewModel.onDriveAuthorized(false)
            }
    }

    private fun openHealthConnect() {
        val market = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse(
                "market://details?id=com.google.android.apps.healthdata&url=healthconnect%3A%2F%2Fonboarding",
            )
            setPackage("com.android.vending")
        }
        try {
            startActivity(market)
        } catch (_: ActivityNotFoundException) {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"),
                ),
            )
        }
    }
}
