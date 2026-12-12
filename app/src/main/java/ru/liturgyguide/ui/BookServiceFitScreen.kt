package ru.liturgyguide.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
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
    var selectionError by remember(book.key, book.contentHash) { mutableStateOf(false) }
    val options = remember(book.mainEventOptions) {
        book.mainEventOptions.filter { it.value.matches(Regex("[0-9]{1,6}")) && it.title.isNotBlank() }
            .distinctBy { it.value }
    }
    fun leaveOptions() {
        choosingMemory = false
        selectionError = false
    }
    BackHandler(enabled = choosingMemory) { leaveOptions() }
    Scaffold(containerColor = MaterialTheme.colorScheme.surface,
        topBar = { Column(Modifier.statusBarsPadding()) {
            PageHeader(if (choosingMemory) "Праздник или святой" else "Уточнить службу",
                if (choosingMemory) ({ leaveOptions() }) else onBack)
        } }) { padding ->
        val scrollState = key(choosingMemory) { rememberScrollState() }
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(scrollState)
                .padding(24.dp).testTag("book_service_fit"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (choosingMemory) {
                    Text("Какой праздник или имя святого вы услышали? Выберите из вариантов на этот день.",
                        style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = onReadBase, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("book_service_fit_unsure")) {
                        Text("Не знаю, читать загруженный текст")
                    }
                    if (selectionError) Text("Не удалось открыть этот вариант. Можно выбрать другой или вернуться к книге.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("book_service_fit_error"))
                    options.forEach { option ->
                        Surface(onClick = {
                            val next = book.key.copy(mainEvent = option.value, secondEvent = null)
                            selectionError = !onChooseVariant(next)
                        }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().testTag("book_service_fit_variant_${option.value}")) {
                            Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                                contentAlignment = Alignment.CenterStart) {
                                Text(option.title, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                } else {
                    Text(LocalDate.parse(journey.civilDate).format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))) +
                        " · " + journey.time, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Песнопения могут отличаться", style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.testTag("book_service_fit_title").semantics { heading() })
                    Text("В расписании указан полиелей. В этом тексте может не быть части праздничных песнопений.",
                        style = MaterialTheme.typography.bodyLarge)
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
