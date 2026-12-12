package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.book.BookJourneyContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EveningServiceChoice(occurrence: BookJourneyContext, onDismiss: () -> Unit,
    onSelect: (WorshipKind) -> Unit) {
    val date = remember(occurrence.civilDate) { LocalDate.parse(occurrence.civilDate)
        .format(DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru"))) }
    GuideModalSheet(onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().testTag("evening_service_choice"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Какой текст открыть?", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall)
                    IconButton(onClick = onDismiss, modifier = Modifier.size(GuideMetrics.target).testTag("evening_close")) {
                        Icon(Icons.Default.Close, "Закрыть выбор текста")
                    }
                }
            }
            item { Text("$date · ${occurrence.time}\n${occurrence.title}", style = MaterialTheme.typography.titleSmall) }
            item { Text("В расписании не указано, какие части службы будут в этот вечер. Прислушайтесь к словам.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item {
                ServiceChoiceRow(WorshipKind.VESPERS, "Могут петь «Свете тихий…»",
                    "evening_choose_vespers", first = true, last = false) { onSelect(WorshipKind.VESPERS) }
                ServiceChoiceRow(WorshipKind.MATINS, "В начале долго читает один человек",
                    "evening_choose_matins", first = false, last = true) { onSelect(WorshipKind.MATINS) }
            }
            item { Text("В тексте нажмите «Найти» и введите услышанные слова. Дата текста относится к следующему церковному дню.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
