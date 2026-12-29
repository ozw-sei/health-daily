package jp.healthsync.daily.sync

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import jp.healthsync.daily.summary.TOKYO

/**
 * Durable queue of webhook days and Drive location days that have not succeeded.
 * The file lives in app-private storage and is excluded from backup.
 */
class FailedSendStore(
    private val file: File,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, FILE_NAME))

    private val lock = Any()

    fun list(): List<FailedSend> = synchronized(lock) { readUnlocked() }

    fun healthDates(): List<LocalDate> = healthQueueDates(list())

    fun applyHealthResults(results: List<SendResult>, at: String = nowStamp()) = synchronized(lock) {
        if (results.isEmpty()) return
        writeUnlocked(applyHealthResults(readUnlocked(), results, at))
    }

    fun syncLocation(
        pendingDates: List<LocalDate>,
        lastError: String? = null,
        httpStatus: Int? = null,
        bumpAttempts: Boolean = false,
        at: String = nowStamp(),
    ) = synchronized(lock) {
        writeUnlocked(
            syncLocationQueue(
                current = readUnlocked(),
                pendingDates = pendingDates,
                lastError = lastError,
                httpStatus = httpStatus,
                at = at,
                bumpAttempts = bumpAttempts,
            ),
        )
    }

    private fun readUnlocked(): List<FailedSend> {
        if (!file.exists()) return emptyList()
        return try {
            decodeFailedSends(file.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeUnlocked(entries: List<FailedSend>) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(encodeFailedSends(entries))
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }

    companion object {
        const val FILE_NAME = "failed-sends.txt"

        fun nowStamp(): String =
            OffsetDateTime.now(TOKYO).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }
}
