package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.*
import ru.liturgyguide.service.book.ServiceBookSelection
import ru.liturgyguide.service.schedule.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val readingDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))

/** This model never enters the published agenda, notification or estimated-stage engines. */
internal data class ReadingGuidance(
    val choice: PersonalReading?,
    val options: List<ReadingSuggestion>,
    val regular: List<RegularScheduleOccurrence>,
    val history: List<ReadingObservation>,
    val disputed: Boolean,
    val previousPublications: List<ParishService> = emptyList(),
    val localTime: LocalTime? = null
)

internal fun readingGuidance(
    church: Parish, date: LocalDate, now: Instant, state: InternetScheduleState?,
    personal: List<PersonalReading>, hasDatedEntries: Boolean,
    previousPublications: List<ParishService> = emptyList()
): ReadingGuidance {
    val valid = personal.filter { it.validFor(church) }
    val choice = valid.singleOrNull { it.date == date.toString() }
    val own = state?.takeIf { it.parishId == church.id }
    val disputed = own != null && (own.sourceHasWithdrawals || own.publicationRejected || own.sourceNeedsVerification ||
        own.sourceChangeBlock != ScheduleSourceChangeBlock.NONE)
    val regular = if (disputed || hasDatedEntries || !ServiceReadingSuggestions.mayUseWeeklySchedule(date)) emptyList() else own?.regularSchedule
        ?.takeIf { it.timezone == church.timezone && it.selectedIdentity == ScheduleEntityIdentity.fingerprint(church) }
        ?.forDate(date, now).orEmpty()
    val history = if (disputed) emptyList() else valid.map { it.observation() }
    val previous = if (disputed) emptyList() else previousPublications
    val options = ServiceReadingSuggestions.rank(
        if (disputed) church.copy(schedule = emptyList()) else church, now, date, history,
        regular = regular, previousPublications = previous
    )
    val clock = runCatching { now.atZone(ZoneId.of(church.timezone)) }.getOrNull()
        ?.takeIf { it.toLocalDate() == date }?.toLocalTime()
    return ReadingGuidance(choice, options, regular, history, disputed, previous, clock)
}

internal fun isEveningMatins(item: ReadingSuggestion, date: LocalDate) =
    item.kind == WorshipKind.MATINS && item.key.date == date.plusDays(1).toString()

internal fun readingLabel(kind: WorshipKind): String = when (kind) {
    WorshipKind.LITURGY -> "Открыть литургию"
    WorshipKind.VIGIL -> "Открыть всенощное бдение"
    WorshipKind.VESPERS -> "Открыть вечерню"
    WorshipKind.MATINS -> "Открыть утреню"
    WorshipKind.HOUR1 -> "Открыть первый час"
    WorshipKind.HOUR3 -> "Открыть третий час"
    WorshipKind.HOUR6 -> "Открыть шестой час"
    WorshipKind.HOUR9 -> "Открыть девятый час"
}

/** Only the visible recommendation survives a late publication. No parish records,
 * history, or callback are retained, and this value is never used for recognition. */
internal data class ReadingPrompt(
    val kind: WorshipKind, val evening: Boolean, val reason: String, val timeNote: String?, val morning: Boolean
)

internal fun ReadingGuidance.prompt(date: LocalDate): ReadingPrompt? {
    val first = options.firstOrNull()?.takeIf { it.hasBasis } ?: return null
    if (disputed || regular.isNotEmpty() || choice != null) return null
    val morning = first.kind == WorshipKind.LITURGY && (localTime?.hour ?: -1) in 4..11 &&
        options.any { it.kind == WorshipKind.HOUR3 && it.hasBasis }
    return ReadingPrompt(first.kind, isEveningMatins(first, date), first.reason, first.timeNote, morning)
}

@Composable
internal fun rememberReachedPrompt(
    parishIdentity: String?, date: LocalDate, guidance: ReadingGuidance?, published: Boolean,
    readingFirst: Boolean, personal: Boolean
): ReadingPrompt? {
    val owner = "$parishIdentity|$date"
    // Inputs to rememberSaveable are not compared on process restoration.
    val saver = remember(owner) {
        listSaver<ReadingPrompt?, String>(
            save = { prompt -> prompt?.let {
                listOf(owner, it.kind.name, it.evening.toString(), it.reason, it.timeNote.orEmpty(), it.morning.toString())
            }.orEmpty() },
            restore = { values ->
                if (values.size != 6 || values.first() != owner) null
                else runCatching {
                    ReadingPrompt(WorshipKind.valueOf(values[1]), values[2].toBooleanStrict(), values[3],
                        values[4].ifEmpty { null }, values[5].toBooleanStrict())
                }.getOrNull()
            }
        )
    }
    var previous by rememberSaveable(owner, stateSaver = saver) { mutableStateOf<ReadingPrompt?>(null) }
    val eligible = parishIdentity != null && !personal && guidance != null && !guidance.disputed && readingFirst
    if (!eligible || !published) {
        val visible = if (eligible) guidance?.prompt(date) else null
        SideEffect { previous = visible }
        return null
    }
    return previous
}

@Composable
internal fun ReadingHint(
    guidance: ReadingGuidance, date: LocalDate, prefix: String, onCorrect: (() -> Unit)?,
    onRead: (WorshipKind, Boolean) -> Unit, onSource: ((String) -> Unit)?, previous: ReadingPrompt? = null
) {
    val first = previous ?: guidance.prompt(date)
    if (guidance.regular.isNotEmpty()) {
        Text("Как обычно служат в храме", style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }.testTag("${prefix}_regular"))
        Text("На ${date.format(readingDateFormat)} точного расписания нет. Время может измениться.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onCorrect != null) CorrectionButton(prefix, onCorrect,
            if (guidance.localTime == null) "Выбрать службу на ${date.format(readingDateFormat)}" else "Помочь узнать службу")
        var showAll by rememberSaveable(date.toString(), guidance.regular.first().sourceUrl) { mutableStateOf(false) }
        // Keep the most recent start and the next ones in view, even on a busy evening.
        val start = guidance.localTime?.let { time ->
            guidance.regular.indexOfLast { it.time <= time }.coerceIn(0, (guidance.regular.size - 3).coerceAtLeast(0))
        } ?: 0
        val visible = if (showAll) guidance.regular else guidance.regular.drop(start).take(3)
        visible.forEach { entry ->
            val kind = ServiceBookSelection.kindFor(entry.title)
            val block = ServiceBookSelection.isHoursLiturgy(entry.title)
            val caption = "${entry.time}  ·  ${entry.title}"
            val parts = when {
                block -> listOf(WorshipKind.HOUR3, WorshipKind.HOUR6, WorshipKind.LITURGY)
                ServiceBookSelection.isUnspecifiedEvening(entry.title) -> listOf(WorshipKind.VESPERS, WorshipKind.MATINS)
                else -> emptyList()
            }
            if (parts.isNotEmpty()) {
                var showParts by rememberSaveable(caption, date.toString()) { mutableStateOf(false) }
                ArrivalAction(caption, Icons.AutoMirrored.Filled.MenuBook, { showParts = !showParts },
                    subtitle = if (showParts) "Свернуть" else "Выбрать часть службы")
                if (showParts) {
                    Text(when {
                        block && guidance.localTime == null -> "Время относится ко всей записи. Выберите текст для знакомства."
                        block -> "Время относится ко всей записи. Выберите текст, который сейчас читают."
                        guidance.localTime == null -> "Порядок может отличаться. С какой части хотите начать?"
                        else -> "Порядок может отличаться. Какую часть вы узнали?"
                    }, style = MaterialTheme.typography.bodyMedium)
                    parts.forEach { part ->
                        ArrivalAction(part.title, Icons.Default.AutoStories, { onRead(part, part == WorshipKind.MATINS) },
                            subtitle = ServiceMoments.forService(part).first().cue)
                    }
                }
            } else if (kind != null && ServiceBookSelection.readingScope(entry.title) == null) {
                ArrivalAction(caption, Icons.AutoMirrored.Filled.MenuBook, {
                    onRead(kind, kind == WorshipKind.MATINS && entry.time.hour >= 12)
                }, subtitle = readingLabel(kind))
            } else Text(caption, style = MaterialTheme.typography.titleMedium)
        }
        if (guidance.regular.size > 3) TextButton(onClick = { showAll = !showAll },
            modifier = Modifier.testTag("${prefix}_regular_more")) {
            Text(if (showAll) "Свернуть" else "Весь день")
        }
        var expanded by rememberSaveable(guidance.regular.first().sourceUrl, date.toString()) { mutableStateOf(false) }
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.testTag("${prefix}_regular_evidence")
            .semantics { stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто" }) {
            Text(if (expanded) "Скрыть источник" else "Откуда это известно?")
        }
        if (expanded) {
            guidance.regular.map { it.evidence }.distinct().forEach { excerpt ->
                Text(excerpt, style = MaterialTheme.typography.bodySmall)
            }
            onSource?.let { show ->
                TextButton(onClick = { show(guidance.regular.first().sourceUrl) }) { Text("Перейти к источнику") }
            }
        }
    } else if (first != null && !guidance.disputed) {
        // A likely reading has no dated evidence. Keep that qualifier visually distinct
        // from the published time even when the explanation moves below the controls.
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small,
            modifier = Modifier.testTag("${prefix}_suggestion_status")) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.4f)
                    Icon(Icons.Default.HelpOutline, null, Modifier.size(18.dp))
                val possible = "Возможная служба"
                val retained = "Ранее предлагали"
                val style = MaterialTheme.typography.labelLarge
                val measurer = rememberTextMeasurer()
                // At large font sizes only one label may wrap. Keep the action below
                // stationary when the parish replies, and expose just the current label.
                Text(if (previous == null) possible else retained, style = style,
                    modifier = Modifier.layout { measurable, constraints ->
                        val label = measurable.measure(constraints)
                        val other = measurer.measure(if (previous == null) retained else possible,
                            style = style, constraints = constraints).size
                        val height = maxOf(label.height, other.height)
                        layout(maxOf(label.width, other.width), height) {
                            label.placeRelative(0, (height - label.height) / 2)
                        }
                    })
            }
        }
        Text(first.kind.title, style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.testTag("${prefix}_reading_suggestion").semantics { heading() })
        val largeText = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f
        if (!largeText) Text(first.reason, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { onRead(first.kind, first.evening) }, shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .testTag(if (prefix == "today") "start_guide" else "church_read_liturgy")) {
            Text("Открыть текст")
        }
        if (onCorrect != null) CorrectionButton(prefix, onCorrect, if (first.morning) "Проверить по тому, что слышу" else "Уточнить службу")
        GuideMomentAction(first.kind, null)
        if (largeText) Text(first.reason, style = MaterialTheme.typography.bodyMedium)
        first.timeNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    } else if (onCorrect != null && guidance.localTime == null) {
        Text("Точного расписания на ${date.format(readingDateFormat)} нет.", style = MaterialTheme.typography.bodyMedium)
        CorrectionButton(prefix, onCorrect, "Выбрать службу или время")
    } else if (onCorrect != null) {
        ReadingByObservation(prefix, onCorrect)
    } else {
        // The schedule already offers the live route. Keep the alternative chooser independent.
        Text("Тексты служб", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    }
}

/** When the service is unknown, the first route needs no vocabulary or microphone. */
@Composable
internal fun ReadingByObservation(
    prefix: String, onCorrect: () -> Unit, onChoose: (() -> Unit)? = null, wide: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Я уже в храме", style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() })
        Text("Выберите, что видите или слышите.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    @Composable fun recognize(modifier: Modifier) {
        Button(onClick = onCorrect, shape = MaterialTheme.shapes.small,
            modifier = modifier.heightIn(min = 56.dp).testTag("${prefix}_correct_service")) {
            Text("Подобрать текст")
        }
    }
    @Composable fun catalogue(modifier: Modifier, choose: () -> Unit) {
        TextButton(onClick = choose, shape = MaterialTheme.shapes.small,
            modifier = modifier.heightIn(min = 48.dp).testTag("${prefix}_other_services")) {
            Text("Открыть список служб")
        }
    }
    if (wide && onChoose != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            recognize(Modifier.weight(1f))
            catalogue(Modifier.weight(1f), onChoose)
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            recognize(Modifier.fillMaxWidth())
            if (onChoose != null) catalogue(Modifier.fillMaxWidth(), onChoose)
        }
    }
}

@Composable
internal fun CorrectionButton(prefix: String, onClick: () -> Unit, title: String = "Уточнить службу") {
    TextButton(onClick = onClick, shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("${prefix}_correct_service")) {
        Icon(Icons.Default.Tune, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(title)
    }
}

/** A saved book can be for an earlier or later service. A live lookup leaves it intact. */
@Composable
internal fun RecognizeNow(prefix: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .testTag("${prefix}_recognize_now")) {
        Icon(Icons.Default.Hearing, null, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text("Что сейчас в храме?")
    }
}
