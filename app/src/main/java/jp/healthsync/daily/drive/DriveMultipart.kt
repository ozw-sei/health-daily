package jp.healthsync.daily.drive

/** Multipart related body for Drive files.create / files.update. */
object DriveMultipart {
    const val BOUNDARY = "health_daily_drive_boundary"

    fun body(metadataJson: String, content: String, contentType: String): ByteArray {
        val text = buildString {
            append("--").append(BOUNDARY).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadataJson).append("\r\n")
            append("--").append(BOUNDARY).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n\r\n")
            append(content)
            if (!content.endsWith("\n")) append("\r\n")
            append("--").append(BOUNDARY).append("--\r\n")
        }
        return text.toByteArray(Charsets.UTF_8)
    }

    fun contentTypeHeader(): String = "multipart/related; boundary=$BOUNDARY"
}
