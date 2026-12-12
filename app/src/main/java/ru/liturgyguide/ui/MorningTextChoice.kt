package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.MorningSequence
import ru.liturgyguide.service.ScheduleTime

/** Narrow the manual chooser only. Existing published journeys retain their own scope. */
internal fun morningTexts(row: ParishService): MorningSequence? {
    val hour = ScheduleTime.publishedTime(row.time)?.hour ?: return null
    if (hour !in 4..11 || ScheduleTime.date(row.date) == null) return null
    return MorningSequence.parse(row.title)?.takeIf { it.first == WorshipKind.MATINS }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MorningTextChoice(row: ParishService, sequence: MorningSequence, tag: String,
    onRead: (WorshipKind) -> Unit, onAll: () -> Unit) {
    var showing by rememberSaveable(row) { mutableStateOf(false) }
    Button(onClick = { showing = true }, shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag)) {
        Text("Выбрать часть службы")
    }
    if (showing) GuideModalSheet({ showing = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("С чего начать?", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                IconButton(onClick = { showing = false }, modifier = Modifier.testTag("morning_close")) {
                    Icon(Icons.Default.Close, "Закрыть")
                }
            }
            Text("В расписании одно время для всей службы — ${row.time}. Выберите текст по тому, что слышите.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            @Composable fun choice(kind: WorshipKind, signal: String) {
                ArrivalAction(signal, Icons.Default.Hearing, { showing = false; onRead(kind) },
                    Modifier.testTag("morning_part_${kind.name}"), subtitle = kind.title)
            }
            choice(WorshipKind.MATINS, "В начале долго читает один человек")
            if (sequence.hasHours) {
                choice(WorshipKind.HOUR3, "«Услыши, Господи, правду мою…»")
                choice(WorshipKind.HOUR6, "«Боже, во имя Твое спаси мя…»")
            }
            choice(WorshipKind.LITURGY, "«Благословенно Царство…», затем просят о мире")
            TextButton(onClick = { showing = false; onAll() }, modifier = Modifier.fillMaxWidth()
                .heightIn(min = 48.dp).testTag("morning_all")) { Text("Все тексты на этот день") }
        }
    }
}
