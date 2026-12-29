package jp.healthsync.daily.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveQueryTest {
    @Test
    fun fileQuery_targetsOneNameInsideTheFolder() {
        assertEquals(
            "name = '2026-12-29.jsonl' and 'folder123' in parents and trashed = false",
            DriveQuery.fileInParent("2026-12-29.jsonl", "folder123"),
        )
    }

    @Test
    fun escape_protectsQuotesInNames() {
        assertEquals("it\\'s", DriveQuery.escape("it's"))
        assertTrue(DriveQuery.folderInParent("health-daily", "root").contains("health-daily"))
    }

    @Test
    fun multipart_putsMetadataBeforeMedia() {
        val body = String(DriveMultipart.body("{\"name\":\"a.jsonl\"}", "{\"lat\":35}\n", "application/x-ndjson"))
        val metadataAt = body.indexOf("{\"name\":\"a.jsonl\"}")
        val mediaAt = body.indexOf("{\"lat\":35}")
        assertTrue(metadataAt >= 0)
        assertTrue(mediaAt > metadataAt)
        assertTrue(body.contains(DriveMultipart.BOUNDARY))
    }

    @Test
    fun multipart_closesWithCrlfEvenWhenJsonlEndsWithNewline() {
        val jsonl = "{\"timestamp\":\"2026-12-29T14:30:00+09:00\",\"lat\":35.0}\n"
        val body = String(DriveMultipart.body("{\"name\":\"2026-12-29.jsonl\"}", jsonl, "application/x-ndjson"), Charsets.UTF_8)
        val close = "\r\n--${DriveMultipart.BOUNDARY}--"
        assertTrue(jsonl.endsWith("\n"))
        assertTrue(body.contains(jsonl + close))
        assertTrue(body.endsWith("--${DriveMultipart.BOUNDARY}--\r\n"))
        assertEquals(
            "Drive HTTP 400 malformed",
            driveErrorMessage(400, "malformed"),
        )
    }
}
