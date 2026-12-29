package jp.healthsync.daily.location

import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationStoreTest {
    @Test
    fun append_writesJstDayFileAndSkipsRapidDuplicates() {
        val store = LocationStore(Files.createTempDirectory("location-store").toFile())
        val first = point("2026-12-29T01:00:00Z")
        val duplicate = point("2026-12-29T01:02:00Z")
        val next = point("2026-12-29T01:05:00Z")
        assertTrue(store.append(first))
        assertFalse(store.append(duplicate))
        assertTrue(store.append(next))
        val date = LocalDate.of(2026, 12, 29)
        assertEquals(2, store.readDay(date).size)
        assertEquals(listOf(date), store.daysNeedingUpload())
        assertTrue(store.dayContent(date).contains("+09:00"))
    }

    @Test
    fun uploadMark_clearsPendingUntilTheDayChanges() {
        val store = LocationStore(Files.createTempDirectory("location-store").toFile())
        val date = LocalDate.of(2026, 12, 29)
        store.append(point("2026-12-29T01:00:00Z"))
        val content = store.dayContent(date)
        store.markUploaded(date, Instant.parse("2026-12-29T04:00:00Z"), content)
        assertTrue(store.daysNeedingUpload().isEmpty())
        store.append(point("2026-12-29T01:10:00Z"))
        assertEquals(listOf(date), store.daysNeedingUpload())
        val planned = planDayUploads(store)
        assertEquals(1, planned.size)
        assertEquals("2026-12-29.jsonl", planned.single().fileName)
        assertEquals(store.dayContent(date), planned.single().content)
    }

    @Test
    fun prune_keepsUnuploadedDaysAndRecentUploads() {
        val store = LocationStore(Files.createTempDirectory("location-store").toFile())
        val oldUploaded = LocalDate.of(2026, 12, 1)
        val oldPending = LocalDate.of(2026, 12, 2)
        val recent = LocalDate.of(2026, 12, 20)
        store.append(point("2026-12-01T01:00:00Z"))
        store.append(point("2026-12-02T01:00:00Z"))
        store.append(point("2026-12-20T01:00:00Z"))
        store.markUploaded(oldUploaded, Instant.parse("2026-12-01T12:00:00Z"), store.dayContent(oldUploaded))
        store.markUploaded(recent, Instant.parse("2026-12-20T12:00:00Z"), store.dayContent(recent))
        store.pruneUploaded(LocalDate.of(2026, 12, 29))
        assertEquals(listOf(oldPending, recent), store.listDays())
        assertEquals(listOf(oldPending), store.daysNeedingUpload())
    }

    private fun point(instant: String) = LocationPoint(
        recordedAt = Instant.parse(instant),
        latitude = 35.0,
        longitude = 139.0,
        accuracyM = 10.0,
        provider = "fused",
        speedMps = null,
    )
}
