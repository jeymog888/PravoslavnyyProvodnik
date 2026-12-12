package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.LiturgyStage

@Composable
internal fun ArrivalContext(draft: ArrivalDraft) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(draft.churchName, style = MaterialTheme.typography.titleSmall)
        draft.pendingServiceLabel()?.let { label ->
            Text(label, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("pending_service_context"))
        }
        if (draft.source == ArrivalSource.SCHEDULE) {
            Text("Начало по расписанию в ${draft.serviceTime}", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (draft.automationStopped) {
            Text("Автоматические переходы остановлены", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun ArrivalScreen(draft: ArrivalDraft, stage: LiturgyStage?, preparationCue: String?, canAccept: Boolean,
    onAccept: () -> Unit, onSearch: () -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = {
        Column(Modifier.statusBarsPadding()) { PageHeader("Сверить момент", onBack) }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).guidePage().testTag("arrival_content"),
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item { ArrivalContext(draft) }
            item {
                ArrivalCard {
                    Text(if (draft.source == ArrivalSource.SCHEDULE) "Предположение по времени" else "Похоже на этот момент?", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    if (draft.upcoming) {
                        Text("По расписанию служба ещё не началась", style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.testTag("arrival_upcoming").semantics { heading() })
                        preparationCue?.let {
                            Text("Ориентир до начала", style = MaterialTheme.typography.titleMedium)
                            Text(it, style = MaterialTheme.typography.bodyLarge)
                        }
                        Text("Если служба уже идёт, можно найти место по услышанным словам.", style = MaterialTheme.typography.bodyMedium)
                    } else if (stage != null) {
                        Text(stage.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("arrival_stage").semantics { heading() })
                        stage.cue?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                    } else {
                        Text("По времени трудно определить момент", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                        Text("Попробуйте найти место по услышанным словам.", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (!canAccept) item {
                Text("Предложение устарело. Найдите момент по словам или вернитесь к службе.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("arrival_expired").semantics { liveRegion = LiveRegionMode.Polite })
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onAccept, enabled = canAccept, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("accept_arrival")) {
                        Text(if (draft.stageId == null) "Открыть подготовку" else "Открыть этот момент")
                    }
                    OutlinedButton(onClick = onSearch, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("arrival_search")) {
                        Text("Найти другой момент")
                    }
                }
            }
        }
    }
}
