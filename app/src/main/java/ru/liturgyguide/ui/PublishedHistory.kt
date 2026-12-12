package ru.liturgyguide.ui

import android.content.Context
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.service.PublishedReadingHistory
import ru.liturgyguide.service.book.BookText
import ru.liturgyguide.service.schedule.InternetScheduleState
import java.time.Instant
import java.time.LocalDate

internal val LocalPublishedHistory = compositionLocalOf<List<ParishService>> { emptyList() }

/** A new parish or result starts empty even when a previous read is still in flight. */
@Composable
internal fun rememberPublishedHistory(context: Context, parish: Parish?, day: LocalDate?,
    state: InternetScheduleState?, now: Instant): List<ParishService> {
    val source = state?.takeIf { it.parishId == parish?.id }
    val settled = remember(source) { source?.copy(loading = false) }
    var history by remember(parish, day, settled) { mutableStateOf(emptyList<ParishService>()) }
    LaunchedEffect(parish, day, settled) {
        if (parish == null || day == null || settled == null) return@LaunchedEffect
        val key = BookText.sha256(parish.id)
        val (storage, old, updated) = withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences("published_reading_history", Context.MODE_PRIVATE)
            val stored = runCatching { prefs.getString(key, null) }.getOrNull()
            Triple(prefs, stored, PublishedReadingHistory.update(parish, settled, now, stored))
        }
        if (old != updated.encoded) storage.edit().putString(key, updated.encoded).apply()
        history = updated.previous
    }
    return history
}
