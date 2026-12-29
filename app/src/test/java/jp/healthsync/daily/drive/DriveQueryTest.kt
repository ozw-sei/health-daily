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
}
