package jp.healthsync.daily.location

import java.time.LocalDate
import jp.healthsync.daily.sync.SendKind

data class UploadedDayFile(
    val date: LocalDate,
    val fileName: String,
)

data class LocationUploadReport(
    val ok: Boolean,
    val kind: SendKind,
    val uploaded: List<UploadedDayFile>,
    val httpStatus: Int?,
    val driveBody: String?,
    val exceptionMessage: String?,
    val message: String,
) {
    fun screenText(): String {
        if (ok) {
            if (uploaded.isEmpty()) return "アップロードする位置ファイルはありません"
            val names = uploaded.joinToString("、") { "${it.date}（${it.fileName}）" }
            return "アップロードしました: $names"
        }
        val parts = mutableListOf("アップロードに失敗しました")
        if (uploaded.isNotEmpty()) {
            val names = uploaded.joinToString("、") { "${it.date}（${it.fileName}）" }
            parts += "送信済み: $names"
        }
        httpStatus?.let { parts += "HTTP $it" }
        if (!driveBody.isNullOrBlank()) parts += driveBody.replace("\n", " ").trim().take(240)
        if (!exceptionMessage.isNullOrBlank()) parts += exceptionMessage
        return parts.joinToString(" / ")
    }
}
