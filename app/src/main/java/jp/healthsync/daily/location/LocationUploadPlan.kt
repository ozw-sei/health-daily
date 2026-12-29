package jp.healthsync.daily.location

import java.time.LocalDate

data class DayUpload(
    val date: LocalDate,
    val fileName: String,
    val content: String,
)

/**
 * One Drive file per JST date. A later upload of the same day replaces that file
 * with the full local contents, so Drive never accumulates duplicates.
 */
fun planDayUploads(store: LocationStore): List<DayUpload> {
    return store.daysNeedingUpload().map { date ->
        DayUpload(
            date = date,
            fileName = dayFileName(date),
            content = store.dayContent(date),
        )
    }.filter { it.content.isNotBlank() }
}
