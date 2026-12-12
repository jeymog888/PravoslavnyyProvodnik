package ru.liturgyguide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.ServiceMoments

/** Read-only help with no book download, microphone access, saved cursor or schedule side effect. */
@Composable
internal fun GuideMomentAction(kind: WorshipKind, clue: ReadingClue?, tag: String = "moment_explain", label: String? = null) {
    var open by rememberSaveable(kind, clue) { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .testTag(tag)) {
        Icon(Icons.Default.Explore, null, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(label ?: if (clue == null) "Как проходит служба" else "Что это значит и что дальше")
    }
    if (open) GuideMomentPicker(kind, clue) { open = false }
}

internal fun guideServiceHint(kind: WorshipKind): String = when (kind) {
    WorshipKind.LITURGY -> "От общей молитвы до Причащения"
    WorshipKind.VIGIL -> "Вечерня и утреня вместе перед праздником"
    WorshipKind.VESPERS -> "Благодарность за прошедший день"
    WorshipKind.MATINS -> "Псалмы и песнопения дня. Бывает и вечером"
    else -> ServiceMoments.hourOpening(kind)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuideMomentPicker(initial: WorshipKind? = null, clue: ReadingClue? = null, onDismiss: () -> Unit) {
    GuideModalSheet(onDismiss) {
        GuideMomentPages(initial, clue, onDismiss = onDismiss)
    }
}

/** One surface for the whole walk. Its page number describes this introduction, never a live clock. */
@Composable
internal fun GuideMomentPages(initial: WorshipKind?, clue: ReadingClue? = null,
    visit: ru.liturgyguide.service.VisitReading? = null, onDismiss: () -> Unit) {
    var selected by rememberSaveable(initial) { mutableStateOf(initial) }
    var index by rememberSaveable(initial, clue) { mutableIntStateOf(initial?.let { ServiceMoments.start(it, clue) } ?: 0) }
    var outline by rememberSaveable { mutableStateOf(false) }
    var temple by rememberSaveable { mutableStateOf(false) }
    var hours by rememberSaveable { mutableStateOf(false) }
    val kind = selected
    val moments = remember(kind) { kind?.let(ServiceMoments::forService).orEmpty() }
    val current = index.coerceIn(0, moments.lastIndex.coerceAtLeast(0))
    val part = moments.getOrNull(current)
    // Looking at the outline and coming back to this same step must not close the answer.
    var revealed by rememberSaveable(kind, current) { mutableStateOf(false) }
    val chooseAgain = kind != null && initial == null
    fun back() {
        when {
            temple -> temple = false
            outline -> outline = false
            chooseAgain -> selected = null
            else -> onDismiss()
        }
    }
    androidx.activity.compose.BackHandler(enabled = outline || chooseAgain || temple) { back() }
    key(kind, current, outline, temple) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("moment_sheet")
            .padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val title = if (temple) "Где что в храме" else kind?.title ?: "Путеводитель"
            val separateTitle = LocalDensity.current.fontScale >= 1.35f
            @Composable fun label(modifier: Modifier) {
                Text(title, modifier.semantics { heading() },
                    style = if (kind == null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (outline || chooseAgain || temple) IconButton(onClick = ::back, modifier = Modifier.testTag("moment_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, if (outline) "К объяснению" else "К путеводителю")
                }
                if (!separateTitle) label(Modifier.weight(1f))
                else if (kind == null || outline) Spacer(Modifier.weight(1f))
                if (kind != null && !outline) TextButton(onClick = { outline = true },
                    modifier = (if (separateTitle) Modifier.weight(1f) else Modifier)
                        .heightIn(min = 48.dp).testTag("moment_outline")
                        .semantics { onClick(label = "Показать все части", action = null) }) {
                    val counter = "${current + 1} из ${moments.size}"
                    Text(if (separateTitle || chooseAgain) counter else "Шаг $counter", Modifier.weight(1f, fill = false))
                    Icon(Icons.Default.ExpandMore, null, Modifier.size(20.dp))
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("moment_close")) {
                    Icon(Icons.Default.Close, if (visit != null) "К началу знакомства" else "Закрыть объяснение")
                }
            }
            if (separateTitle) label(Modifier.fillMaxWidth())
            if (temple) {
                TempleOrientation()
            } else if (kind == null || part == null) {
                @Composable fun choices(options: List<WorshipKind>) {
                    Column {
                        options.forEachIndexed { i, option ->
                            ServiceChoiceRow(option, guideServiceHint(option), "moment_pick_${option.name}",
                                first = i == 0, last = i == options.lastIndex) {
                                index = 0
                                selected = option
                            }
                        }
                    }
                }
                ArrivalAction("Где что в храме", Icons.Default.Church, { temple = true },
                    Modifier.testTag("moment_temple"), subtitle = "Места и предметы на рисунках")
                Text("Как проходит служба", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                choices(guideServices)
                TextButton(onClick = { hours = !hours }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .testTag("moment_hours").semantics { stateDescription = if (hours) "Развёрнуто" else "Свёрнуто" }) {
                    Text("Короткие службы · Часы")
                    Icon(if (hours) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
                if (hours) choices(guideHours)
                Text("Путеводитель доступен без интернета.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (outline) {
                GuideMap(kind, current) { index = it; outline = false }
                Surface(shape = MaterialTheme.shapes.medium) {
                    Column {
                        moments.forEachIndexed { i, stage ->
                            val active = i == current
                            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant)
                            Surface(onClick = { index = i; outline = false },
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("moment_row_$i")
                                    .semantics {
                                        role = Role.Button
                                        this.selected = active
                                        onClick(label = "Открыть шаг ${i + 1}", action = null)
                                    }) {
                                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.sizeIn(minWidth = 28.dp, minHeight = 28.dp)
                                        .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface, CircleShape)
                                        .padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                                        Text((i + 1).toString(), style = MaterialTheme.typography.labelLarge,
                                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(stage.name, style = MaterialTheme.typography.titleSmall)
                                        Text(stage.cue, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                Text("Это краткая схема. В вашем храме порядок и песнопения могут отличаться.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(part.name, Modifier.testTag("moment_heading").semantics {
                    heading(); liveRegion = LiveRegionMode.Polite
                }, style = MaterialTheme.typography.headlineMedium)
                if (part.clue == ReadingClue.OPENING) {
                    PrayerExchange()
                    ServiceText("В начале службы просят Бога о мире, о больных и о тех, кто в пути. Можно вспомнить кого-то из близких.",
                        Modifier.testTag("moment_explanation"))
                } else {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val art = when (part.clue) {
                                ReadingClue.LITTLE_ENTRANCE, ReadingClue.MATINS_GOSPEL -> TempleObject.GOSPEL
                                ReadingClue.GREAT_ENTRANCE, ReadingClue.COMMUNION -> TempleObject.CHALICE
                                else -> null
                            }
                            if (art != null && !separateTitle) TempleObjectArt(art, Modifier.size(56.dp).align(Alignment.CenterVertically))
                            else Icon(Icons.Default.Hearing, null, Modifier.padding(top = 2.dp).size(21.dp))
                            ServiceText(part.cue, Modifier.weight(1f).testTag("moment_cue"), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    ServiceText(part.meaning, Modifier.testTag("moment_explanation"))
                }
                if (visit != null && current == ServiceMoments.start(kind, visit.cue)) {
                    TextButton(onClick = { revealed = !revealed }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("visit_question").semantics { stateDescription = if (revealed) "Ответ открыт" else "Показать ответ" },
                        contentPadding = PaddingValues(vertical = 8.dp)) {
                        Text(visit.question, Modifier.weight(1f))
                        Icon(if (revealed) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                    if (revealed) {
                        ServiceText(visit.meaning, Modifier.testTag("visit_answer").semantics {
                            liveRegion = LiveRegionMode.Polite
                        }, style = MaterialTheme.typography.bodyMedium)
                        if (part.clue != ReadingClue.OPENING && visit.invitation != part.cue) {
                            ServiceText(visit.invitation, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val next = moments.getOrNull(current + 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (current > 0) OutlinedIconButton(onClick = { index = current - 1 },
                        modifier = Modifier.size(50.dp).testTag("moment_previous")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Предыдущая часть")
                    }
                    if (next != null) {
                        Button(onClick = { index = current + 1 }, shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f).heightIn(min = 54.dp).testTag("moment_next")) {
                            Text(next.name, Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, "Дальше")
                        }
                    } else {
                        Button(onClick = onDismiss, shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("moment_done")) {
                            Text(if (visit == null) "Закрыть объяснение" else "Завершить знакомство")
                        }
                    }
                }
            }
        }
    }
}

/** Deacon and choir are two voices in a single petition. No inference about the service itself. */
@Composable
internal fun PrayerExchange() {
    Surface(Modifier.fillMaxWidth().testTag("moment_cue"), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            @Composable fun voice(icon: androidx.compose.ui.graphics.vector.ImageVector, speaker: String, words: String, tag: String) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        ServiceText(speaker, Modifier.testTag(tag + "_speaker"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        ServiceText(words, Modifier.testTag(tag), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            voice(Icons.Default.Person, "Священник или диакон", "«…Господу помолимся»", "prayer_call")
            HorizontalDivider(Modifier.padding(start = 38.dp), color = MaterialTheme.colorScheme.primary.copy(.2f))
            voice(Icons.Default.Groups, "Хор отвечает", "«Господи, помилуй»", "prayer_reply")
        }
    }
}
