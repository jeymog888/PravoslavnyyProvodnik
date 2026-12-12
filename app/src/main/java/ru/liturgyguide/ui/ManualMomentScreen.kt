package ru.liturgyguide.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MicNone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal data class ManualLandmark(val label: String, val stageId: String, val query: String)

private val manualLandmarks = listOf(
    ManualLandmark("Поднимают книгу и говорят «Премудрость, прости»", "little_entrance", "Премудрость прости"),
    ManualLandmark("«Иже Херувимы…»", "cherubic_hymn", "Иже Херувимы"),
    ManualLandmark("«Верую во единаго Бога…»", "creed", "Верую во единаго Бога"),
    ManualLandmark("«Отче наш…»", "lords_prayer", "Отче наш"),
    ManualLandmark("Выносят Чашу со словами «Со страхом Божиим…»", "communion", "Со страхом Божиим")
)

@Composable
internal fun ManualMomentScreen(draft: ArrivalDraft, onLandmark: (ManualLandmark) -> Unit,
    onSearch: () -> Unit, onBack: () -> Unit, onMicrophone: () -> Unit = onSearch) {
    Scaffold(topBar = {
        Column(Modifier.statusBarsPadding()) {
            PageHeader(if (draft.mode == ArrivalMode.CORRECTION) "Уточнить момент" else "Найти текущий момент", onBack)
        }
    }) { padding ->
        val large = LocalDensity.current.fontScale >= 1.3f
        LazyColumn(Modifier.fillMaxSize().padding(padding).guidePage().testTag("manual_content"),
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item { ArrivalContext(draft) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Узнали несколько слов?", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    Text("Введите их или дайте телефону послушать. Перед переходом можно сверить текст.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = onSearch, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("manual_search")) {
                        Icon(Icons.Default.Search, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Поиск по словам")
                    }
                    OutlinedButton(onClick = onMicrophone, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("manual_microphone")) {
                        Icon(Icons.Default.MicNone, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Микрофон")
                    }
                }
            }
            item {
                Text("Что сейчас слышно или видно?", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                    Column {
                        manualLandmarks.forEachIndexed { index, landmark ->
                            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable(role = Role.Button, onClickLabel = "Сверить момент") { onLandmark(landmark) }
                                .testTag("manual_${landmark.stageId}")
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                if (!large) GuideGlyph(when (landmark.stageId) {
                                    "little_entrance" -> GuideSign.BOOK
                                    "communion" -> GuideSign.CUP
                                    else -> GuideSign.SONG
                                })
                                Text(landmark.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
