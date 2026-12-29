package jp.healthsync.daily.location

import android.content.Context
import java.io.IOException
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
    fun uploadPending(now: Instant = Instant.now()): SendKind {
        val pending = planDayUploads(store)
        if (pending.isEmpty()) {
            store.pruneUploaded()
            failedSends.syncLocation(emptyList())
            return SendKind.OK
        }
        failedSends.syncLocation(pending.map { it.date })
        val token = when (val auth = DriveAuth.authorizeBlocking(context)) {
            is DriveAuthResult.Token -> auth.accessToken
            is DriveAuthResult.NeedsConsent -> {
                settings.setDriveConnected(false)
                rememberLocationFailure("Google Drive の再接続が必要です")
                return SendKind.CONFIG
            }
            is DriveAuthResult.Failed -> {
                rememberLocationFailure(auth.message)
                return SendKind.NETWORK
            }
        }
        return try {
            uploadWithToken(token, pending, now)
        } catch (error: DriveHttpException) {
            if (error.status == 401) {
                DriveAuth.clearToken(context, token)
                val retry = DriveAuth.authorizeBlocking(context)
                if (retry is DriveAuthResult.Token) {
                    return try {
                        uploadWithToken(retry.accessToken, pending, now)
                    } catch (retryError: Exception) {
                        fail(retryError)
                    }
                }
                settings.setDriveConnected(false)
                rememberLocationFailure("Google Drive の再接続が必要です")
                SendKind.CONFIG
            } else {
                fail(error)
            }
        } catch (error: Exception) {
            fail(error)
        }
    }

    private fun uploadWithToken(token: String, pending: List<DayUpload>, now: Instant): SendKind {
        val healthFolder = drive.ensureFolder(token, LOCATION_DRIVE_ROOT, DriveClient.ROOT)
        settings.setFolderId("root", healthFolder.id)
        val locationFolder = drive.ensureFolder(token, LOCATION_DRIVE_FOLDER, healthFolder.id)
        settings.setFolderId("location", locationFolder.id)
        for (day in pending) {
            val uploaded = drive.upsertDayFile(
                accessToken = token,
                folderId = locationFolder.id,
                fileName = day.fileName,
                content = day.content,
                knownFileId = settings.fileId(day.date.toString()),
            )
            settings.setFileId(day.date.toString(), uploaded.id)
            store.markUploaded(day.date, now, day.content)
            failedSends.syncLocation(store.daysNeedingUpload())
        }
        settings.setDriveConnected(true)
        store.pruneUploaded()
        failedSends.syncLocation(store.daysNeedingUpload())
        return SendKind.OK
    }

    private fun fail(error: Exception): SendKind {
        val status = (error as? DriveHttpException)?.status
        val message = when (error) {
            is DriveHttpException -> "Drive HTTP ${error.status}"
            else -> error.message ?: "アップロードに失敗しました"
        }
        rememberLocationFailure(message, status)
        return when (error) {
            is DriveHttpException -> httpKind(error.status)
            is IOException -> SendKind.NETWORK
            else -> SendKind.NETWORK
        }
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
