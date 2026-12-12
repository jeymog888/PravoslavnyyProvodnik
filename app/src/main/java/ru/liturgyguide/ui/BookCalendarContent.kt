package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.ServiceBook
import ru.liturgyguide.model.ServiceBookKey
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.book.BookJourneyContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Read the source as written. Only explain whole, known abbreviations in a separate note.
private val calendarTerms = mapOf(
    "ап." to "апостол", "апп." to "апостолы", "свт." to "святитель",
    "мч." to "мученик", "мц." to "мученица", "прп." to "преподобный",
    "сщмч." to "священномученик", "вмч." to "великомученик"
)

private val calendarWord = Regex("""(?:^|\s)([а-яёА-ЯЁ]+\.)(?=\s|$)""")

@Composable
private fun CalendarEvents(title: String) {
    // The parser joins the main and second entries with a spaced middle dot.
    // Commas, initials and alternative spellings belong to the quoted entry.
    val entries = remember(title) { title.split(" · ") }
    val terms = remember(title) {
        calendarWord.findAll(title).map { it.groupValues[1].lowercase() }.distinct()
            .mapNotNull { term -> calendarTerms[term]?.let { "$term — $it" } }.toList()
    }
    Column(Modifier.fillMaxWidth().testTag("book_calendar_selected_event").semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        entries.forEachIndexed { index, entry ->
            Text(entry, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag("book_calendar_entry_$index"))
        }
    }
    if (terms.isNotEmpty()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .2f))
        Text(terms.joinToString("\n"), style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("book_calendar_terms"))
    }
}

/** Kept outside the prayer stream: a commemoration is not an extra part of this service. */
@Composable
internal fun BookCalendarContent(book: ServiceBook, onOpenUrl: (String) -> Unit,
    journeyContext: BookJourneyContext? = null, offlineControls: BookOfflineControls? = null,
    onChoosePart: (ServiceBookKey) -> Unit = {}, onReopenActive: () -> Unit = {},
    onRefresh: () -> Unit = {}, refreshing: Boolean = false, onAcceptUpdate: (() -> Unit)? = null,
    dedicationControls: BookDedicationControls? = null, onChooseDedication: () -> Unit = {},
    onReturnDedication: () -> Unit = {}, dedicationReturning: Boolean = false, dedicationActionError: String? = null,
    onDismiss: (() -> Unit)? = null) {
    val day = book.calendarDay
    val journey = journeyContext?.validatedFor(book.key, journeyContext.parishId)
    var showCommemorations by rememberSaveable(book.contentHash) { mutableStateOf(false) }
    var expandedIndex by rememberSaveable(book.contentHash) { mutableStateOf<Int?>(null) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp).testTag("book_calendar"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(GuideMetrics.rowGap)) {
                Row(Modifier.fillMaxWidth().heightIn(min = GuideMetrics.target), verticalAlignment = Alignment.CenterVertically) {
                    Text("О дне и службе", style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    if (onDismiss != null) IconButton(onClick = onDismiss, modifier = Modifier.size(GuideMetrics.target).testTag("book_calendar_close")) {
                        Icon(Icons.Default.Close, "Закрыть")
                    }
                }
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(GuideMetrics.pageInset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(LocalDate.parse(book.key.date).format(DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru"))),
                            style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("book_calendar_date"))
                        Text(book.title, style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.testTag("book_calendar_service_title").semantics { heading() })
                        book.selectedEventTitle?.takeIf(String::isNotBlank)?.let {
                            HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .2f))
                            Text("Праздники и святые в тексте", style = MaterialTheme.typography.labelMedium)
                            CalendarEvents(it)
                        }
                    }
                }
                if (journey == null && book.key.worship in setOf(WorshipKind.VESPERS, WorshipKind.VIGIL)) {
                    Text("Вечерняя служба относится к следующему церковному дню",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("book_evening_date_note"))
                }
            }
            // Keep the offline state mounted even when the heading wraps on a narrow device.
            if (offlineControls != null) {
                Spacer(Modifier.height(16.dp))
                BookOfflineSection(book.key, offlineControls, onChoosePart, onReopenActive,
                    onRefresh, refreshing, onAcceptUpdate)
            }
        }
        if (journey != null) item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(GuideMetrics.pageInset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("В расписании храма", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(journey.title, style = MaterialTheme.typography.titleMedium.copy(localeList = LocaleList("ru"),
                        hyphens = Hyphens.Auto, lineBreak = LineBreak.Heading),
                        modifier = Modifier.testTag("book_calendar_schedule_title"))
                    BookJourneyDescription(journey, book.key)
                }
            }
        }
        item {
            Text(if (book.key.worship == WorshipKind.LITURGY)
                "Название литургии указывает на чин — порядок молитв. Праздник и имена святых зависят от даты."
            else "Название указывает вид службы. Праздник и имена святых зависят от церковного дня.",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("book_calendar_service_explanation"))
        }
        if (dedicationControls != null) item {
            BookDedicationSourceSection(dedicationControls, onChooseDedication, onReturnDedication,
                dedicationReturning, dedicationActionError, onOpenUrl)
        }
        if (day != null) item {
            Column(verticalArrangement = Arrangement.spacedBy(GuideMetrics.rowGap)) {
                Text("Церковный календарь", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                if (day.weekTitle.isNotBlank()) Text(day.weekTitle, style = MaterialTheme.typography.bodyLarge)
                day.voice?.let {
                    Text("Глас $it - одна из восьми групп церковных напевов", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Здесь указано, кого вспоминают в этот день по календарю «Азбуки веры». В храме могут выбрать другие песнопения.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (day.commemorations.isNotEmpty()) OutlinedButton(onClick = {
                    showCommemorations = !showCommemorations
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("book_calendar_commemorations")
                    .semantics { stateDescription = if (showCommemorations) "Развернуто" else "Свернуто" }) {
                    Text("Памяти дня (${day.commemorations.size})", Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Icon(if (showCommemorations) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
            }
        }
        if (showCommemorations && day != null) itemsIndexed(day.commemorations, key = { index, _ -> "commemoration-$index" }) { index, commemoration ->
            // Calendar order is not a parish's choice of principal commemoration. Only an
            // explicit tap opens this entry's own description; never borrow a neighbor's.
            val description = commemoration.description?.takeIf(String::isNotBlank)
            val expanded = expandedIndex == index
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().testTag("book_calendar_commemoration_$index")) {
                Column {
                    if (description == null) Text(commemoration.title, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(GuideMetrics.pageInset))
                    else TextButton(onClick = { expandedIndex = if (expanded) null else index },
                        contentPadding = PaddingValues(GuideMetrics.pageInset),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("book_calendar_expand_$index")
                            .semantics { stateDescription = if (expanded) "Развернуто" else "Свернуто" }) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GuideMetrics.rowGap)) {
                            Text(commemoration.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface)
                            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                        }
                    }
                    if (expanded && description != null) Text(description, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp).testTag("book_calendar_description_$index"))
                }
            }
        }
        item {
            TextButton(onClick = { onOpenUrl(day?.sourceUrl ?: book.sourceUrl) },
                modifier = Modifier.fillMaxWidth().heightIn(min = GuideMetrics.target).testTag("book_calendar_source")) {
                Text(if (day != null) "Открыть источник в Азбуке веры" else "Открыть последование в Азбуке веры",
                    Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(20.dp))
            }
        }
    }
}
