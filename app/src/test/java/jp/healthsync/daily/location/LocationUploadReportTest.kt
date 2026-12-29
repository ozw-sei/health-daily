package jp.healthsync.daily.location

import java.time.LocalDate
import jp.healthsync.daily.sync.SendKind
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationUploadReportTest {
    @Test
    fun success_listsDatesAndFileNames() {
        val report = LocationUploadReport(
            ok = true,
            kind = SendKind.OK,
            uploaded = listOf(UploadedDayFile(LocalDate.of(2026, 12, 29), "2026-12-29.jsonl")),
            httpStatus = null,
            driveBody = null,
            exceptionMessage = null,
            message = "",
        )
        val text = report.screenText()
        assertTrue(text.contains("2026-12-29"))
        assertTrue(text.contains("2026-12-29.jsonl"))
    }

    @Test
    fun failure_showsStatusBodyAndException() {
        val report = LocationUploadReport(
            ok = false,
            kind = SendKind.HTTP_FINAL,
            uploaded = emptyList(),
            httpStatus = 400,
            driveBody = "Malformed multipart body",
            exceptionMessage = "Drive HTTP 400 Malformed multipart body",
            message = "failed",
        )
        val text = report.screenText()
        assertTrue(text.contains("HTTP 400"))
        assertTrue(text.contains("Malformed multipart body"))
        assertTrue(text.contains("Drive HTTP 400"))
    }

    @Test
    fun partialFailure_listsDaysAlreadyUploaded() {
        val report = LocationUploadReport(
            ok = false,
            kind = SendKind.NETWORK,
            uploaded = listOf(UploadedDayFile(LocalDate.of(2026, 12, 28), "2026-12-28.jsonl")),
            httpStatus = 503,
            driveBody = "backend error",
            exceptionMessage = "Drive HTTP 503 backend error",
            message = "failed",
        )
        val text = report.screenText()
        assertTrue(text.contains("送信済み"))
        assertTrue(text.contains("2026-12-28.jsonl"))
        assertTrue(text.contains("HTTP 503"))
    }
}
