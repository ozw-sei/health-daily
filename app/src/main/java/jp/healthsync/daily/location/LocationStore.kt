package jp.healthsync.daily.location

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import jp.healthsync.daily.summary.TOKYO

/**
 * Day files live under the app-private directory. Points stay here until Drive
 * confirms the day's file, then uploaded days older than [LOCATION_KEEP_UPLOADED_DAYS]
 * are deleted. Unuploaded days are never pruned.
 */
class LocationStore(
    private val root: File,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "location"))

    private val daysDir = File(root, "days")
    private val stateFile = File(root, "state.txt")
    private val lock = Any()

    fun append(point: LocationPoint): Boolean = synchronized(lock) {
        ensureDirs()
        val date = point.jstDate()
        val existing = readDayUnlocked(date)
        val previous = existing.lastOrNull()
        if (!shouldStorePoint(previous, point)) return false
        dayFile(date).appendText(LocationJsonl.encode(point) + "\n")
        val state = readStateUnlocked()
        writeStateUnlocked(state.copy(lastRecordAt = point.recordedAt.toString()))
        true
    }

    fun readDay(date: LocalDate): List<LocationPoint> = synchronized(lock) {
        readDayUnlocked(date)
    }

    fun dayContent(date: LocalDate): String = synchronized(lock) {
        val file = dayFile(date)
        if (!file.exists()) "" else file.readText()
    }

    fun listDays(): List<LocalDate> = synchronized(lock) {
        listDaysUnlocked()
    }

    fun daysNeedingUpload(): List<LocalDate> = synchronized(lock) {
        val state = readStateUnlocked()
        listDaysUnlocked().filter { date ->
            val content = dayFile(date).takeIf { it.exists() }?.readText().orEmpty()
            if (content.isBlank()) return@filter false
            val uploaded = state.uploaded[date.toString()]
            uploaded == null || uploaded.sha256 != sha256(content)
        }
    }

    fun markUploaded(date: LocalDate, uploadedAt: Instant, content: String) = synchronized(lock) {
        val state = readStateUnlocked()
        val uploaded = state.uploaded.toMutableMap()
        uploaded[date.toString()] = UploadedDay(uploadedAt.toString(), sha256(content))
        writeStateUnlocked(
            state.copy(
                lastUploadAt = uploadedAt.toString(),
                lastUploadDetail = "$date を Drive に保存しました",
                uploaded = uploaded,
            ),
        )
    }

    fun recordUploadFailure(detail: String) = synchronized(lock) {
        val state = readStateUnlocked()
        writeStateUnlocked(state.copy(lastUploadDetail = detail.take(400)))
    }

    fun recordUploadSuccess(detail: String) = synchronized(lock) {
        val state = readStateUnlocked()
        writeStateUnlocked(state.copy(lastUploadDetail = detail.take(400)))
    }

    fun pruneUploaded(today: LocalDate = LocalDate.now(TOKYO)) = synchronized(lock) {
        val cutoff = today.minusDays(LOCATION_KEEP_UPLOADED_DAYS.toLong())
        val state = readStateUnlocked()
        val uploaded = state.uploaded.toMutableMap()
        for (date in listDaysUnlocked()) {
            if (!date.isBefore(cutoff)) continue
            val content = dayFile(date).takeIf { it.exists() }?.readText().orEmpty()
            val meta = uploaded[date.toString()] ?: continue
            if (content.isBlank() || meta.sha256 != sha256(content)) continue
            dayFile(date).delete()
            uploaded.remove(date.toString())
        }
        writeStateUnlocked(state.copy(uploaded = uploaded))
    }

    fun lastRecordAt(): Instant? = synchronized(lock) {
        readStateUnlocked().lastRecordAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }

    fun lastUploadAt(): Instant? = synchronized(lock) {
        readStateUnlocked().lastUploadAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }

    fun lastUploadDetail(): String? = synchronized(lock) {
        readStateUnlocked().lastUploadDetail
    }

    fun pendingDayCount(): Int = daysNeedingUpload().size

    private fun readDayUnlocked(date: LocalDate): List<LocationPoint> {
        val file = dayFile(date)
        if (!file.exists()) return emptyList()
        return LocationJsonl.decodeDay(file.readText())
    }

    private fun listDaysUnlocked(): List<LocalDate> {
        if (!daysDir.isDirectory) return emptyList()
        return daysDir.listFiles()
            ?.mapNotNull { file ->
                val name = file.name
                if (!name.endsWith(".jsonl")) return@mapNotNull null
                runCatching { LocalDate.parse(name.removeSuffix(".jsonl")) }.getOrNull()
            }
            ?.sorted()
            .orEmpty()
    }

    private fun dayFile(date: LocalDate): File = File(daysDir, dayFileName(date))

    private fun ensureDirs() {
        if (!root.exists()) root.mkdirs()
        if (!daysDir.exists()) daysDir.mkdirs()
    }

    private fun readStateUnlocked(): StoreState {
        if (!stateFile.exists()) return StoreState()
        return try {
            val values = mutableMapOf<String, String>()
            val uploaded = mutableMapOf<String, UploadedDay>()
            stateFile.readLines().forEach { line ->
                val split = line.indexOf('=')
                if (split <= 0) return@forEach
                val key = line.substring(0, split)
                val value = line.substring(split + 1)
                if (key.startsWith("uploaded.")) {
                    val date = key.removePrefix("uploaded.")
                    val parts = value.split('|', limit = 2)
                    if (parts.size == 2) uploaded[date] = UploadedDay(parts[0], parts[1])
                } else {
                    values[key] = value
                }
            }
            StoreState(
                lastRecordAt = values["lastRecordAt"]?.takeIf { it.isNotBlank() },
                lastUploadAt = values["lastUploadAt"]?.takeIf { it.isNotBlank() },
                lastUploadDetail = values["lastUploadDetail"]?.takeIf { it.isNotBlank() },
                uploaded = uploaded,
            )
        } catch (_: Exception) {
            StoreState()
        }
    }

    private fun writeStateUnlocked(state: StoreState) {
        ensureDirs()
        val lines = mutableListOf<String>()
        state.lastRecordAt?.let { lines += "lastRecordAt=$it" }
        state.lastUploadAt?.let { lines += "lastUploadAt=$it" }
        state.lastUploadDetail?.let { lines += "lastUploadDetail=${it.replace('\n', ' ')}" }
        state.uploaded.toSortedMap().forEach { (date, meta) ->
            lines += "uploaded.$date=${meta.at}|${meta.sha256}"
        }
        stateFile.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
    }

    private data class UploadedDay(val at: String, val sha256: String)

    private data class StoreState(
        val lastRecordAt: String? = null,
        val lastUploadAt: String? = null,
        val lastUploadDetail: String? = null,
        val uploaded: Map<String, UploadedDay> = emptyMap(),
    )
}

internal fun sha256(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte -> "%02x".format(byte) }
}
