package jp.healthsync.daily.location

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationJsonlTest {
    @Test
    fun encode_usesTokyoOffsetAndOmitsMissingSpeed() {
        val point = LocationPoint(
            recordedAt = Instant.parse("2026-12-29T05:30:00Z"),
            latitude = 35.0,
            longitude = 139.0,
            accuracyM = 12.5,
            provider = "fused",
            speedMps = null,
        )
        val line = LocationJsonl.encode(point)
        assertTrue(line.contains("\"timestamp\":\"2026-12-29T14:30:00+09:00\""))
        assertTrue(line.contains("\"lat\":35"))
        assertTrue(line.contains("\"lon\":139"))
        assertTrue(line.contains("\"accuracy_m\":12.5"))
        assertTrue(line.contains("\"provider\":\"fused\""))
        assertFalse(line.contains("speed_mps"))
        assertEquals(LocalDate.of(2026, 12, 29), point.jstDate())
    }

    @Test
    fun roundTrip_keepsOptionalFields() {
        val original = LocationPoint(
            recordedAt = Instant.parse("2026-12-28T15:00:00Z"),
            latitude = 35.0,
            longitude = 139.0,
            accuracyM = null,
            provider = "network",
            speedMps = 1.25,
        )
        val decoded = LocationJsonl.decodeLine(LocationJsonl.encode(original))
        requireNotNull(decoded)
        assertEquals(original.recordedAt, decoded.recordedAt)
        assertEquals(original.latitude, decoded.latitude, 0.0)
        assertEquals(original.longitude, decoded.longitude, 0.0)
        assertNull(decoded.accuracyM)
        assertEquals("network", decoded.provider)
        assertEquals(1.25, decoded.speedMps!!, 0.0)
        assertEquals(LocalDate.of(2026, 12, 29), decoded.jstDate())
    }

    @Test
    fun decodeDay_skipsBlankAndBrokenLines() {
        val good = LocationJsonl.encode(
            LocationPoint(Instant.parse("2026-12-29T00:00:00Z"), 35.0, 139.0, 8.0, "fused", null),
        )
        val points = LocationJsonl.decodeDay("$good\n\nnot-json\n$good\n")
        assertEquals(2, points.size)
    }

    @Test
    fun shouldStorePoint_requiresAboutFourMinutes() {
        val first = LocationPoint(Instant.parse("2026-12-29T00:00:00Z"), 35.0, 139.0, 10.0, "fused", null)
        val tooSoon = first.copy(recordedAt = Instant.parse("2026-12-29T00:03:00Z"))
        val later = first.copy(recordedAt = Instant.parse("2026-12-29T00:04:00Z"))
        assertTrue(shouldStorePoint(null, first))
        assertFalse(shouldStorePoint(first, tooSoon))
        assertTrue(shouldStorePoint(first, later))
    }
}
