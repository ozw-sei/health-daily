package jp.healthsync.daily.location

import android.content.Context
import java.time.Instant
import jp.healthsync.daily.drive.DriveAuth
import jp.healthsync.daily.drive.DriveAuthResult
import jp.healthsync.daily.drive.DriveClient
import jp.healthsync.daily.drive.DriveHttpException
import jp.healthsync.daily.sync.FailedSendStore
import jp.healthsync.daily.sync.SendKind
import jp.healthsync.daily.sync.httpKind

class LocationUploader(
    private val context: Context,
    private val store: LocationStore,
    private val settings: LocationSettings,
    private val failedSends: FailedSendStore,
    private val drive: DriveClient = DriveClient(),
) {
    private val lock = Any()

    fun uploadPending(now: Instant = Instant.now()): SendKind = uploadPendingReport(now).kind

    fun uploadPendingReport(now: Instant = Instant.now()): LocationUploadReport = synchronized(lock) {
        val pending = planDayUploads(store)
        if (pending.isEmpty()) {
            store.pruneUploaded()
            failedSends.syncLocation(emptyList())
            return LocationUploadReport(
                ok = true,
                kind = SendKind.OK,
                uploaded = emptyList(),
                httpStatus = null,
                driveBody = null,
                exceptionMessage = null,
                message = "アップロードする位置ファイルはありません",
            )
        }
        failedSends.syncLocation(pending.map { it.date })
        val token = when (val auth = DriveAuth.authorizeBlocking(context)) {
            is DriveAuthResult.Token -> auth.accessToken
            is DriveAuthResult.NeedsConsent -> {
                settings.setDriveConnected(false)
                return failReport(
                    kind = SendKind.CONFIG,
                    message = "Google Drive の再接続が必要です",
                )
            }
            is DriveAuthResult.Failed -> {
                return failReport(
                    kind = SendKind.NETWORK,
                    message = auth.message,
                    exceptionMessage = auth.message,
                )
            }
        }
        val uploaded = mutableListOf<UploadedDayFile>()
        return try {
            uploadWithToken(token, pending, now, uploaded)
        } catch (error: DriveHttpException) {
            if (error.status == 401) {
                DriveAuth.clearToken(context, token)
                val retry = DriveAuth.authorizeBlocking(context)
                if (retry is DriveAuthResult.Token) {
                    return try {
                        uploadWithToken(retry.accessToken, pending, now, uploaded)
                    } catch (retryError: Exception) {
                        failReport(retryError, uploaded)
                    }
                }
                settings.setDriveConnected(false)
                failReport(
                    kind = SendKind.CONFIG,
                    message = "Google Drive の再接続が必要です",
                    httpStatus = 401,
                    driveBody = error.body,
                    exceptionMessage = error.message,
                    uploaded = uploaded,
                )
            } else {
                failReport(error, uploaded)
            }
        } catch (error: Exception) {
            failReport(error, uploaded)
        }
    }

    private fun uploadWithToken(
        token: String,
        pending: List<DayUpload>,
        now: Instant,
        uploaded: MutableList<UploadedDayFile>,
    ): LocationUploadReport {
        val healthFolder = drive.ensureFolder(token, LOCATION_DRIVE_ROOT, DriveClient.ROOT)
        settings.setFolderId("root", healthFolder.id)
        val locationFolder = drive.ensureFolder(token, LOCATION_DRIVE_FOLDER, healthFolder.id)
        settings.setFolderId("location", locationFolder.id)
        val already = uploaded.map { it.date }.toSet()
        for (day in pending) {
            if (day.date in already) continue
            val file = drive.upsertDayFile(
                accessToken = token,
                folderId = locationFolder.id,
                fileName = day.fileName,
                content = day.content,
                knownFileId = settings.fileId(day.date.toString()),
            )
            settings.setFileId(day.date.toString(), file.id)
            store.markUploaded(day.date, now, day.content)
            failedSends.syncLocation(store.daysNeedingUpload())
            uploaded += UploadedDayFile(day.date, day.fileName)
        }
        settings.setDriveConnected(true)
        store.pruneUploaded()
        failedSends.syncLocation(store.daysNeedingUpload())
        val report = LocationUploadReport(
            ok = true,
            kind = SendKind.OK,
            uploaded = uploaded,
            httpStatus = null,
            driveBody = null,
            exceptionMessage = null,
            message = "",
        )
        store.recordUploadSuccess(report.screenText())
        return report.copy(message = report.screenText())
    }

    private fun failReport(
        error: Exception,
        uploaded: List<UploadedDayFile> = emptyList(),
    ): LocationUploadReport {
        val http = error as? DriveHttpException
        return failReport(
            kind = when (error) {
                is DriveHttpException -> httpKind(error.status)
                else -> SendKind.NETWORK
            },
            message = error.message ?: "アップロードに失敗しました",
            httpStatus = http?.status,
            driveBody = http?.body,
            exceptionMessage = error.message ?: error.javaClass.simpleName,
            uploaded = uploaded,
        )
    }

    private fun failReport(
        kind: SendKind,
        message: String,
        httpStatus: Int? = null,
        driveBody: String? = null,
        exceptionMessage: String? = null,
        uploaded: List<UploadedDayFile> = emptyList(),
    ): LocationUploadReport {
        val report = LocationUploadReport(
            ok = false,
            kind = kind,
            uploaded = uploaded.toList(),
            httpStatus = httpStatus,
            driveBody = driveBody,
            exceptionMessage = exceptionMessage ?: message,
            message = message,
        )
        rememberLocationFailure(report.screenText(), httpStatus)
        return report.copy(message = report.screenText())
    }

    private fun rememberLocationFailure(message: String, httpStatus: Int? = null) {
        store.recordUploadFailure(message)
        failedSends.syncLocation(
            pendingDates = store.daysNeedingUpload(),
            lastError = message,
            httpStatus = httpStatus,
            bumpAttempts = true,
        )
    }
}
