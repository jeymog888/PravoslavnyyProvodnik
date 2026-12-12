package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.*
import java.time.*

private enum class HelpPage { QUESTION, OBSERVE, ANSWER, UNSURE, BY_CLOCK, TIME, SIGHTS, NAMES, EDIT, REMOVE }

private data class HelpDraft(
    val kind: WorshipKind, val start: String, val eveningMatins: Boolean, val enteredHere: Boolean
) : java.io.Serializable

/** The observed clue, a time used for lookup and the personal draft are independent.
 * Only an explicit save or confirmed removal may touch a parish's personal record. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingHelpSheet(
    church: Parish?, date: LocalDate, now: Instant, guidance: ReadingGuidance,
    onDismiss: () -> Unit, onRead: (WorshipKind, Boolean) -> Unit,
    onReadFromClue: ((LocalDate, WorshipKind, Boolean, ReadingClue) -> Unit)?,
    onSave: ((LocalDate, PersonalReading?) -> Boolean)?, startWithTime: Boolean = false
) {
    val existing = guidance.choice
    var trail by rememberSaveable { mutableStateOf(listOf(when {
        startWithTime -> HelpPage.TIME
        existing != null -> HelpPage.EDIT
        else -> HelpPage.QUESTION
    })) }
    val page = trail.last()
    val inTimeHints = HelpPage.SIGHTS in trail
    var scenes by rememberSaveable { mutableStateOf(listOf(TempleScene.START)) }
    val scene = scenes.last()
    val chalice = scene == TempleScene.CUP || scene == TempleScene.WAIT_CUP
    var expanded by rememberSaveable { mutableStateOf(false) }
    // Trying a phrase must not collapse the long list or scroll it back to the top.
    var otherWords by rememberSaveable { mutableStateOf(false) }
    val wordsScroll = rememberScrollState()
    val scenesScroll = rememberScrollState()
    val timeScroll = rememberScrollState()
    var clue by rememberSaveable { mutableStateOf<ReadingClue?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(existing?.kind ?: WorshipKind.LITURGY) }
    var start by rememberSaveable { mutableStateOf(existing?.time.orEmpty()) }
    var eveningMatins by rememberSaveable { mutableStateOf(existing?.eveningMatins ?: false) }
    var enteredHere by rememberSaveable { mutableStateOf(false) }
    var suspendedDraft by rememberSaveable { mutableStateOf<HelpDraft?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    val zone = remember(church?.timezone) {
        runCatching { ZoneId.of(church?.timezone ?: ZoneId.systemDefault().id) }.getOrDefault(ZoneId.of("Europe/Moscow"))
    }
    val localNow = now.atZone(zone)
    val today = date == localNow.toLocalDate()
    val canSave = church != null && onSave != null
    val knownTime = personalReadingTime(query)?.let(LocalTime::parse)
    val signals = remember(guidance.options, date, now.epochSecond / 60, church) {
        if (church == null && today) ServiceReadingSuggestions.forVisitor(date, localNow.toLocalTime())
        else guidance.options
    }
    // Keep answers in place while the visitor reads, even if a refresh finishes in the background.
    val clues = remember(church?.id, date) { ServiceReadingSuggestions.cluesFor(signals) }
    val answer = clue.takeIf { page == HelpPage.ANSWER }
    val lookupTime = knownTime.takeIf { page == HelpPage.TIME }
    val options = remember(lookupTime, answer, church, date, now.epochSecond / 60, guidance, signals) {
        when {
            answer == null && lookupTime == null -> signals
            church != null -> ServiceReadingSuggestions.rank(
                if (guidance.disputed) church.copy(schedule = emptyList()) else church, now, date,
                guidance.history, answer, time = lookupTime, regular = guidance.regular,
                previousPublications = guidance.previousPublications
            )
            answer != null -> ServiceReadingSuggestions.recognize(answer, date, localNow.toLocalTime())
            else -> ServiceReadingSuggestions.forVisitor(date, requireNotNull(lookupTime))
        }
    }
    fun go(next: HelpPage) {
        error = null
        trail = trail + next
    }
    fun back() {
        error = null
        if (page == HelpPage.OBSERVE && scenes.size > 1) scenes = scenes.dropLast(1)
        if (page == HelpPage.QUESTION) suspendedDraft?.let { draft ->
            kind = draft.kind
            start = draft.start
            eveningMatins = draft.eveningMatins
            enteredHere = draft.enteredHere
            suspendedDraft = null
            clue = null
            expanded = false
        }
        if (trail.size == 1) onDismiss() else trail = trail.dropLast(1)
    }
    fun questions() {
        error = null
        clue = null
        scenes = listOf(TempleScene.START)
        // Returning to the questions must not discard an edit that opened the guide.
        if (page == HelpPage.EDIT && trail.size == 1) {
            otherWords = false
            suspendedDraft = HelpDraft(kind, start, eveningMatins, enteredHere)
            expanded = false
            query = ""
        }
        trail = if (suspendedDraft == null) listOf(HelpPage.QUESTION)
            else listOf(HelpPage.EDIT, HelpPage.QUESTION)
    }
    fun open(selected: WorshipKind, evening: Boolean, hint: ReadingClue? = null) {
        onDismiss()
        if (hint != null && onReadFromClue != null) onReadFromClue(date, selected, evening, hint)
        else onRead(selected, evening)
    }
    fun choose(item: WorshipKind, evening: Boolean? = null) {
        val changingDraft = page == HelpPage.NAMES && trail.getOrNull(trail.lastIndex - 1) == HelpPage.EDIT
        // A live observation may point to a different service from the one being looked up.
        val fromTime = !changingDraft && !inTimeHints && HelpPage.TIME in trail
        if (changingDraft && item == kind) { back(); return }
        val knownEvening = evening ?: knownTime?.takeIf { fromTime }?.let { it.hour >= 12 }
        if (!canSave && (item != WorshipKind.MATINS || knownEvening != null)) {
            open(item, item == WorshipKind.MATINS && knownEvening == true)
            return
        }
        // Keep a start the visitor just supplied, never a different service's stored start.
        val same = existing?.takeIf { it.kind == item }
        val keepInput = changingDraft && enteredHere
        kind = item
        if (!keepInput) {
            start = if (fromTime) knownTime?.toString().orEmpty() else same?.time.orEmpty()
            enteredHere = fromTime && knownTime != null
        }
        eveningMatins = item == WorshipKind.MATINS && (knownEvening ?: same?.eveningMatins ?: (today && localNow.hour >= 12))
        if (item == WorshipKind.MATINS && evening != null && same != null && same.eveningMatins != evening && !fromTime)
            start = ""
        if (changingDraft) back() else go(HelpPage.EDIT)
    }
    fun observe(item: TempleAnswer) {
        if (item.next != null) {
            scenes = scenes + item.next
            go(HelpPage.OBSERVE)
        } else {
            clue = item.clue
            go(HelpPage.ANSWER)
        }
    }
    val likely = remember(church?.id, date) { signals.firstOrNull { it.hasBasis && !guidance.disputed }?.kind }
    val first = options.firstOrNull()
    val title = when (page) {
        HelpPage.QUESTION -> when {
            !today -> "Какую службу вы ищете?"
            expanded -> "Какие слова вы узнали?"
            else -> "Что вы видите или слышите?"
        }
        HelpPage.OBSERVE -> scene.question
        HelpPage.ANSWER -> when {
            first == null -> "Подберём другой текст"
            options.size == 1 -> first.kind.title
            answer == ReadingClue.BEFORE_LITURGY -> "Какие слова слышны?"
            else -> "Что больше похоже?"
        }
        HelpPage.UNSURE -> when (scene) {
            TempleScene.CUP, TempleScene.WAIT_CUP -> "Что вы видите?"
            TempleScene.GOSPEL_BOOK, TempleScene.PRAYER, TempleScene.MORNING ->
                "На что обратить внимание?"
            else -> "Что вы заметили?"
        }
        HelpPage.BY_CLOCK -> "Что подходит по времени?"
        HelpPage.TIME -> "Во сколько начало?"
        HelpPage.SIGHTS -> "Что вы видите?"
        HelpPage.NAMES -> "Выберите службу"
        HelpPage.EDIT -> if (canSave) "Мой выбор" else "Когда служат утреню?"
        HelpPage.REMOVE -> "Убрать мой выбор?"
    }
    GuideModalSheet(onDismiss) {
        fun previous() {
            when {
                page == HelpPage.QUESTION && expanded && otherWords && trail.size == 1 -> otherWords = false
                page == HelpPage.QUESTION && expanded && trail.size == 1 -> expanded = false
                else -> back()
            }
        }
        androidx.activity.compose.BackHandler(enabled = trail.size > 1 || expanded, onBack = ::previous)
        key(page, scene, expanded) {
            val scroll = when {
                page == HelpPage.TIME -> timeScroll
                page != HelpPage.QUESTION -> rememberScrollState()
                expanded -> wordsScroll
                else -> scenesScroll
            }
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(scroll)
                .padding(horizontal = 20.dp).padding(bottom = 24.dp).testTag("reading_help")
                .semantics {
                    paneTitle = if (page == HelpPage.ANSWER && options.size == 1) "Возможная служба — $title" else title
                }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HelpHeading(title, page == HelpPage.ANSWER && options.size == 1,
                    if (trail.size > 1 || page == HelpPage.QUESTION && expanded) ::previous else null, onDismiss)
                if (page in setOf(HelpPage.TIME, HelpPage.EDIT, HelpPage.REMOVE) || !today) {
                    Text(listOfNotNull(date.format(readingDateFormat), church?.shortName).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when (page) {
                    HelpPage.QUESTION -> {
                        if (today) {
                            if (!expanded) ObservationRows(TempleObservations.choices(TempleScene.START, likely), ::observe, showIcons = true)
                            ClueChoices(clues, expanded, { expanded = !expanded }, otherWords, { otherWords = !otherWords },
                                ::observe, { go(HelpPage.UNSURE) })
                        } else {
                            OtherReadings(signals.filter { it.hasBasis && !guidance.disputed }, date) { selected, evening ->
                                open(selected, evening)
                            }
                        }
                        KnownDetails({ go(HelpPage.TIME) }, { go(HelpPage.NAMES) })
                    }
                    HelpPage.OBSERVE -> {
                        if (scene == TempleScene.MERCY) {
                            PrayerExchange()
                            Text("Так молятся на разных службах. Можно про себя повторить ответ хора.",
                                style = MaterialTheme.typography.bodyMedium)
                        } else if (scene == TempleScene.CENSER) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                TempleObjectArt(TempleObject.CENSER, Modifier.size(82.dp))
                                ServiceText(requireNotNull(scene.hint), Modifier.weight(1f).testTag("censer_meaning"))
                            }
                            Text("Так бывает на разных службах. Что ещё вы заметили?",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else scene.hint?.let { ServiceText(it, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        ObservationRows(TempleObservations.choices(scene, likely), ::observe,
                            showIcons = scene == TempleScene.CUP && LocalDensity.current.fontScale < 1.3f,
                            objects = scene == TempleScene.PROCESSION)
                        TextButton(onClick = { go(HelpPage.UNSURE) }, modifier = Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp).testTag("reading_help_unsure")) {
                            if (chalice) {
                                Icon(Icons.Default.Visibility, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("На что посмотреть?")
                            } else Text(if (scene == TempleScene.READER) "Не разбираю слов" else "Не знаю. На что обратить внимание?")
                        }
                    }
                    HelpPage.SIGHTS, HelpPage.UNSURE -> {
                        // The clock may itself have been reached through a specific scene.
                        // Start with all sights here, preserving that earlier branch for Back.
                        val compare = if (page == HelpPage.SIGHTS) emptyList() else when (scene) {
                            TempleScene.CUP, TempleScene.WAIT_CUP -> listOf(ReadingClue.GREAT_ENTRANCE, ReadingClue.COMMUNION)
                            TempleScene.GOSPEL_BOOK -> listOf(ReadingClue.GOSPEL, ReadingClue.MATINS_GOSPEL)
                            TempleScene.PRAYER -> listOf(ReadingClue.LORDS_PRAYER, ReadingClue.VESPERS_PRAYER)
                            TempleScene.MORNING -> listOf(ReadingClue.THIRD_PSALM, ReadingClue.SIXTH_PSALM, ReadingClue.OPENING)
                            else -> emptyList()
                        }
                        if (compare.isNotEmpty()) {
                            if (!chalice) Text("Можно немного подождать. Если заметите один из этих признаков, выберите его.")
                            compare.forEach { possible ->
                                val prompt = when (possible) {
                                    ReadingClue.GREAT_ENTRANCE -> "Он выходит сбоку и идёт к центральным дверям."
                                    ReadingClue.COMMUNION -> "Священник стоит на месте. К нему подходят по одному."
                                    ReadingClue.THIRD_PSALM -> "Тихо читает один человек. Дальше можно услышать «Вонми молению моему»."
                                    ReadingClue.SIXTH_PSALM -> "Тихо читает один человек. Дальше звучит «И в силе Твоей суди ми»."
                                    ReadingClue.OPENING -> "Вместо долгого чтения слышны короткие просьбы. На каждую хор отвечает «Господи, помилуй»."
                                    ReadingClue.LORDS_PRAYER -> "Если после молитвы из алтаря вынесут Чашу, возможно, начинается Причащение."
                                    ReadingClue.VESPERS_PRAYER -> "Если в храме станет темнее и один человек начнёт долго читать, возможно, за вечерней следует утреня."
                                    else -> ServiceReadingSuggestions.recognize(possible, date, localNow.toLocalTime())
                                        .firstOrNull()?.let { ServiceMoments.forService(it.kind).find { part -> part.clue == possible }?.cue }
                                }
                                val sight = if (chalice) templeSights.firstOrNull { it.clue == possible } else null
                                val label = if (possible == ReadingClue.GREAT_ENTRANCE) "Священник несёт Чашу" else possible.label
                                if (prompt != null) ArrivalAction(label, sight?.icon ?: Icons.Default.Hearing, {
                                    clue = possible
                                    go(HelpPage.ANSWER)
                                }, Modifier.testTag("compare_${possible.name}"), subtitle = prompt)
                            }
                        } else {
                            val sights = remember(likely) {
                                if (likely == WorshipKind.VIGIL || likely == WorshipKind.MATINS || likely == WorshipKind.VESPERS)
                                    templeSights.sortedBy { it.clue !in listOf(ReadingClue.SIX_PSALMS, ReadingClue.MATINS_GOSPEL) }
                                else templeSights
                            }
                            Text("Слова разбирать необязательно. Можно немного понаблюдать.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            val observations = sights.map { TempleObservations.withoutWords(it.clue, it.title) }
                                .filterNot { page != HelpPage.SIGHTS && it.next != null && it.next in scenes }
                            ObservationRows(observations, ::observe, showIcons = true)
                        }
                        if (page == HelpPage.SIGHTS) {
                            TextButton(onClick = ::back, modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp).testTag("reading_help_return_time")) { Text("Вернуться ко времени") }
                        } else if (!inTimeHints) {
                            TextButton(onClick = { go(HelpPage.BY_CLOCK) }, modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp).testTag("reading_help_clock")) { Text("Подсказать по времени") }
                        }
                    }
                    HelpPage.BY_CLOCK -> {
                        val supported = signals.filter { it.hasBasis && !guidance.disputed }
                        if (supported.isEmpty()) {
                            Text("Одного времени сейчас мало. Сравните то, что вы слышите, с короткими описаниями служб.")
                            var showGuide by rememberSaveable { mutableStateOf(false) }
                            OutlinedButton(onClick = { showGuide = true }, modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 52.dp).testTag("reading_help_compare")) { Text("Как различить службы") }
                            if (showGuide) GuideMomentPicker(onDismiss = { showGuide = false })
                        } else {
                            Text("Это возможные варианты. Выберите тот, который узнаёте.",
                                style = MaterialTheme.typography.bodyMedium)
                            OtherReadings(supported, date, audible = true) { selected, evening -> open(selected, evening) }
                        }
                        KnownDetails({ go(HelpPage.TIME) }, { go(HelpPage.NAMES) })
                        RetryAnswer { expanded = true; questions() }
                    }
                    HelpPage.ANSWER -> {
                        if (first == null) {
                            Text("Для этой даты нет подходящей подсказки.")
                        } else if (options.size > 1) {
                            if (answer == ReadingClue.BEFORE_LITURGY) {
                                Text("Перед литургией часто читают две короткие службы подряд. Их называют часами.",
                                    style = MaterialTheme.typography.bodyMedium)
                                options.forEach { option ->
                                    val psalm = if (option.kind == WorshipKind.HOUR3) ReadingClue.THIRD_PSALM else ReadingClue.SIXTH_PSALM
                                    ArrivalAction(psalm.label, Icons.Default.Hearing, { open(option.kind, false, psalm) },
                                        Modifier.testTag("compare_${psalm.name}"), subtitle = readingLabel(option.kind))
                                }
                            } else {
                                Text("Вечером могут соединять несколько служб. Выберите текст по тому, что узнаёте.",
                                    style = MaterialTheme.typography.bodyMedium)
                                OtherReadings(options, date, audible = true) { selected, evening -> open(selected, evening) }
                            }
                        } else {
                            val part = ServiceMoments.forService(first.kind).singleOrNull { it.clue != null && it.clue == answer }
                            if (part != null) {
                                Text(part.name, Modifier.testTag("observed_moment").semantics {
                                    heading(); liveRegion = LiveRegionMode.Polite
                                }, style = MaterialTheme.typography.headlineMedium)
                            }
                            ServiceText(first.reason, Modifier.testTag("observed_meaning"))
                            Button(onClick = { open(first.kind, isEveningMatins(first, date), answer) },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("reading_help_open")) {
                                Text("Открыть текст службы")
                            }
                            GuideMomentAction(first.kind, answer, "answer_moment", label = "Что происходит и что дальше")
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            if (canSave) OutlinedButton(
                                onClick = { choose(first.kind, isEveningMatins(first, date)) },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reading_help_remember")
                            ) { Text("Запомнить для себя") }
                        }
                        RetryAnswer(if (inTimeHints) ::back else ::questions)
                    }
                    HelpPage.TIME -> {
                        val localIssue = if (church != null && knownTime != null &&
                            ScheduleTime.instant(date, knownTime, zone) == null) invalidLocalTime else null
                        ServiceTimeField(query, { query = it }, "reading_help_known_time", "reading_help_error",
                            "Начало", "Например, 930 или 09:30.", if (church == null) "Местное время" else "По времени храма",
                            localIssue = localIssue)
                        if (knownTime != null && localIssue == null) {
                            val supported = options.filter { it.hasBasis }
                            TimeSuggestions(supported, today) { option ->
                                choose(option.kind, isEveningMatins(option, date))
                            }
                        }
                        FlowActions {
                            if (today) TextButton(onClick = { go(HelpPage.SIGHTS) }, modifier = Modifier
                                .heightIn(min = 48.dp).testTag("reading_help_time_sights")) { Text("Не разбираю слов") }
                            TextButton(onClick = { go(HelpPage.NAMES) }, modifier = Modifier
                                .heightIn(min = 48.dp).testTag("reading_help_manual")) {
                                Text(if (today) "Знаю название" else "Выбрать по названию")
                            }
                        }
                    }
                    HelpPage.NAMES -> ServiceNames(kind.takeIf { trail.getOrNull(trail.lastIndex - 1) == HelpPage.EDIT }) { choose(it) }
                    HelpPage.EDIT -> {
                        val parsed = personalReadingTime(start)
                        val evening = kind == WorshipKind.MATINS && (parsed?.let { LocalTime.parse(it).hour >= 12 } ?: eveningMatins)
                        val record = church?.let { PersonalReading(it.id, date.toString(), kind, parsed, evening) }
                        val localIssue = if (record != null && !record.validFor(church)) invalidLocalTime else null
                        if (canSave) {
                            OutlinedButton(onClick = { go(HelpPage.NAMES) }, shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("reading_help_kind")) {
                                Text(kind.title, Modifier.weight(1f))
                                Icon(Icons.Default.ExpandMore, "Выбрать службу")
                            }
                            ServiceTimeField(start, {
                                if (it != start) enteredHere = true
                                start = it
                                error = null
                            }, "reading_help_time", "reading_help_error", "Начало", "Если не знаете время, оставьте поле пустым.",
                                "По времени храма", optional = true, localIssue = localIssue)
                        }
                        if (kind == WorshipKind.MATINS && parsed == null) {
                            MatinsPeriod(eveningMatins) { eveningMatins = it; error = null }
                        }
                        if (record != null && onSave != null) {
                            val valid = localIssue == null && (start.isBlank() || parsed != null)
                            val replacing = existing != null && existing != record
                            if (replacing) Text("Сейчас выбрано · ${existing?.summary()}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            error?.let { TimeFormError(it, "reading_help_error") }
                            Button(enabled = valid, onClick = {
                                if (valid) {
                                    if (onSave(date, record)) onDismiss()
                                    else error = "Не удалось сохранить выбор на телефоне. Попробуйте ещё раз."
                                }
                            }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .testTag("reading_help_save")) {
                                Text(if (replacing) "Заменить мой выбор" else "Сохранить для себя")
                            }
                        }
                        OutlinedButton(onClick = {
                            val hint = clue?.takeIf { HelpPage.ANSWER in trail && signalsForClue(it, date, localNow, kind, evening) }
                            open(kind, evening, hint)
                        }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .testTag("reading_help_read_only")) {
                            Text(if (canSave) "Открыть без сохранения" else "Открыть текст")
                        }
                        if (existing != null && canSave) {
                            TextButton(onClick = { go(HelpPage.REMOVE) },
                                modifier = Modifier.fillMaxWidth().testTag("reading_help_remove")) { Text("Убрать мой выбор") }
                        }
                        if (trail.size == 1) TextButton(onClick = ::questions, modifier = Modifier.fillMaxWidth()
                            .testTag("reading_help_retry")) { Text(if (today) "Узнать службу по подсказкам" else "Подобрать другой текст") }
                    }
                    HelpPage.REMOVE -> {
                        Text("${existing?.summary().orEmpty()} · только ваша запись на телефоне. Расписание храма сохранится.",
                            style = MaterialTheme.typography.bodyMedium)
                        error?.let { TimeFormError(it, "reading_help_error") }
                        Button(onClick = {
                            if (onSave?.invoke(date, null) == true) onDismiss() else error = "Не удалось убрать запись."
                        }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .testTag("reading_help_confirm_remove")) { Text("Убрать запись") }
                        TextButton(onClick = ::back, modifier = Modifier.fillMaxWidth()
                            .testTag("reading_help_keep")) { Text("Оставить как есть") }
                    }
                }
            }
        }
    }
}

private fun PersonalReading.summary() = listOfNotNull(kind.title, time ?:
    if (kind == WorshipKind.MATINS) (if (eveningMatins) "вечером" else "утром") else null).joinToString(" · ")

private fun signalsForClue(clue: ReadingClue, date: LocalDate, now: ZonedDateTime, kind: WorshipKind, evening: Boolean) =
    ServiceReadingSuggestions.recognize(clue, date, now.toLocalTime()).any {
        it.kind == kind && isEveningMatins(it, date) == evening
    }

@Composable
private fun HelpHeading(title: String, result: Boolean, back: (() -> Unit)?, close: () -> Unit) {
    val large = LocalDensity.current.fontScale >= 1.3f
    val label: @Composable (Modifier) -> Unit = { modifier ->
        if (result) {
            Column(modifier) {
                Text("Возможная служба", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(title, Modifier.testTag("reading_help_result").semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
        } else Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(onClick = back, modifier = Modifier.testTag("reading_help_back")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
        }
        if (large) Spacer(Modifier.weight(1f)) else label(Modifier.weight(1f))
        IconButton(onClick = close, modifier = Modifier.testTag("reading_help_close")) { Icon(Icons.Default.Close, "Закрыть") }
    }
    if (large) label(Modifier.fillMaxWidth())
}

@Composable
private fun ObservationRows(answers: List<TempleAnswer>, onChoose: (TempleAnswer) -> Unit,
    showIcons: Boolean = false, objects: Boolean = false) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
        Column {
            answers.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Surface(onClick = { onChoose(item) }, color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(item.tag)
                        .semantics { role = Role.Button }) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = if (objects) 8.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (objects) {
                            val art = when (item.next) {
                                TempleScene.CUP -> TempleObject.CHALICE
                                TempleScene.CARRIED_BOOK -> TempleObject.GOSPEL
                                TempleScene.CENSER -> TempleObject.CENSER
                                else -> null
                            }
                            if (art != null) TempleObjectArt(art, Modifier.size(64.dp))
                        }
                        if (showIcons) when (item.next) {
                            TempleScene.CUP -> GuideGlyph(GuideSign.CUP)
                            TempleScene.WAIT_CUP -> Icon(Icons.Default.Hearing, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                            TempleScene.VOICE, TempleScene.GOSPEL_BOOK, TempleScene.CARRIED_BOOK -> GuideGlyph(GuideSign.BOOK)
                            TempleScene.SONG -> GuideGlyph(GuideSign.SONG)
                            TempleScene.STILL, TempleScene.READER -> GuideGlyph(GuideSign.FLAME)
                            TempleScene.PROCESSION -> TempleObjectArt(TempleObject.CENSER, Modifier.size(28.dp))
                            else -> Unit
                        }
                        if (showIcons) templeSights.firstOrNull { it.clue == item.clue }?.let { sight ->
                            Icon(sight.icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Text(item.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun ClueChoices(clues: List<ReadingClue>, expanded: Boolean, toggle: () -> Unit,
    more: Boolean, toggleMore: () -> Unit, choose: (TempleAnswer) -> Unit, unsure: () -> Unit) {
    FlowActions {
        TextButton(onClick = toggle, modifier = Modifier.testTag("reading_help_more")
            .semantics { stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто" }) {
            Text(if (expanded) "Что я вижу" else "Узнаю слова")
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
        TextButton(onClick = unsure, modifier = Modifier.testTag("reading_help_unsure")) { Text("Не разбираю слов") }
    }
    if (expanded) {
        val words = clues.filter { it in setOf(ReadingClue.CHERUBIC, ReadingClue.CREED, ReadingClue.QUIET_LIGHT) }
        val common = listOf(TempleAnswer("«Отче наш…»", next = TempleScene.PRAYER),
            TempleAnswer("«Господи, помилуй»", next = TempleScene.MERCY))
        fun choice(item: ReadingClue) = TempleAnswer(item.label, clue = item, direct = true)
        val morning = listOf(ReadingClue.THIRD_PSALM, ReadingClue.SIXTH_PSALM, ReadingClue.OPENING)
        val primary = if (clues.firstOrNull() in morning) morning else words
        ObservationRows(common + primary.map(::choice), choose)
        TextButton(onClick = toggleMore, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .testTag("reading_help_others").semantics { stateDescription = if (more) "Развёрнуто" else "Свёрнуто" }) {
            Text(if (more) "Свернуть подсказки" else "Другие слова и действия")
            Icon(if (more) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
        if (more) ObservationRows((clues - primary.toSet()).map(::choice), choose)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

@Composable
private fun KnownDetails(byTime: () -> Unit, byName: () -> Unit) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    FlowActions {
        OutlinedButton(onClick = byTime, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("reading_help_by_time")) { Text("Знаю время") }
        OutlinedButton(onClick = byName, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("reading_help_manual")) { Text("Знаю название") }
    }
}

private fun timeCue(kind: WorshipKind): String = when (kind) {
    WorshipKind.LITURGY -> ReadingClue.OPENING.label
    WorshipKind.VIGIL -> "После вечернего пения один человек долго читает в тишине"
    WorshipKind.VESPERS -> ReadingClue.QUIET_LIGHT.label
    WorshipKind.MATINS -> "Становится тише. Один человек читает шесть псалмов подряд"
    WorshipKind.HOUR1, WorshipKind.HOUR3, WorshipKind.HOUR6, WorshipKind.HOUR9 ->
        "Читают ${ServiceMoments.hourOpening(kind)}"
}

@Composable
private fun TimeSuggestions(options: List<ReadingSuggestion>, today: Boolean, select: (ReadingSuggestion) -> Unit) {
    val heading = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    if (options.isEmpty()) {
        Text("По времени сложно определить службу.", style = MaterialTheme.typography.titleMedium, modifier = heading)
        return
    }
    // Keep an exact parish match visible. Only comparison lists need progressive disclosure.
    val commonReason = options.map { it.reason }.distinct().singleOrNull()
    var showReasons by rememberSaveable { mutableStateOf(false) }
    if (today && commonReason == null) {
        TextButton(onClick = { showReasons = !showReasons },
            contentPadding = PaddingValues(vertical = 8.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("reading_help_time_reasons").then(heading)
                .semantics {
                    stateDescription = if (showReasons) "Развёрнуто" else "Свёрнуто"
                    onClick(label = if (showReasons) "Скрыть причины" else "Почему эти варианты?", action = null)
                }) {
            Text("Возможные службы", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
            Icon(if (showReasons) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
    } else {
        Text("Возможные службы", style = MaterialTheme.typography.titleMedium, modifier = heading)
    }
    if (today && commonReason != null) Text(commonReason, style = MaterialTheme.typography.bodyMedium)
    ServiceOptions(options.map { option ->
        val detail = when {
            !today -> option.reason
            showReasons && commonReason == null -> "${timeCue(option.kind)}\n${option.reason}"
            else -> timeCue(option.kind)
        }
        ServiceOption(option.kind.title, detail, "at_time_${option.kind.name}")
    }) { select(options[it]) }
}

@Composable
private fun OtherReadings(options: List<ReadingSuggestion>, date: LocalDate, audible: Boolean = false,
    select: (WorshipKind, Boolean) -> Unit) {
    ServiceOptions(options.mapIndexed { index, item ->
        val evening = isEveningMatins(item, date)
        val label = if (item.kind == WorshipKind.MATINS && evening) "Утреня вечером" else item.kind.title
        val description = if (!audible) item.reason else when (item.kind) {
            WorshipKind.LITURGY -> "После «Благословенно Царство…» хор отвечает на просьбы. Позже вместе поют «Верую…»"
            WorshipKind.VIGIL -> "Сначала поют «Свете тихий…», а позже один чтец читает шесть псалмов"
            else -> ServiceMoments.forService(item.kind).first().cue
        }
        ServiceOption(label, description, "reading_help_alternative_$index")
    }) { index ->
        val item = options[index]
        select(item.kind, isEveningMatins(item, date))
    }
}

@Composable
private fun RetryAnswer(retry: () -> Unit) {
    TextButton(onClick = retry, modifier = Modifier.fillMaxWidth().testTag("reading_help_retry")) {
        Text("Вернуться к подсказкам")
    }
}

@Composable
private fun ServiceNames(current: WorshipKind?, select: (WorshipKind) -> Unit) {
    val services = listOf(WorshipKind.LITURGY, WorshipKind.VIGIL, WorshipKind.VESPERS, WorshipKind.MATINS)
    ServiceOptions(services.map { item ->
        val detail = when (item) {
            WorshipKind.LITURGY -> "Служба, на которой причащаются"
            WorshipKind.VIGIL -> "Вечерня и утреня вместе"
            WorshipKind.VESPERS -> "Благодарят за прошедший день"
            else -> "Читают шесть псалмов. Бывает и вечером"
        }
        ServiceOption(item.title, detail, "choose_${item.name}", current?.let { it == item })
    }) { select(services[it]) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Часы", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text("Так называют короткие службы. Номер часа не указывает время начала.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    FlowActions {
        listOf(WorshipKind.HOUR1, WorshipKind.HOUR3, WorshipKind.HOUR6, WorshipKind.HOUR9).forEach { item ->
            TimeChoice(item.title, item == current, "choose_${item.name}") { select(item) }
        }
    }
}

@Composable
private fun MatinsPeriod(evening: Boolean, change: (Boolean) -> Unit) {
    Text("Для утрени вечером нужен текст следующего церковного дня.", style = MaterialTheme.typography.bodyMedium)
    FlowActions(Modifier.selectableGroup()) {
        TimeChoice("Утром", !evening, "matins_morning") { change(false) }
        TimeChoice("Вечером", evening, "matins_evening") { change(true) }
    }
}

private const val invalidLocalTime = "Уточните местное время для этой даты."

private data class ServiceOption(val title: String, val detail: String, val tag: String, val current: Boolean? = null)

/** Keep the descriptions on one reading edge. The current item only exists during an edit. */
@Composable
private fun ServiceOptions(items: List<ServiceOption>, select: (Int) -> Unit) {
    if (items.isEmpty()) return
    val large = LocalDensity.current.fontScale >= 1.3f
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
        Column {
            items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                val active = item.current == true
                Surface(onClick = { select(index) },
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(item.tag)
                        .semantics {
                            role = Role.Button
                            if (item.current != null) selected = item.current
                        }) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall)
                            Text(item.detail, style = MaterialTheme.typography.bodySmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (active) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.onPrimary)
                        else if (!large) Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
