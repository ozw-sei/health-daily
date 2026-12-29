package jp.healthsync.daily.drive

/** Multipart related body for Drive files.create / files.update. */
object DriveMultipart {
    const val BOUNDARY = "health_daily_drive_boundary"

    fun body(metadataJson: String, content: String, contentType: String): ByteArray {
        // RFC 2387 / Drive: the CRLF before each boundary belongs to the delimiter,
        // not to the JSONL payload. Day files always end with '\n', so skipping
        // this CRLF produces a malformed body and Drive returns HTTP 400.
        val text = buildString {
            append("--").append(BOUNDARY).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadataJson).append("\r\n")
            append("--").append(BOUNDARY).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n\r\n")
            append(content)
            append("\r\n")
            append("--").append(BOUNDARY).append("--\r\n")
        }
        return text.toByteArray(Charsets.UTF_8)
    }

    fun contentTypeHeader(): String = "multipart/related; boundary=$BOUNDARY"
}
