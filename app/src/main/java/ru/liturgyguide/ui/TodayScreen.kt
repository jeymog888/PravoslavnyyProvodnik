package ru.liturgyguide.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Explore
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.*
import ru.liturgyguide.service.UserServiceStart
import ru.liturgyguide.service.PersonalReading
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.book.*
import ru.liturgyguide.service.schedule.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(church: Parish?, now: Instant, internetSchedule: InternetScheduleState?,
    importProgress: ScheduleImportProgress?, lastBook: BookReadingPosition?,
    onFindChurch: () -> Unit, onChurchDetails: () -> Unit,
    onOpenBook: (LocalDate, WorshipKind, Boolean) -> Unit,
    onResumeBook: (BookReadingPosition) -> Unit, onRefresh: () -> Unit,
    onResumeLegacy: (() -> Unit)?, bottomBar: @Composable () -> Unit,
    userStarts: List<UserServiceStart> = emptyList(), readingNotice: String? = null,
    onOpenScheduleSource: (() -> Unit)? = null, legacyReadingSummary: String? = null,
    onSetScheduleSource: ((String) -> Unit)? = null,
    onOpenService: ((ParishService) -> Unit)? = null,
    onReviewScheduleSources: (() -> Unit)? = null, sourceReviewParish: Parish? = null,
    sourceSearchActive: Boolean? = null,
    onSourceSearchDrawn: ((androidx.compose.ui.geometry.Rect, androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    onOpenScheduleUrl: ((String) -> Unit)? = null,
    onSourceSearchInteraction: () -> Boolean = { true },
    personalReadings: List<PersonalReading> = emptyList(),
    onReadFromClue: ((LocalDate, WorshipKind, Boolean, ReadingClue) -> Unit)? = null,
    onSaveReading: ((LocalDate, PersonalReading?) -> Boolean)? = null,
    onToggleDark: (() -> Unit)? = null,
    visitNow: () -> Instant = { now },
    onVisitSchedule: ((LocalDate) -> Unit)? = null) {
    val zone = remember(church?.timezone) {
        runCatching { ZoneId.of(church?.timezone ?: ZoneId.systemDefault().id) }.getOrDefault(ZoneId.of("Europe/Moscow"))
    }
    val today = now.atZone(zone).toLocalDate()
    var dayOffset by rememberSaveable(church?.id) { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable(church?.id) { mutableStateOf<String?>(null) }
    val date = selectedDay?.let(LocalDate::parse) ?: today.plusDays(dayOffset.toLong())
    val ownState = internetSchedule?.takeIf { it.parishId == church?.id }
    val schedule = church?.let { arrivalSchedule(it, date, now, ownState) }
    val featured = schedule?.featured
    val priorEvents = LocalPublishedHistory.current
    val guidance = remember(church, date, now.epochSecond / 60, ownState, personalReadings, featured, priorEvents) {
        church?.let { readingGuidance(it, date, now, ownState, personalReadings, featured != null, previousPublications = priorEvents) }
    }
    val personalStart = guidance?.choice ?: church?.let { selected ->
        personalStartForDate(userStarts, selected, date)?.let { PersonalReading(it.parishId, it.date, WorshipKind.LITURGY, it.time) }
    }
    val owner = church?.id.orEmpty() + "|" + date
    var helpOwner by rememberSaveable(church?.id) { mutableStateOf<String?>(null) }
    val correct: () -> Unit = { if (onSourceSearchInteraction()) helpOwner = owner }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun selectDay(day: LocalDate) {
        helpOwner = null
        dayOffset = if (day == today.plusDays(1)) 1 else 0
        selectedDay = day.takeUnless { it == today.plusDays(dayOffset.toLong()) }?.toString()
    }
    val posterImport = if (church != null && onSaveReading != null) {
        rememberPosterImport(church, today, onSelect = { day, choice ->
            onSaveReading(day, choice).also { saved ->
                if (saved) {
                    selectDay(day)
                    scope.launch { listState.scrollToItem(0) }
                }
            }
        }, onInteraction = onSourceSearchInteraction, personalReadings = personalReadings, activeDay = date,
            onManualForDay = { day ->
                selectDay(day)
                helpOwner = church.id + "|" + day
            }, onRead = onOpenBook)
    } else null
    // A later publication is a secondary offer for another date. Never let it displace today's help.
    val readingIdentity = remember(church) { church?.let(ScheduleEntityIdentity::fingerprint) }
    val promptOwner = "$readingIdentity|$date"
    val canRetainReading by rememberUpdatedState(featured == null)
    var pressingReading by remember(promptOwner) { mutableStateOf(false) }
    // Observe the card without consuming the button's touch or the list's drag.
    val trackReading = Modifier.pointerInput(promptOwner) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pressingReading = canRetainReading
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
            } finally {
                pressingReading = false
            }
        }
    }
    val readingBeforeSchedule = rememberReadingBeforeSchedule(listState, readingIdentity, date, featured != null,
        readingKey = "today_reading", personalKey = "today_personal", pressingReading = pressingReading)
    val previousPrompt = rememberReachedPrompt(readingIdentity, date, guidance, featured != null,
        readingBeforeSchedule, personalStart != null)
    // Keep an already reached question and its list action together if the first
    // confirmed time appears. Never carry the prompt across dates, parishes or personal choices.
    var questionOwner by rememberSaveable(promptOwner) { mutableStateOf<String?>(null) }
    val showQuestion = readingBeforeSchedule && personalStart == null && date == today && guidance != null &&
        (if (featured == null) guidance.regular.isEmpty() && guidance.prompt(date) == null
         else questionOwner == promptOwner && previousPrompt == null)
    SideEffect { questionOwner = promptOwner.takeIf { showQuestion } }
    // A weekly pattern has no ReadingPrompt to retain. Keep only the action the
    // person reached. Never carry the previous week's hours into a dated service.
    val observationOnly = readingBeforeSchedule && date == today && featured != null &&
        personalStart == null && !showQuestion && previousPrompt == null && guidance != null
    val lateSchedule = previousPrompt != null || (showQuestion && featured != null) || observationOnly
    val inferredYear = schedule?.publication?.let {
        it.yearInferred && (schedule?.saved == true || it.sourceUrl == church?.sourceUrl)
    } == true
    var guideMenu by rememberSaveable { mutableStateOf(false) }
    val visit = remember(church, ownState, now.epochSecond / 60, date) {
        nextVisit(church, ownState, now, date.takeUnless { it == today })
    }?.takeIf { it.startsAt > now && ownState?.publication?.isFresh(now) == true }
    val latestVisit by rememberUpdatedState(visit)
    val latestVisitOwner by rememberUpdatedState(owner)
    var visitStart by rememberSaveable(owner) { mutableStateOf<WorshipKind?>(null) }
    var visitAnchor by rememberSaveable(owner) { mutableStateOf<List<String>?>(null) }
    fun closeVisit() {
        visitStart = null
        visitAnchor = null
    }
    val showVisit: () -> Unit = {
        if (latestVisitOwner == owner && latestVisit == visit && onSourceSearchInteraction() && latestVisit == visit) {
            visitAnchor = visit?.takeIf { it.confirmedAt(church, ownState, visitNow(), date, today) }?.identity(date)
            visitStart = visit?.kind ?: WorshipKind.LITURGY
        }
    }
    var chooserDateIso by rememberSaveable(church?.id) { mutableStateOf<String?>(null) }
    var editingSource by rememberSaveable(church?.id) { mutableStateOf(false) }
    val currentChurchId by rememberUpdatedState(church?.id)
    val sourceChurch = scheduleReviewParish(church, sourceReviewParish)
    val sourceReviewOwner = remember(sourceChurch) { sourceChurch?.let(ScheduleEntityIdentity::fingerprint) }
    val currentSourceReviewOwner by rememberUpdatedState(sourceReviewOwner)
    val chooserDate = chooserDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val kind = featured?.let { ServiceBookSelection.kindFor(it.title) }
    val format = remember { DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru")) }
    val loading = ownState?.loading == true
    val reviewSources = remember(sourceChurch, ownState) {
        sourceChurch != null && hasReviewableScheduleSources(sourceChurch, ownState)
    }
    val reviewAvailable by rememberUpdatedState(reviewSources && sourceSearchActive == null && !loading)
    val selectedHost = remember(church, ownState, reviewSources) {
        if (reviewSources && church != null) churchSourceLink(scheduleSourceFor(church, ownState), null)?.host else null
    }
    val phase = importProgress?.takeIf { it.parishId == church?.id }?.phase
    val loadingTitle = scheduleProgressLabel(phase)

    @Composable fun ReviewOtherSites() {
        // The automatic search strip already owns its own review action and return point.
        if (!reviewSources || sourceSearchActive != null) return
        TextButton(onClick = {
            if (reviewAvailable && currentSourceReviewOwner == sourceReviewOwner && currentChurchId == church?.id)
                (onReviewScheduleSources ?: onChurchDetails)()
        }, enabled = !loading, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .testTag("today_review_schedule_sources")) {
            Text(if (selectedHost == null) "Проверить найденные сайты" else "Посмотреть другие сайты")
        }
    }

    fun open(service: ParishService) {
        if (onOpenService != null && (ServiceBookSelection.kindFor(service.title) != null ||
                ServiceBookSelection.isUnspecifiedEvening(service.title))) {
            onOpenService(service)
            return
        }
        val selectedKind = ServiceBookSelection.kindFor(service.title)
        // The date/kind-only callback cannot carry a mandatory published scope.
        if (selectedKind == null || ServiceBookSelection.readingScope(service.title) != null) {
            if (onSourceSearchInteraction()) chooserDateIso = service.date
        } else onOpenBook(LocalDate.parse(service.date), selectedKind,
            selectedKind == WorshipKind.MATINS && runCatching { LocalTime.parse(service.time).hour >= 12 }.getOrDefault(false))
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, bottomBar = bottomBar) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).guidePage()) {
        sourceSearchActive?.let { searching ->
            ScheduleSourceSearchStrip(searching, ownState?.candidateSearchUnavailable == true,
                onReview = { if (currentSourceReviewOwner == sourceReviewOwner && currentChurchId == church?.id)
                    (onReviewScheduleSources ?: onChurchDetails)() }, onDrawn = onSourceSearchDrawn)
        }
        val config = androidx.compose.ui.platform.LocalConfiguration.current
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val compact = config.screenWidthDp < 360 || fontScale >= 1.4f
        val wide = church != null && config.screenWidthDp >= 600 && config.screenWidthDp > config.screenHeightDp && fontScale <= 1.1f
        val bookmark = lastBook
        val resume: @Composable () -> Unit = {
            if (bookmark != null) {
                val bookDay = LocalDate.parse(bookmark.key.date)
                val bookmarkFormat = if (bookDay.year == today.year) format
                    else DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru"))
                ArrivalAction("Продолжить чтение", Icons.Default.Bookmark, { onResumeBook(bookmark) }, Modifier.testTag("resume_book"),
                    subtitle = bookmark.key.worship.title + " · " + bookDay.format(bookmarkFormat))
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("main_content"), state = listState,
            contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 18.dp, vertical = if (compact) 8.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
            fun personalItem() {
                val start = personalStart ?: return
                item(key = "today_personal") {
                    ArrivalCard(Modifier.testTag("today_personal_card"), accent = true) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Мой выбор", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary)
                            IconButton(onClick = correct, modifier = Modifier.size(48.dp).testTag("today_correct_service")) {
                                Icon(Icons.Default.Edit, "Изменить мой выбор")
                            }
                        }
                        if (featured == null && start.time != null) {
                            Text(start.time, style = MaterialTheme.typography.displaySmall,
                                modifier = Modifier.testTag("today_service_time"))
                        }
                        Text(listOfNotNull(date.format(format), start.time.takeIf { featured != null }, start.kind.title).joinToString(" · "),
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("today_personal_summary"))
                        Text(if (start.time != null) "Начало указано вами" else "Вы выбрали текст без времени начала",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("today_personal_source"))
                        val openPersonal = { onOpenBook(date, start.kind, start.eveningMatins) }
                        Button(onClick = openPersonal, shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("today_open_personal_liturgy")) {
                            Text(readingLabel(start.kind))
                        }
                        if (date == today) RecognizeNow("today") {
                            if (onSourceSearchInteraction()) helpOwner = "$owner|now"
                        } else GuideMomentAction(start.kind, null)
                    }
                }
            }
            fun readingItems() {
                val choose = { if (onSourceSearchInteraction()) chooserDateIso = date.toString() }
                val showHint = personalStart == null && (featured == null || lateSchedule)
                if (showHint && guidance != null) {
                    item(key = "today_reading") {
                        ArrivalCard(trackReading.testTag("today_reading_card")) {
                            if (showQuestion) ReadingByObservation("today", correct, choose, wide)
                            else {
                                // A pattern or a reading suggestion is not a dated service.
                                // Keep the same action above a retained prompt when a time arrives late.
                                val askFirst = date == today && (observationOnly || previousPrompt != null ||
                                    guidance.regular.isNotEmpty() || guidance.prompt(date) != null)
                                if (askFirst) {
                                    Text("Выберите, что видите или слышите в храме.",
                                        style = MaterialTheme.typography.bodyMedium)
                                    Button(onClick = correct, shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("today_correct_service")) {
                                        Text("Узнать службу")
                                    }
                                    if (!observationOnly) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                                if (!observationOnly) {
                                    ReadingHint(guidance, date, "today", if (askFirst) null else correct,
                                        onRead = { worship, evening -> onOpenBook(date, worship, evening) },
                                        onSource = onOpenScheduleUrl, previous = previousPrompt)
                                }
                            }
                        }
                    }
                }
                if (!showQuestion) {
                    val hasText = personalStart != null || kind != null || previousPrompt != null ||
                        (showHint && guidance?.prompt(date) != null)
                    item(key = if (showHint) "today_other_texts" else "today_reading") {
                        Box(if (showHint) trackReading else Modifier.testTag("today_reading_card")) {
                            ArrivalAction(if (hasText) "Выбрать другой текст" else "Открыть список служб",
                                Icons.Default.MenuBook, choose, Modifier.testTag("today_other_services"))
                        }
                    }
                }
                if (lateSchedule) item(key = "today_late_schedule") {
                    Text("Ниже появилось расписание на ${date.format(format)}.",
                        Modifier.padding(horizontal = 12.dp).testTag("today_late_schedule").semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (church == null || onToggleDark != null || !compact) item(key = "today_header") {
                if (wide && bookmark != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1.2f)) { ServiceMasthead(today, onToggleDark) }
                        Box(Modifier.weight(1f)) { resume() }
                    }
                } else ServiceMasthead(today, onToggleDark)
            }
            if (!wide && bookmark != null) item(key = "resume_book") { resume() }
            readingNotice?.let { notice -> item(key = "today_reading_notice") {
                Text(notice, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("reading_restore_notice"))
            } }
            if (church == null) {
                item(key = "today_arrived") { WelcomeToService(correct) }
                item(key = "today_find_church") {
                    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
                        Column {
                            HomeLink("Найти храм", "Расписание и адрес", Icons.Outlined.CalendarMonth, "open_church", onFindChurch)
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            HomeLink("Тексты служб", "Читать без выбора храма", Icons.Outlined.AutoStories, "today_choose_without_church") {
                                if (onSourceSearchInteraction()) chooserDateIso = date.toString()
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            HomeLink("Путеводитель", "Схема храма и разбор служб", Icons.Outlined.Explore, "guest_moments") {
                                if (onSourceSearchInteraction()) guideMenu = true
                            }
                        }
                    }
                }
            } else {
                item(key = "today_church") {
                    SelectedChurchRow(church, "today_church_card", onFindChurch)
                }
                item(key = "today_days") {
                    ServiceDays(today, date, "today_day", onSourceSearchInteraction, church = church,
                        state = ownState, now = now, onOpenService = onOpenService ?: { open(it) }) { selectDay(it) }
                    if (loading || (date == today && (featured == null || lateSchedule) && personalStart == null && sourceSearchActive == null)) {
                        val status = when {
                            loading -> loadingTitle
                            lateSchedule && featured != null -> if (schedule?.saved == true) "Сохранённое время · ${featured.time}"
                                else "В расписании · ${featured.time}"
                            ownState?.publicationRejected == true -> "Уточните время у прихода"
                            ownState?.sourceHasWithdrawals == true -> "В расписании есть изменения"
                            ownState?.sourceChangeBlock == ScheduleSourceChangeBlock.CONFLICT -> "Сайт не подходит этому храму"
                            ownState?.sourceNeedsVerification == true -> "Нужно проверить источник"
                            ownState?.status == InternetScheduleStatus.UNAVAILABLE -> "Не удалось обновить расписание"
                            else -> "Точное время пока неизвестно"
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.Schedule, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag(if (loading) "today_schedule_loading" else "today_schedule_status")
                                    .semantics { liveRegion = LiveRegionMode.Polite })
                        }
                    }
                }
                // Once reached, this group stays in place even if a publication arrives.
                // The published service still receives the primary action.
                personalItem()
                if (readingBeforeSchedule) readingItems()
                item(key = "today_schedule") {
                    ArrivalCard(Modifier.testTag("today_schedule_card"), accent = featured != null && personalStart == null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(if (schedule?.saved == true) "Сохранённое расписание" else "Расписание",
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                            Text(date.format(format), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("today_service_date"))
                        }
                        ownState?.let { ScheduleSourceChangeNotice(it) }
                        if (featured != null) {
                            Text(featured.time, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("today_service_time"))
                            ArrivalServiceHeading(featured.title, "today_service")
                            Text(schedule?.cardNote.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("today_service_relation"))
                            if (inferredYear) {
                                Text("Год не указан - проверьте дату в расписании", style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("schedule_inferred_year"))
                            }
                            val parts = morningTexts(featured)
                            if (parts != null && kind == null) {
                                MorningTextChoice(featured, parts, "today_choose_unknown_service",
                                    onRead = { part -> if (onSourceSearchInteraction()) onOpenBook(date, part, false) },
                                    onAll = { open(featured) })
                            } else if (kind != null) Button(onClick = { open(featured) }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("open_service_book")) {
                                Text(if (onOpenService == null && ServiceBookSelection.readingScope(featured.title) != null)
                                    "Выбрать доступные тексты"
                                else if (onOpenService != null && ServiceBookSelection.readingScope(featured.title) != null)
                                    ServiceBookSelection.readingAction(featured.title)
                                else if (kind == WorshipKind.LITURGY && featured.kind == "service_block") "Открыть литургию" else "Открыть службу")
                            } else OutlinedButton(onClick = { open(featured) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("today_choose_unknown_service")) {
                                Text("Выбрать текст службы")
                            }
                            if (personalStart == null) {
                                if (!lateSchedule)
                                    CorrectionButton("today", correct, if (date == today) "Узнать службу по тому, что слышу" else "Другая служба или время")
                                if (kind != null && ServiceBookSelection.readingScope(featured.title) == null)
                                    GuideMomentAction(kind, null,
                                        tag = if (previousPrompt == null) "moment_explain" else "published_moment_explain")
                            }
                            if (schedule?.knownPartial == true) PartialScheduleNotice(schedule.sourceUrl, onOpenScheduleUrl, "today_service")
                            PublishedServiceScopeNote(featured.title, "today_service")
                            ArrivalServiceSourceTitle(featured.title, "today_service")
                            if (inferredYear && schedule?.knownPartial != true) onOpenScheduleSource?.let { source -> OutlinedButton(onClick = source,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("today_verify_schedule_source")) {
                                Text("Проверить источник")
                            } }
                            schedule?.entries.orEmpty().filterNot { it == featured }.forEach { service ->
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                ArrivalAction(serviceKindTitle(service.title) ?: service.title, Icons.Default.Schedule, { open(service) },
                                    subtitle = serviceActionSubtitle(service.title, service.time + " · " + date.format(format)))
                                PublishedServiceScopeNote(service.title, "today_other_${service.time}")
                            }
                        } else {
                            val hasRule = !guidance?.regular.isNullOrEmpty()
                            val conflict = ownState?.sourceChangeBlock == ScheduleSourceChangeBlock.CONFLICT &&
                                !ownState.publicationRejected && !ownState.sourceHasWithdrawals && !loading
                            if (conflict) ReviewOtherSites()
                            Text(if (hasRule) "Проверить изменения на эту дату" else
                                scheduleEmptyTitle(ownState, schedule?.publication != null || church.schedule.isNotEmpty(), church, schedule?.knownPartial == true),
                                style = if (schedule?.next == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.testTag("today_schedule_empty"))
                            if (schedule?.next == null && !hasRule) {
                                if (schedule?.yearInferred == true) Text("Год не указан - проверьте дату в расписании",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("today_empty_inferred_year"))
                                val description = churchScheduleNote(church, ownState, onOpenScheduleSource != null,
                                    schedule?.knownPartial == true, canClarify = false, canImport = posterImport != null)
                                if (schedule?.knownPartial == true) PartialScheduleNotice(schedule.sourceUrl, onOpenScheduleUrl, "today_empty",
                                    description ?: "Не все записи удалось прочитать. Проверьте выбранную дату на сайте храма")
                                else if (description != null) Text(description, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            schedule?.next?.let { offer ->
                                UpcomingScheduleOffer(offer, "today", onOpenService ?: { open(it) }, onOpenScheduleUrl,
                                    partialDescription = scheduleEmptyDescription(ownState, onOpenScheduleSource != null, church, offer.knownPartial))
                            }
                            if (selectedHost != null && onOpenScheduleSource != null) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Language, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(selectedHost, style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("today_source_host"))
                                }
                            }
                            if (!hasRule) ScheduleCheckReceipt(ownState, church.timezone,
                                Modifier.testTag("today_schedule_checked"), church, null, now, statusAlreadyShown = schedule?.next == null)
                            if (!loading) OutlinedButton(onClick = onRefresh,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("today_refresh_schedule")) {
                                Icon(Icons.Default.Refresh, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text("Обновить расписание")
                            }
                            if (schedule?.knownPartial != true || schedule.sourceUrl == null || onOpenScheduleUrl == null) onOpenScheduleSource?.let { source ->
                                OutlinedButton(onClick = source, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                    .testTag("today_schedule_source")) {
                                    Icon(Icons.Default.OpenInNew, null, Modifier.size(20.dp))
                                    Spacer(Modifier.width(12.dp)); Text("Открыть сайт")
                                }
                            }
                            if (onOpenScheduleSource != null && onSetScheduleSource != null && canChooseUnverifiedScheduleSource(church, ownState)) {
                                Text("Проверьте на сайте, что это расписание вашего храма", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = { if (onSourceSearchInteraction()) editingSource = true },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("today_schedule_source_choice")) {
                                    Icon(Icons.Default.Edit, null, Modifier.size(20.dp))
                                    Spacer(Modifier.width(12.dp)); Text("Указать источник")
                                }
                            }
                            if (onOpenScheduleSource == null && onSetScheduleSource != null) {
                                OutlinedButton(onClick = { if (onSourceSearchInteraction()) editingSource = true },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("today_edit_schedule_website")) {
                                    Icon(Icons.Default.Edit, null, Modifier.size(20.dp))
                                    Spacer(Modifier.width(12.dp)); Text("Указать сайт")
                                }
                            }
                            posterImport?.invoke()
                            if (!conflict) ReviewOtherSites()
                        }
                        if (onOpenService != null && onOpenScheduleUrl != null)
                            ScheduleAgendaEntry(church, ownState, now, onOpenService, onOpenScheduleUrl, onSourceSearchInteraction)
                        if (featured != null) ScheduleCheckReceipt(ownState, church.timezone,
                            Modifier.testTag("today_schedule_checked"), church, featured, now)
                    }
                }
            }
            if (church != null) {
                if (!readingBeforeSchedule) readingItems()
                if (schedule?.entries.isNullOrEmpty() && guidance?.regular.isNullOrEmpty()) item(key = "today_typical") { TypicalScheduleContent(date) }
                item(key = "today_walkthrough") {
                    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
                        HomeLink("Путеводитель", "Схема храма и разбор служб", Icons.Outlined.Explore, "today_moments") {
                            if (onSourceSearchInteraction()) guideMenu = true
                        }
                    }
                }
                item(key = "today_visit") { VisitCard(visit, showVisit) }
                item(key = "today_details") {
                    ArrivalCard(Modifier.testTag("today_details_card")) {
                        Text("О храме", style = MaterialTheme.typography.titleMedium)
                        if (!loading && featured != null) ArrivalAction("Обновить расписание", Icons.Default.Refresh, onRefresh, Modifier.testTag("today_refresh_schedule"))
                        onOpenScheduleSource?.takeIf { featured != null }?.let { source ->
                            ArrivalAction("Расписание на сайте", Icons.Default.OpenInNew, source, Modifier.testTag("today_schedule_source"))
                        }
                        if (featured != null) {
                            posterImport?.invoke()
                            ReviewOtherSites()
                        }
                        ArrivalAction("Сайт и сведения о храме", Icons.Default.Info, onChurchDetails, Modifier.testTag("today_church_details"))
                    }
                }
            }
            if (church == null) item(key = "today_visit") { VisitCard(null, showVisit) }
            onResumeLegacy?.let { resume -> item(key = "today_legacy") {
                ArrivalAction("Прежнее сохраненное чтение", Icons.Default.BookmarkBorder, resume,
                    Modifier.testTag("resume_guide"), subtitle = legacyReadingSummary)
            } }
        }
        }
    }
    visitStart?.let { initial ->
        // A preview opened without a date stays an example. A cancelled or replaced
        // occurrence loses its link even when the new service has the same name.
        val displayed = visit?.takeIf { it.identity(date) == visitAnchor }
        // Today's next published visit can already fall on another day.
        val scheduleDay = displayed?.service?.date?.let(LocalDate::parse) ?: date
        VisitSheet(initial, displayed, church?.shortName?.ifBlank { church.name }, scheduleDay, onClose = ::closeVisit,
            onFindChurch = { closeVisit(); onFindChurch() },
            onVisitSchedule = {
                if (church != null && latestVisitOwner == owner && onSourceSearchInteraction()) {
                    closeVisit()
                    if (onVisitSchedule != null) onVisitSchedule(scheduleDay) else onChurchDetails()
                }
            },
            onPublished = onOpenService?.let { openPublished ->
                { service ->
                    if (displayed != null && displayed.service == service && latestVisit == displayed &&
                        visitAnchor == displayed.identity(date) && latestVisitOwner == owner &&
                        onSourceSearchInteraction() && latestVisit == displayed) {
                        if (displayed.confirmedAt(church, ownState, visitNow(), date, today)) {
                            closeVisit()
                            openPublished(service)
                        } else visitAnchor = null
                    }
                }
            })
    }
    if (guideMenu) GuideMomentPicker(onDismiss = { guideMenu = false })
    val recognizing = helpOwner == "$owner|now" && date == today
    if (helpOwner == owner || recognizing) {
        key(helpOwner) {
            val context = guidance?.let { if (recognizing) it.copy(choice = null) else it }
                ?: ReadingGuidance(null, emptyList(), emptyList(), emptyList(), disputed = false)
            ReadingHelpSheet(church, date, now, context, onDismiss = { helpOwner = null }, onReadFromClue = onReadFromClue,
                onRead = { worship, evening -> onOpenBook(date, worship, evening) },
                onSave = onSaveReading?.takeIf { church != null && !recognizing }?.let { save ->
                    { day, value -> save(day, value).also { saved ->
                        if (saved) scope.launch { listState.scrollToItem(0) }
                    } }
                })
        }
    }
    if (chooserDate != null) ServiceBookChooser(chooserDate, onDismiss = { chooserDateIso = null },
        onEveningMatins = { onOpenBook(chooserDate, WorshipKind.MATINS, true) },
        onSelect = { selectedDate, worship -> onOpenBook(selectedDate, worship, false) })
    if (editingSource && church != null && onSetScheduleSource != null) {
        val editorChurchId = church.id
        ScheduleSourceSheet(churchId = editorChurchId, churchName = church.shortName,
            initialUrl = ownState?.website.orEmpty().ifBlank { church.website }, loading = loading,
            onDismiss = { editingSource = false }, onSubmit = { url ->
                if (currentChurchId == editorChurchId) {
                    editingSource = false
                    onSetScheduleSource(url)
                }
            })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServiceBookChooser(civilDate: LocalDate, onDismiss: () -> Unit, onEveningMatins: (() -> Unit)? = null,
    onSelect: (LocalDate, WorshipKind) -> Unit) {
    val dateTitle = remember(civilDate) { civilDate.format(DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru"))) }
    GuideModalSheet(onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().testTag("service_book_chooser")
            .semantics { paneTitle = "Тексты служб" },
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item("catalog_title") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Тексты на " + dateTitle, style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f).testTag("service_chooser_date").semantics { heading() })
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).testTag("service_chooser_close")) {
                        Icon(Icons.Default.Close, "Закрыть список текстов")
                    }
                }
                Text("Выберите службу для чтения. Время начала уточните в храме.",
                    Modifier.padding(top = 4.dp, bottom = 16.dp).testTag("service_chooser_hint"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(guideServices, key = { _, kind -> kind.name }) { index, kind ->
                val hint = when {
                    kind == WorshipKind.MATINS && onEveningMatins != null -> "Если утреню служат утром"
                    kind == WorshipKind.VIGIL -> "Вечерня, утреня и первый час вместе"
                    else -> guideServiceHint(kind)
                }
                ServiceChoiceRow(kind, hint, "service_book_choose_" + kind.name.lowercase(Locale.ROOT),
                    first = index == 0, last = index == guideServices.lastIndex && onEveningMatins == null) {
                    onDismiss()
                    onSelect(civilDate, kind)
                }
            }
            if (onEveningMatins != null) item("evening_matins") {
                ServiceChoiceRow(WorshipKind.MATINS, "Текст на следующий церковный день",
                    "service_book_choose_evening_matins", first = false, last = true, evening = true) {
                    onDismiss()
                    onEveningMatins()
                }
            }
            item("catalog_hours") {
                Text("Короткие службы · Часы", Modifier.padding(top = 20.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                Text("Число в названии часа не указывает время начала. Прислушайтесь к первым словам.",
                    Modifier.padding(top = 4.dp, bottom = 12.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(guideHours, key = { _, kind -> kind.name }) { index, kind ->
                ServiceChoiceRow(kind, guideServiceHint(kind), "service_book_choose_" + kind.name.lowercase(Locale.ROOT),
                    first = index == 0, last = index == guideHours.lastIndex) {
                    onDismiss()
                    onSelect(civilDate, kind)
                }
            }
        }
    }
}
