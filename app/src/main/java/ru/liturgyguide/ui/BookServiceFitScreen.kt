package ru.liturgyguide.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.ServiceBook
import ru.liturgyguide.model.ServiceBookKey
import ru.liturgyguide.service.book.BookJourneyContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** No reader is mounted here: merely inspecting a candidate cannot accept its reading position. */
@Composable
internal fun BookServiceFitScreen(book: ServiceBook, journey: BookJourneyContext, onBack: () -> Unit,
    onChooseVariant: (ServiceBookKey) -> Boolean, onReadBase: () -> Unit) {
    var choosingMemory by rememberSaveable(book.key.canonical(), book.contentHash, journey.civilDate, journey.time, journey.title) {
        mutableStateOf(false)
    }
    var failedOption by remember(book.key, book.contentHash) { mutableStateOf<String?>(null) }
    val options = remember(book.mainEventOptions) {
        book.mainEventOptions.filter { it.value.matches(Regex("[0-9]{1,6}")) && it.title.isNotBlank() }
            .distinctBy { it.value }
    }
    fun leaveOptions() {
        choosingMemory = false
        failedOption = null
    }
    BackHandler(enabled = choosingMemory) { leaveOptions() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = { Column(Modifier.statusBarsPadding()) {
            PageHeader(if (choosingMemory) "Праздник или святой" else "Уточнить службу",
                if (choosingMemory) ({ leaveOptions() }) else onBack)
        } }) { padding ->
        val scrollState = key(choosingMemory) { rememberScrollState() }
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = GuideMetrics.readingWidth).fillMaxWidth().verticalScroll(scrollState)
                .padding(GuideMetrics.pageInset).testTag("book_service_fit"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (choosingMemory) {
                    Text("Какой праздник или имя святого вы услышали?",
                        style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    TextButton(onClick = onReadBase, modifier = Modifier.fillMaxWidth().heightIn(min = GuideMetrics.target)
                        .testTag("book_service_fit_unsure")) {
                        Text("Не знаю, читать этот текст")
                    }
                    options.forEach { option ->
                        Surface(onClick = {
                            val next = book.key.copy(mainEvent = option.value, secondEvent = null)
                            failedOption = if (onChooseVariant(next)) null else option.value
                        }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().testTag("book_service_fit_variant_${option.value}")) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(option.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (failedOption == option.value) Text("Не удалось открыть этот вариант. Выберите другой или вернитесь к книге.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("book_service_fit_error").semantics { liveRegion = LiveRegionMode.Polite })
                    }
                } else {
                    Text(LocalDate.parse(journey.civilDate).format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))) +
                        " · " + journey.time, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Песнопения могут отличаться", style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.testTag("book_service_fit_title").semantics { heading() })
                    Text("В расписании указан полиелей — торжественная часть утрени. В загруженном тексте может не хватать праздничных песнопений.",
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("book_service_fit_explanation"))
                    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(GuideMetrics.pageInset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("В загруженном тексте", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(book.title, style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.testTag("book_service_fit_book_title"))
                            book.selectedEventTitle?.takeIf(String::isNotBlank)?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.testTag("book_service_fit_memory"))
                            }
                        }
                    }
                    Button(onClick = onReadBase,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("book_service_fit_read_base")) {
                        Text("Читать этот текст")
                    }
                    if (options.isNotEmpty()) OutlinedButton(onClick = { choosingMemory = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("book_service_fit_choose_memory")) {
                        Text("Выбрать праздник или святого")
                    } else Text("В этой книге нет других вариантов на этот день.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
