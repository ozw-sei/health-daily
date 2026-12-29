package jp.healthsync.daily.location

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import jp.healthsync.daily.summary.TOKYO

/** Target gap between stored points. The fused provider may deliver a little earlier or later. */
const val LOCATION_INTERVAL_MS = 5 * 60 * 1000L

/** Drop a new fix when the previous stored point is newer than this. */
const val LOCATION_MIN_GAP_MS = 4 * 60 * 1000L

/** Upload cadence. WorkManager may delay this under Doze. */
const val LOCATION_UPLOAD_INTERVAL_HOURS = 3L

/** Keep uploaded day files on the device this many JST days after the day ends. */
const val LOCATION_KEEP_UPLOADED_DAYS = 14

const val LOCATION_DRIVE_ROOT = "health-daily"
const val LOCATION_DRIVE_FOLDER = "location"
const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

data class LocationPoint(
    val recordedAt: Instant,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Double?,
    val provider: String?,
    val speedMps: Double?,
) {
    fun jstDate(): LocalDate = recordedAt.atZone(TOKYO).toLocalDate()

    fun timestampJst(): String =
        OffsetDateTime.ofInstant(recordedAt, TOKYO).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
}

data class LocationStatus(
    val enabled: Boolean,
    val lastRecordAt: Instant?,
    val lastUploadAt: Instant?,
    val lastUploadDetail: String?,
    val driveConnected: Boolean,
    val pendingDays: Int,
)

fun shouldStorePoint(previous: LocationPoint?, candidate: LocationPoint): Boolean {
    if (previous == null) return true
    val gap = Duration.between(previous.recordedAt, candidate.recordedAt)
    return gap.toMillis() >= LOCATION_MIN_GAP_MS
}

fun dayFileName(date: LocalDate): String = "$date.jsonl"
