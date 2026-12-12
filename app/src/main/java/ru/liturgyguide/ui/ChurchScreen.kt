package ru.liturgyguide.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import ru.liturgyguide.service.ChurchDirectory
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.SavedChurchCodec
import ru.liturgyguide.service.SavedChurchRecord
import ru.liturgyguide.service.UserServiceStart
import ru.liturgyguide.service.PersonalReading
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.book.ServiceBookSelection
import ru.liturgyguide.service.schedule.InternetScheduleState
import ru.liturgyguide.service.schedule.InternetScheduleStatus
import ru.liturgyguide.service.schedule.ScheduleImportProgress
import ru.liturgyguide.service.schedule.ScheduleTransport
import ru.liturgyguide.service.schedule.visitSource
import ru.liturgyguide.service.schedule.ScheduleUrl
import ru.liturgyguide.service.schedule.ScheduleEntityIdentity
import ru.liturgyguide.service.schedule.ScheduleSourceChangeBlock
import ru.liturgyguide.service.schedule.permitsOtherSourceSearch
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChurchScreen(churches: List<Parish>, selectedId: String?, currentDate: LocalDate,
    onSelect: (String, onSelected: () -> Unit) -> ChurchSelectionResult,
    onOpenUrl: (String) -> Unit, onBack: () -> Unit, showBack: Boolean = true, bottomBar: @Composable () -> Unit = {},
    favorites: Set<String> = emptySet(), onToggleFavorite: (String) -> Unit = {},
    onAddChurch: ((SavedChurchRecord) -> Boolean)? = null, onDiscover: (() -> Unit)? = null,
    pickerRequest: Int = 0, userStarts: List<UserServiceStart> = emptyList(),
    onSaveStart: ((UserServiceStart) -> Boolean)? = null, onRemoveStart: ((LocalDate) -> Boolean)? = null,
    personalTimeRequest: Int = 0, onGoToService: (() -> Unit)? = null,
    onReadLiturgy: ((LocalDate) -> Unit)? = null,
    readingEntryLabel: (LocalDate) -> String = { "Читать литургию" },
    internetSchedule: InternetScheduleState? = null, onRefreshSchedule: (() -> Unit)? = null,
    onSetScheduleSource: ((String) -> Unit)? = null,
    onConfirmScheduleCandidate: ((String) -> Unit)? = null,
    onDismissScheduleCandidate: ((String) -> Unit)? = null,
    onSelectionCancelled: () -> Unit = {}, searchQuery: String, onSearchQueryChange: (String) -> Unit,
    onOpenService: ((ParishService) -> Unit)? = null, now: Instant? = null,
    onReadServiceText: ((LocalDate, WorshipKind) -> Unit)? = null,
    sourceReviewRequest: Int = 0, sourceReviewIdentity: String? = null, sourceReviewParish: Parish? = null,
    sourceSearchActive: Boolean? = null, sourceSearchOrder: List<String>? = null,
    onReviewSourceSearch: (() -> Unit)? = null,
    onSourceSearchDrawn: ((androidx.compose.ui.geometry.Rect, androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    onSourceSearchInteraction: () -> Boolean = { true },
    onFindOtherScheduleSources: (() -> Unit)? = null, sourceSearchViewKey: Any? = null,
    personalReadings: List<PersonalReading> = emptyList(),
    onReadFromClue: ((LocalDate, WorshipKind, Boolean, ReadingClue) -> Unit)? = null,
    onSaveReading: ((LocalDate, PersonalReading?) -> Boolean)? = null,
    onReadChoice: ((LocalDate, WorshipKind, Boolean) -> Unit)? = null,
    contactCard: Parish? = null, visitTransport: ScheduleTransport? = null,
    importProgress: ScheduleImportProgress? = null,
    requestedVisitDay: LocalDate? = null, onVisitDayShown: () -> Unit = {}) {
    val church = churches.firstOrNull { it.id == selectedId }
    var picker by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val query = searchQuery
    var locate by remember { mutableStateOf(false) }
    var dayOffset by rememberSaveable(church?.id) { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable(church?.id) { mutableStateOf<String?>(null) }
    var editingDate by rememberSaveable(church?.id) { mutableStateOf<String?>(null) }
    val formDate = editingDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    var handledPickerRequest by rememberSaveable { mutableIntStateOf(0) }
    var handledTimeRequest by rememberSaveable { mutableIntStateOf(0) }
    var selectionFailed by remember { mutableStateOf(false) }
    var details by rememberSaveable(church?.id) { mutableStateOf(false) }
    var editingSource by rememberSaveable(church?.id) { mutableStateOf(false) }
    var chooserDateIso by rememberSaveable(church?.id) { mutableStateOf<String?>(null) }
    val currentChurchId by rememberUpdatedState(church?.id)
    val openSourceEditor: () -> Unit = { if (onSourceSearchInteraction()) editingSource = true }
    // The draft belongs to this screen, even while the sheet uses a separate dialog registry.
    // There is at most one draft, and every explicit close/new attempt removes it.
    val churchDraft = rememberSaveableStateHolder()
    fun selectChurch(id: String): ChurchSelectionResult {
        val result = onSelect(id) {
            churchDraft.removeState("new_church")
            selectionFailed = false; adding = false; picker = false; locate = false; dayOffset = 0; selectedDay = null; onSearchQueryChange("")
        }
        selectionFailed = result == ChurchSelectionResult.FAILED || result == ChurchSelectionResult.STALE
        return result
    }
    val currentCancel by rememberUpdatedState(onSelectionCancelled)
    DisposableEffect(Unit) {
        onDispose { currentCancel() }
    }
    LaunchedEffect(pickerRequest) {
        if (pickerRequest != handledPickerRequest) {
            handledPickerRequest = pickerRequest
            if (onDiscover != null) onDiscover() else picker = true
        }
    }
    LaunchedEffect(personalTimeRequest) {
        if (personalTimeRequest != handledTimeRequest) {
            handledTimeRequest = personalTimeRequest
            if (church != null && onSaveStart != null) {
                churchDraft.removeState("new_church")
                picker = false; adding = false; locate = false; dayOffset = 0; selectedDay = null
                editingDate = currentDate.toString()
            }
        }
    }
    val matches = remember(churches, query, favorites) { ChurchDirectory.search(churches, query, favorites) }
    fun closePicker() {
        onSelectionCancelled()
        churchDraft.removeState("new_church"); picker = false; adding = false; locate = false
    }
    if (picker) GuideModalSheet(::closePicker) {
        if (adding && onAddChurch != null) churchDraft.SaveableStateProvider("new_church") {
            SavedChurchForm(
                onCancel = { onSelectionCancelled(); churchDraft.removeState("new_church"); adding = false },
                onSave = { record -> if (onAddChurch(record)) selectChurch(record.id) else ChurchSelectionResult.FAILED })
        }
        else LazyColumn(Modifier.fillMaxWidth().imePadding().testTag("church_picker"), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Выберите храм", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium)
                    IconButton(onClick = ::closePicker, modifier = Modifier.size(GuideMetrics.target)) {
                        Icon(Icons.Default.Close, "Закрыть список храмов")
                    }
                }
            }
            if (selectionFailed) item {
                Text("Не удалось выбрать храм. Попробуйте еще раз", color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("church_selection_error"))
            }
            item {
                OutlinedTextField(query, { locate = false; onSearchQueryChange(it.take(120)) }, singleLine = true,
                    label = { Text("Название храма или монастыря") },
                    supportingText = { Text(if (locate) "Введите название, чтобы перейти к поиску" else "Поиск среди сохранённых храмов") },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { locate = false; onSearchQueryChange("") }) { Icon(Icons.Default.Close, "Очистить поиск храмов") } },
                    modifier = Modifier.fillMaxWidth().testTag("church_search"))
            }
            if (onDiscover != null) item {
                Button(onClick = { picker = false; locate = false; onDiscover() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("discover_churches")) {
                    Icon(Icons.Default.Search, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text("Найти в сети")
                }
                Text("По названию, городу или рядом с вами", Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onAddChurch != null) item {
                OutlinedButton(onClick = { churchDraft.removeState("new_church"); locate = false; adding = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("add_church")) {
                    Icon(Icons.Default.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Добавить свой храм")
                }
            }
            item {
                TextButton(onClick = { locate = !locate }, modifier = Modifier.testTag("church_locate")) {
                    Icon(Icons.Default.MyLocation, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(if (locate) "Показать весь список" else "Сохранённые храмы рядом")
                }
                if (locate) LocateChurchCard(churches) { id -> selectChurch(id) }
            }
            if (!locate && matches.isEmpty()) item {
                Text("Среди добавленных храмов ничего не найдено", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("church_search_empty"))
                Text(when {
                    onDiscover != null -> "Нажмите \"Найти в сети\" или добавьте храм вручную"
                    onAddChurch != null -> "Попробуйте другое название или добавьте храм вручную"
                    else -> "Попробуйте другое название"
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!locate) itemsIndexed(matches, key = { _, item -> item.id }) { index, option ->
                if (index == 0 || (matches[index - 1].id in favorites) != (option.id in favorites)) {
                    Text(if (option.id in favorites) "Избранные" else "Добавленные храмы", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                }
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
                    Row(Modifier.fillMaxWidth().padding(end = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).heightIn(min = 56.dp).clickable { selectChurch(option.id) }
                            .testTag("church_${option.id}").semantics { role = Role.RadioButton; selected = option.id == selectedId }
                            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(option.shortName, style = MaterialTheme.typography.titleMedium)
                            Text(listOf(option.city, option.address).filter(String::isNotBlank).distinct().joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (option.id == selectedId) Text("Выбран", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = { onToggleFavorite(option.id) }, modifier = Modifier.size(48.dp)
                            .testTag("favorite_${option.id}").semantics {
                                stateDescription = if (option.id in favorites) "В избранном" else "Не в избранном"
                            }) {
                            Icon(if (option.id in favorites) Icons.Default.Star else Icons.Default.StarBorder,
                                if (option.id in favorites) "Убрать из избранного: ${option.shortName}" else "В избранное: ${option.shortName}",
                                tint = if (option.id in favorites) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (church != null && formDate != null && onSaveStart != null) GuideModalSheet({ editingDate = null }) {
        PersonalServiceTimeForm(church = church, currentDate = currentDate, initialDate = formDate,
            userStarts = userStarts, personalReadings = personalReadings, onCancel = { editingDate = null },
            onSave = { record ->
                if (onSaveStart(record)) {
                    selectedDay = record.date
                    editingDate = null
                    true
                } else false
            }, onRemove = onRemoveStart?.let { remove -> { date: LocalDate ->
                if (remove(date)) { editingDate = null; true } else false
            } })
    }
    fun changeChurch() {
        if (!onSourceSearchInteraction()) return
        if (onDiscover != null) onDiscover() else picker = true
    }
    val date = requestedVisitDay ?: selectedDay?.let(LocalDate::parse) ?: currentDate.plusDays(dayOffset.toLong())
    val ownState = internetSchedule?.takeIf { it.parishId == church?.id }
    val arrival = church?.let { arrivalSchedule(it, date, now, ownState) }
    val listState = rememberLazyListState()
    val sourceChurch = scheduleReviewParish(church, sourceReviewParish)
    val sourceReviewOwner = remember(sourceChurch) { sourceChurch?.let(ScheduleEntityIdentity::fingerprint) }
    val currentSourceReviewOwner by rememberUpdatedState(sourceReviewOwner)
    val currentSourceSearchViewKey by rememberUpdatedState(sourceSearchViewKey)
    // A review can free this view's fixed strip; a new view must render its own strip again.
    var reviewedSourceStrip by remember(sourceReviewOwner, sourceSearchViewKey) { mutableStateOf(false) }
    // Retain a deliberate inspection, never a list of suggestions for another building.
    var expandedSourcesOwner by rememberSaveable { mutableStateOf<String?>(null) }
    var handledSourceReview by rememberSaveable(sourceReviewOwner) { mutableIntStateOf(0) }
    val guided = onReadChoice != null && now != null
    val readingFirst = rememberReadingBeforeSchedule(listState, church?.id, date, arrival?.featured != null,
        readingKey = "church_reading", personalKey = "church_personal")
    val sourceGroups = if (sourceChurch != null && ownState != null) scheduleCandidateGroups(sourceChurch, ownState) else emptyList()
    val sourceSectionVisible = sourceChurch != null && ownState != null && onConfirmScheduleCandidate != null &&
        (sourceGroups.isNotEmpty() || ownState.candidateSearchUnavailable && !ownState.loading)
    // A presentation change only: no accepted source or safety notice can enter this branch.
    val compactPending = ownState != null && sourceChurch != null && arrival != null && sourceSectionVisible &&
        sourceGroups.isNotEmpty() && sourceGroups.none { it.conflicts.isNotEmpty() || it.alreadyChosen || it.blockedByHistory } &&
        ownState.candidateSearchIdentity == sourceReviewOwner && church?.schedule?.isEmpty() == true &&
        arrival.entries.isEmpty() && arrival.featured == null && arrival.next == null && ownState.publication == null &&
        ownState.siteBinding == null && sourceChurch.website.isBlank() && ownState.configuredWebsite.isBlank() &&
        ownState.website.isBlank() && ownState.sourceUrl.isBlank() && ownState.customSource.isBlank() && ownState.siteEvidenceUrl.isBlank() &&
        !ownState.loading && !ownState.publicationRejected && !ownState.sourceHasWithdrawals && !ownState.sourceNeedsVerification &&
        ownState.sourceChangeBlock == ScheduleSourceChangeBlock.NONE
    val offerSourceReview = guided && sourceGroups.isNotEmpty()
    val showSourceDetails = !offerSourceReview || expandedSourcesOwner == sourceReviewOwner
    val currentCompactPending by rememberUpdatedState(compactPending)
    // Header (optional), identity, day chips, then the optional retained reading cards.
    val priorEvents = LocalPublishedHistory.current
    val guidance = remember(church, date, now?.epochSecond?.div(60), ownState, personalReadings, arrival?.featured, priorEvents) {
        if (church != null && now != null) readingGuidance(church, date, now, ownState, personalReadings,
            arrival?.featured != null, previousPublications = priorEvents) else null
    }
    val personalStart = guidance?.choice ?: church?.let { selected ->
        personalStartForDate(userStarts, selected, date)?.let { PersonalReading(it.parishId, it.date, WorshipKind.LITURGY, it.time) }
    }
    val hasPersonalCard = personalStart != null
    // Keep saved choices and sourced weekly times close to the date. A guess must not
    // push the publication status or a way of checking it below a long reading card.
    // On another day this is a date-specific manual chooser, never a guess.
    // Keep its position stable as the loading panel turns into an empty result.
    val readingBeforeSchedule = readingFirst &&
        (!guided || date != currentDate || hasPersonalCard || !guidance?.regular.isNullOrEmpty())
    var visit by rememberSaveable(sourceReviewOwner) { mutableStateOf(false) }
    var clarify by rememberSaveable(sourceReviewOwner, date.toString()) { mutableStateOf(false) }
    val contactOwner = remember(contactCard) { contactCard?.let(ScheduleEntityIdentity::fingerprint) }
    val contacts = contactCard?.takeIf { it.id == church?.id && contactOwner == sourceReviewOwner } ?: church
    val contactPhone = contacts?.phone.orEmpty().ifBlank { church?.phone.orEmpty() }
    val visitorSource = remember(sourceChurch, ownState, churches) { sourceChurch?.let { visitSource(it, ownState, churches) } }
    fun openVisit() {
        if (onSourceSearchInteraction()) {
            clarify = false
            visit = true
        }
    }
    fun checkTime() { if (onSourceSearchInteraction()) clarify = true }
    val currentOwner = church?.id.orEmpty() + "|" + date
    var helpOwner by rememberSaveable(church?.id) { mutableStateOf<String?>(null) }
    val correct: () -> Unit = { if (onSourceSearchInteraction()) helpOwner = currentOwner }
    // Both entry points describe what is happening now, independently of any personal plan.
    val onHere: (() -> Unit)? = if (guided && date == currentDate) ({
        if (onSourceSearchInteraction()) {
            clarify = false
            helpOwner = "$currentOwner|now"
        }
    }) else null
    var revealChoice by remember(church?.id) { mutableStateOf<PersonalReading?>(null) }
    fun selectDay(day: LocalDate) {
        helpOwner = null
        revealChoice = null
        dayOffset = if (day == currentDate.plusDays(1)) 1 else 0
        selectedDay = day.takeUnless { it == currentDate.plusDays(dayOffset.toLong()) }?.toString()
    }
    // Apply this explicit hand-off once, even when returning to a previously scrolled parish.
    LaunchedEffect(requestedVisitDay) {
        if (requestedVisitDay != null) {
            selectDay(requestedVisitDay)
            listState.requestScrollToItem(0)
            onVisitDayShown()
        }
    }
    fun saveChoice(day: LocalDate, choice: PersonalReading?): Boolean {
        if (onSaveReading?.invoke(day, choice) != true) return false
        selectDay(day)
        revealChoice = choice
        return true
    }
    val posterImport = if (church != null && onSaveReading != null) {
        rememberPosterImport(church, currentDate, onSelect = ::saveChoice, onInteraction = onSourceSearchInteraction,
            personalReadings = personalReadings, activeDay = date, onRead = onReadChoice, onPick = { clarify = false },
            onManualForDay = if (now == null || onReadChoice == null) null else { day ->
                selectDay(day)
                helpOwner = church.id + "|" + day
            })
    } else null
    val readingOwner = church?.id.orEmpty() + "\u0000" + date.toString()
    // One saved latch retains the full form and its control variants. Source-view
    // replacement must not shrink or repurpose an already composed reading item.
    var fullReadingForm by rememberSaveable(church?.id, date.toString()) { mutableStateOf<String?>(null) }
    val retainedReadingControls = fullReadingForm?.takeIf {
        it.length == readingOwner.length + 3 && it.startsWith(readingOwner + "\u0000")
    }?.takeLast(2)?.takeIf { controls -> controls.all { it == '0' || it == '1' } }
    val hasPersonalReading = hasPersonalCard && onReadLiturgy != null
    val showReadingLiturgy = onReadLiturgy != null && !hasPersonalReading
    val showReadingChooser = churchReadingChooser(arrival?.featured, hasPersonalReading,
        onReadLiturgy != null, onReadServiceText != null, onOpenService != null,
        retainedChooser = retainedReadingControls?.get(1)?.let { it == '1' })
    // The suggestion sits below the schedule here. Its FULL item may have been
    // reached without ever being the first visible row. Preserve the actual book,
    // not the old "primary" bit, which cannot distinguish vespers from liturgy.
    val previousPrompt = if (guided && date == currentDate) rememberReachedPrompt(
        sourceReviewOwner, date, guidance, published = arrival?.featured != null,
        readingFirst = arrival?.featured == null || retainedReadingControls != null, personal = hasPersonalCard
    ) else null
    val readingEntry = when {
        guided && arrival?.featured != null && previousPrompt == null && !hasPersonalCard ->
            if (onReadServiceText != null) ChurchReadingEntry.COMPACT else ChurchReadingEntry.NONE
        else -> churchReadingEntry(church, date, arrival?.featured,
            showLiturgy = showReadingLiturgy, showChooser = showReadingChooser,
            hasChooser = onReadServiceText != null, hasOpenService = onOpenService != null,
            keepFull = retainedReadingControls != null)
    }
    val hasReadingCard = readingEntry != ChurchReadingEntry.NONE
    val firstDayItem = (if (showBack) 0 else 1) + 2
    val readingItems = (if (hasPersonalCard) 1 else 0) + (if (hasReadingCard) 1 else 0)
    val scheduleItemIndex = firstDayItem + if (readingBeforeSchedule) readingItems else 0
    val reviewItemIndex = if (sourceSectionVisible) firstDayItem + 1 + readingItems else scheduleItemIndex
    val currentReviewItemIndex by rememberUpdatedState(reviewItemIndex)
    val reviewScope = key(sourceReviewOwner, sourceSearchViewKey) { rememberCoroutineScope() }

    // Reveal the saved choice, even when its date moves it across a published service.
    // Do not move the reader on a later refresh or a change of parish.
    LaunchedEffect(revealChoice, personalStart, readingBeforeSchedule, reviewItemIndex) {
        val saved = revealChoice ?: return@LaunchedEffect
        if (saved != personalStart) return@LaunchedEffect
        val personalIndex = if (readingBeforeSchedule) firstDayItem else scheduleItemIndex + 1
        listState.scrollToItem(personalIndex)
        revealChoice = null
    }

    LaunchedEffect(sourceReviewRequest, sourceReviewIdentity, sourceReviewOwner, sourceSectionVisible,
        ownState?.loading, reviewItemIndex, sourceSearchViewKey) {
        if (church == null || sourceReviewRequest == 0 || sourceReviewRequest == handledSourceReview ||
            sourceReviewIdentity != null && sourceReviewIdentity != sourceReviewOwner) return@LaunchedEffect
        // A pending request may wait for this attempt, but never reset the person's date.
        if (!sourceSectionVisible && ownState?.loading == true) return@LaunchedEffect
        val reviewView = sourceSearchViewKey
        val reviewOwner = sourceReviewOwner
        val collapseAfterReview = compactPending && sourceSearchActive != null
        expandedSourcesOwner = reviewOwner
        picker = false; adding = false; locate = false
        withFrameNanos { }
        if (currentSourceSearchViewKey !== reviewView || currentSourceReviewOwner != reviewOwner) return@LaunchedEffect
        listState.scrollToItem(currentReviewItemIndex)
        withFrameNanos { }
        if (currentSourceSearchViewKey !== reviewView || currentSourceReviewOwner != reviewOwner) return@LaunchedEffect
        handledSourceReview = sourceReviewRequest
        if (collapseAfterReview && currentCompactPending) reviewedSourceStrip = true
    }
    // Render a new source view with its current captures. Durable day/list/review
    // state and source jobs stay outside this presentation lifetime.
    key(sourceReviewOwner, sourceSearchViewKey) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { Column(Modifier.statusBarsPadding()) {
        if (showBack) PageHeader("Храм", onBack)
    } }, bottomBar = bottomBar) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).guidePage()) {
        if (!reviewedSourceStrip) sourceSearchActive?.let { searching ->
            ScheduleSourceSearchStrip(searching, ownState?.candidateSearchUnavailable == true,
                onReview = { if (currentSourceReviewOwner == sourceReviewOwner && currentChurchId == church?.id) {
                    val review = onReviewSourceSearch
                    if (review != null) review()
                    else {
                        val reviewView = sourceSearchViewKey
                        val reviewOwner = sourceReviewOwner
                        val collapseAfterReview = compactPending
                        expandedSourcesOwner = reviewOwner
                        reviewScope.launch {
                            withFrameNanos { }
                            if (currentSourceSearchViewKey !== reviewView || currentSourceReviewOwner != reviewOwner) return@launch
                            listState.scrollToItem(currentReviewItemIndex)
                            withFrameNanos { }
                            if (currentSourceSearchViewKey === reviewView && currentSourceReviewOwner == reviewOwner &&
                                collapseAfterReview && currentCompactPending) reviewedSourceStrip = true
                        }
                    }
                } },
                onDrawn = onSourceSearchDrawn)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("church_content"), state = listState, contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!showBack) item(key = "church_header") {
                Text("Мой храм", Modifier.testTag("church_title").semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            }
            if (church == null) item(key = "church_find") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ArrivalCard(accent = true) {
                        Text("Когда начинается служба?", style = MaterialTheme.typography.headlineSmall)
                        Text("Выберите храм по названию, городу или рядом с вами. Проверим расписание прихода.",
                            style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = ::changeChurch, shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("change_church")) {
                            Icon(Icons.Default.Search, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text("Найти храм")
                        }
                    }
                    if (onHere != null) ChurchObservationAction("church_guest_recognize", onHere)
                    if (selectionFailed) Text("Не удалось выбрать храм. Попробуйте ещё раз", color = MaterialTheme.colorScheme.error)
                    val starred = churches.filter { it.id in favorites }.take(3)
                    if (starred.isNotEmpty()) {
                        Text("Избранные", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                        starred.forEach { saved ->
                            ArrivalAction(saved.shortName, Icons.Default.Star, { selectChurch(saved.id) },
                                Modifier.testTag("church_favorite_${saved.id}"), subtitle = churchAddressLine(saved).ifBlank { null })
                        }
                    }
                }
            }
            else {
                val schedule = requireNotNull(arrival)
                val entries = schedule.entries
                val featured = schedule.featured
                val cachedPublication = schedule.publication
                fun personalItem() {
                    val start = personalStart ?: return
                    item(key = "church_personal") {
                        ArrivalCard(Modifier.testTag("church_personal_card")) {
                            Text(listOfNotNull(start.time, start.kind.title).joinToString(" · "),
                                style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("personal_start_summary"))
                            Text(if (start.time == null) "Мой выбор · без времени" else "Начало указано вами · " + parishTimeZoneLabel(church, date, start.time),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("personal_start_source"))
                            if (onReadChoice != null || onReadLiturgy != null && start.kind == WorshipKind.LITURGY) {
                                Button(onClick = {
                                    if (onReadChoice != null) onReadChoice(date, start.kind, start.eveningMatins)
                                    else onReadLiturgy?.invoke(date)
                                }, shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("personal_time_to_service")) {
                                    Text(readingLabel(start.kind))
                                }
                            }
                            if (onSaveReading != null) CorrectionButton("church", correct, "Изменить мой выбор")
                        }
                    }
                }
                fun readingItem() {
                    if (readingEntry == ChurchReadingEntry.NONE) return
                    val read = onReadLiturgy
                    val primaryReading = retainedReadingControls?.get(0)?.let { it == '1' }
                        ?: (featured == null || onOpenService == null || read == null && !hasPersonalReading)
                    val choose = { if (onSourceSearchInteraction()) chooserDateIso = date.toString() }
                    item(key = "church_reading") {
                        if (readingEntry == ChurchReadingEntry.COMPACT) Box(Modifier.testTag("church_reading_card")) {
                            ArrivalAction("Выбрать другой текст", Icons.Default.MenuBook, choose,
                                Modifier.testTag("church_other_services"))
                        } else {
                            SideEffect {
                                if (retainedReadingControls == null) fullReadingForm = readingOwner + "\u0000" +
                                    (if (primaryReading) "1" else "0") + (if (showReadingChooser) "1" else "0")
                            }
                            ArrivalCard(Modifier.testTag("church_reading_card"), accent = primaryReading && !hasPersonalReading && !guided) {
                                if (guidance != null && (featured == null || previousPrompt != null) &&
                                    onReadChoice != null && !hasPersonalReading) {
                                    if (date != currentDate && guidance.regular.isEmpty()) {
                                        ArrivalAction("Выбрать службу на ${date.format(readingDateFormat)}", Icons.Default.MenuBook,
                                            correct, Modifier.testTag("church_correct_service"))
                                    } else ReadingHint(guidance, date, "church", correct.takeIf { onHere == null },
                                        onRead = { worship, evening -> onReadChoice(date, worship, evening) },
                                        onSource = onOpenUrl, previous = previousPrompt)
                                } else if (!guided && read != null && showReadingLiturgy) {
                                    if (primaryReading) Button(onClick = { read(date) }, shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("church_read_liturgy")) {
                                        Text(readingEntryLabel(date))
                                    } else OutlinedButton(onClick = { read(date) },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("church_read_liturgy")) { Text("Текст литургии на этот день") }
                                }
                                if (showReadingChooser && !(guided && !hasPersonalReading && featured == null && date != currentDate && guidance?.regular.isNullOrEmpty())) {
                                    if (read == null && primaryReading) Button(onClick = choose, shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("church_other_services")) { Text("Выбрать другой текст") }
                                    else OutlinedButton(onClick = choose,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("church_other_services")) {
                                        Text(if (guided && featured == null && !hasPersonalReading &&
                                            previousPrompt == null && guidance?.prompt(date) == null &&
                                            guidance?.regular.isNullOrEmpty()) "Все тексты служб" else "Выбрать другой текст")
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "church_identity") {
                    ChurchVisitCard(church, ::changeChurch, ::openVisit)
                }
                item(key = "church_days") {
                    ServiceDays(currentDate, date, "schedule", onSourceSearchInteraction,
                        church = church, state = ownState, now = now, onOpenService = onOpenService, choose = ::selectDay)
                }
                // Once reached, this group stays in place even if a publication arrives.
                // The published service still receives the primary action.
                if (readingBeforeSchedule) {
                    personalItem()
                    readingItem()
                }
                item(key = "church_schedule") {
                    if (compactPending && showSourceDetails) Column(Modifier.fillMaxWidth().testTag("church_schedule_card"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(date.format(DateTimeFormatter.ofPattern("d MMMM uuuu, EEEE", Locale.forLanguageTag("ru"))),
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("schedule_date"))
                        Text("Расписание пока не получено", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("church_schedule_empty"))
                        if (onHere != null) ChurchObservationAction("church_recognize_now", onHere)
                    } else ArrivalCard(Modifier.testTag("church_schedule_card")) {
                        val disputedDay = featured == null && schedule.next == null && guidance?.regular.isNullOrEmpty() &&
                            ownState != null && (ownState.publicationRejected || ownState.sourceHasWithdrawals ||
                            ownState.sourceNeedsVerification)
                        val lookingForDay = guided && ownState?.loading == true && featured == null && schedule.next == null &&
                            guidance?.regular.isNullOrEmpty() && !schedule.knownPartial && !schedule.yearInferred && !disputedDay
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (featured != null || !guided) Text(if (schedule.saved) "Сохранённое расписание" else "Расписание",
                                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                                Text(date.format(DateTimeFormatter.ofPattern("d MMMM uuuu, EEEE", Locale.forLanguageTag("ru"))),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("schedule_date"))
                            }
                            if (guided && (!sourceSectionVisible || !showSourceDetails) && onRefreshSchedule != null) {
                                // The refresh and clarification controls have different destinations.
                                // Keep the entire date readable when the text scale needs the width.
                                if (disputedDay && LocalDensity.current.fontScale < 1.3f) TextButton(
                                    onClick = onRefreshSchedule, enabled = ownState?.loading != true,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("refresh_schedule")) {
                                    Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Обновить")
                                } else IconButton(onClick = onRefreshSchedule, enabled = ownState?.loading != true,
                                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.size(48.dp).testTag("refresh_schedule")) {
                                    Icon(Icons.Default.Refresh, "Обновить расписание")
                                }
                            }
                        }
                        ownState?.let { ScheduleSourceChangeNotice(it) }
                        if (featured != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(featured.time, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("church_service_time"))
                                ArrivalServiceHeading(featured.title, "church_service")
                                Text(schedule.relation.orEmpty(), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("church_service_relation"))
                            }
                            if (cachedPublication?.yearInferred == true && (schedule.saved || cachedPublication.sourceUrl == church.sourceUrl)) {
                                Text("Год не указан - проверьте дату в расписании", style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("schedule_inferred_year"))
                            }
                            val parts = morningTexts(featured)
                            if (parts != null && onReadChoice != null && onOpenService != null &&
                                ServiceBookSelection.kindFor(featured.title) == null) {
                                MorningTextChoice(featured, parts, "church_open_service",
                                    onRead = { part -> if (onSourceSearchInteraction()) onReadChoice(date, part, false) },
                                    onAll = { onOpenService(featured) })
                            } else if (onOpenService != null) Button(onClick = { onOpenService(featured) }, shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("church_open_service")) {
                                Text(serviceReadingAction(featured))
                            }
                            if (onHere != null) ChurchObservationAction("church_recognize_now", onHere)
                            if (schedule.knownPartial) PartialScheduleNotice(schedule.sourceUrl, onOpenUrl, "church_service")
                            PublishedServiceScopeNote(featured.title, "church_service")
                            ArrivalServiceSourceTitle(featured.title, "church_service")
                            if (!schedule.knownPartial && cachedPublication?.yearInferred == true && (schedule.saved || cachedPublication.sourceUrl == church.sourceUrl)) {
                                OutlinedButton(onClick = { onOpenUrl(cachedPublication.sourceUrl) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("church_verify_schedule_source")) {
                                    Text("Проверить источник")
                                }
                            } else if (!schedule.knownPartial) {
                                // The URL of the displayed event can differ from a newer website being checked.
                                val publishedUrl = if (schedule.saved) cachedPublication?.sourceUrl.orEmpty() else church.sourceUrl
                                ScheduleUrl.publicSource(publishedUrl)?.let { original ->
                                    TextButton(onClick = { onOpenUrl(original) },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("church_event_source")) {
                                        Icon(Icons.Default.OpenInNew, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(when (val kind = churchSourceLink(original, visitorSource?.url)?.kind ?: ChurchLinkKind.SOURCE) {
                                            ChurchLinkKind.SOURCE -> "Проверить источник"
                                            ChurchLinkKind.SITE, ChurchLinkKind.PAGE -> "Сверить с расписанием прихода"
                                            else -> kind.label
                                        })
                                    }
                                }
                            }
                            if (entries.size > 1) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text("Ещё в этот день", style = MaterialTheme.typography.titleMedium)
                                entries.filterNot { it == featured }.forEach { service ->
                                    if (onOpenService != null) ArrivalAction(serviceKindTitle(service.title) ?: service.title, Icons.Default.Schedule, { onOpenService(service) },
                                        subtitle = serviceActionSubtitle(service.title, service.time))
                                    else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(service.time, style = MaterialTheme.typography.labelLarge)
                                        Text(serviceKindTitle(service.title) ?: service.title, style = MaterialTheme.typography.bodyLarge)
                                        serviceSourceTitle(service.title)?.let { Text("В расписании храма: " + it, style = MaterialTheme.typography.bodyMedium) }
                                    }
                                    PublishedServiceScopeNote(service.title, "church_other_${service.time}")
                                }
                            }
                        } else {
                            val source = scheduleSourceFor(church, ownState)
                            if (lookingForDay) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text(scheduleProgressLabel(importProgress?.takeIf { it.parishId == church.id }?.phase),
                                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("schedule_loading_summary")
                                            .semantics { liveRegion = LiveRegionMode.Polite })
                                }
                                Text("Пока идёт поиск, можно открыть текст службы.", style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else Column(verticalArrangement = Arrangement.spacedBy(if (disputedDay) 6.dp else 12.dp)) {
                                Text(if (!guidance?.regular.isNullOrEmpty()) "Проверить изменения на эту дату" else
                                    scheduleEmptyTitle(ownState, schedule.publication != null || church.schedule.isNotEmpty(), church, schedule.knownPartial),
                                    style = if (schedule.next == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.testTag("church_schedule_empty").semantics {
                                        heading()
                                        if (disputedDay) liveRegion = LiveRegionMode.Polite
                                    })
                                if (schedule.next == null && guidance?.regular.isNullOrEmpty()) {
                                    if (schedule.yearInferred) Text("Год не указан - проверьте дату в расписании",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("church_empty_inferred_year"))
                                    val description = churchScheduleNote(church, ownState, source != null, schedule.knownPartial,
                                        canClarify = guided && (!sourceSectionVisible || !showSourceDetails), canImport = posterImport != null)
                                    if (schedule.knownPartial) PartialScheduleNotice(schedule.sourceUrl, onOpenUrl, "church_empty",
                                        description ?: "Не все записи удалось прочитать. Проверьте выбранную дату на сайте храма")
                                    else if (description != null) Text(description, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            schedule.next?.let { offer -> UpcomingScheduleOffer(offer, "church", onOpenService, onOpenUrl,
                                partialDescription = scheduleEmptyDescription(ownState, source != null, church, offer.knownPartial)) }
                            if (guided && (!sourceSectionVisible || !showSourceDetails)) {
                                val action = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("church_clarify")
                                if ((lookingForDay || compactPending) && onHere != null) {
                                    ChurchObservationAction("church_recognize_now", onHere)
                                    TextButton(onClick = ::checkTime, modifier = action) { Text("Другие способы узнать время") }
                                } else {
                                    Button(onClick = ::checkTime, shape = MaterialTheme.shapes.small, modifier = action) {
                                        Text(if (disputedDay || compactPending) "Где узнать время" else "Уточнить время")
                                    }
                                    if (onHere != null) ChurchObservationAction("church_recognize_now", onHere)
                                }
                            } else if (onHere != null) ChurchObservationAction("church_recognize_now", onHere)
                            if (!sourceSectionVisible) ChurchScheduleSourceActions(church, ownState,
                                onRefreshSchedule.takeUnless { guided }, openSourceEditor.takeIf { onSetScheduleSource != null }, onOpenUrl,
                                showSource = !schedule.knownPartial || schedule.sourceUrl == null, compact = guided)
                        }
                        if (ownState?.loading == true && !lookingForDay) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Обновляем расписание", style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("schedule_loading_summary").semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        if (guidance?.regular.isNullOrEmpty())
                            ScheduleCheckReceipt(ownState, church.timezone, Modifier.testTag("church_schedule_checked"), church, featured, now,
                                statusAlreadyShown = disputedDay || compactPending)
                        if (onOpenService != null) ScheduleAgendaEntry(church, ownState, now, onOpenService, onOpenUrl, onSourceSearchInteraction)
                        if (guided && featured != null) {
                            TextButton(onClick = ::checkTime, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .testTag("church_clarify")) { Text("Уточнить время") }
                        } else if (!guided && !sourceSectionVisible) posterImport?.invoke()
                    }
                }
                // Secondary sites can grow after an automatic lookup. Keep them below the
                // reader so a new candidate cannot push the current line out of the viewport.
                if (!readingBeforeSchedule) {
                    personalItem()
                    readingItem()
                }
                if (sourceSectionVisible && ownState != null) item(key = "church_schedule_sources") {
                    val sourceContent: @Composable ColumnScope.() -> Unit = content@{
                        val ownerIdentity = ScheduleEntityIdentity.fingerprint(requireNotNull(sourceChurch))
                        if (!showSourceDetails) {
                            ScheduleSourceSummary(sourceGroups, ownState) {
                                if (currentSourceReviewOwner == ownerIdentity) {
                                    val review = onReviewSourceSearch
                                    if (review != null) review() else expandedSourcesOwner = ownerIdentity
                                }
                            }
                            return@content
                        }
                        ScheduleCandidateChoices(requireNotNull(sourceChurch), ownState,
                            onConfirm = { id -> if (currentSourceReviewOwner == ownerIdentity) onConfirmScheduleCandidate?.invoke(id) },
                            onDismiss = onDismissScheduleCandidate?.let { dismiss ->
                                { id: String -> if (currentSourceReviewOwner == ownerIdentity) dismiss(id) }
                            }, onOpenUrl = onOpenUrl, stableSourceOrder = sourceSearchOrder,
                            showSearchDiagnostic = sourceSearchActive == null || reviewedSourceStrip, compactPending = compactPending)
                        if (featured == null) ChurchScheduleSourceActions(church, ownState,
                            onRefreshSchedule, openSourceEditor.takeIf { onSetScheduleSource != null }, onOpenUrl)
                        val findOtherSources = onFindOtherScheduleSources
                            ?.takeIf { permitsOtherSourceSearch(requireNotNull(sourceChurch), ownState) }
                        if (findOtherSources != null) OutlinedButton(onClick = findOtherSources,
                            enabled = !ownState.loading,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("find_other_schedule_sources")) {
                            Text("Искать другие сайты")
                        }
                        if (compactPending) ScheduleCheckReceipt(ownState, church.timezone, Modifier.testTag("church_schedule_checked"), church)
                        if (offerSourceReview) TextButton(onClick = {
                            if (currentSourceReviewOwner == ownerIdentity) {
                                expandedSourcesOwner = null
                                listState.requestScrollToItem(scheduleItemIndex)
                            }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("hide_schedule_sources")) {
                            Icon(Icons.Default.ExpandLess, null)
                            Text("Скрыть сайты")
                        }
                        if (guided && featured == null) OutlinedButton(onClick = ::checkTime,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("church_clarify")) { Text("Уточнить время") }
                        else if (!guided) posterImport?.invoke()
                    }
                    if (compactPending && showSourceDetails) Column(Modifier.fillMaxWidth().testTag("church_sources_card"),
                        verticalArrangement = Arrangement.spacedBy(16.dp), content = sourceContent)
                    else ArrivalCard(Modifier.testTag("church_sources_card"), content = sourceContent)
                }
                if (entries.isEmpty() && guidance?.regular.isNullOrEmpty()) item(key = "church_typical") { TypicalScheduleContent(date) }
                item(key = "church_information") {
                    ArrivalCard(Modifier.testTag("church_information_card")) {
                        Text("Об источнике расписания", style = MaterialTheme.typography.titleMedium)
                        if (ownState != null && onRefreshSchedule != null) InternetScheduleControls(
                            state = ownState, church = church, timezone = church.timezone, onRefresh = onRefreshSchedule,
                            onOpenUrl = onOpenUrl,
                            onEditSource = openSourceEditor.takeIf {
                                onSetScheduleSource != null && (featured != null || scheduleSourceFor(church, ownState) != null) &&
                                    (featured != null || !canChooseUnverifiedScheduleSource(church, ownState))
                            },
                            showRefresh = featured != null && (!guided || sourceSectionVisible && showSourceDetails), showWebsite = featured != null,
                            hasRegularGuide = !guidance?.regular.isNullOrEmpty())
                        ArrivalAction("О храме", Icons.Default.Place, ::openVisit,
                            Modifier.testTag("church_contacts"), subtitle = "Адрес и контакты")
                        ArrivalAction(if (details) "Скрыть сведения" else "Дополнительно", Icons.Default.Info,
                            { details = !details }, Modifier.testTag("church_details"))
                        if (details) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            if (entries.isNotEmpty()) {
                                Text(church.scheduleNote.ifBlank { "Время может измениться. Проверьте расписание перед поездкой" },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val source = if (schedule.saved) cachedPublication?.sourceUrl.orEmpty() else church.sourceUrl
                                if (SavedChurchCodec.isSafeWebsite(source)) ArrivalAction("Источник расписания", Icons.Default.OpenInNew,
                                    { onOpenUrl(source) }, Modifier.testTag("schedule_source"))
                            }
                            if (onSaveStart != null && (personalStart == null || personalStart.kind == WorshipKind.LITURGY)) ArrivalAction(
                                if (personalStart == null) "Указать известное мне время" else "Изменить мое время", Icons.Default.Edit,
                                { if (onSourceSearchInteraction()) editingDate = date.toString() }, Modifier.testTag("edit_personal_time"))
                            ArrivalAction("Сохранённые и избранные храмы", Icons.Default.StarBorder,
                                { if (onSourceSearchInteraction()) picker = true }, Modifier.testTag("saved_churches"))
                        }
                    }
                }
            }
        }
        }
    }
    }
    if (visit && sourceChurch != null) key(sourceReviewOwner, visitorSource) {
        VisitSheet(sourceChurch, contactPhone, contacts?.vkUrl, sourceChurch.id in favorites,
            toggle = { if (onSourceSearchInteraction()) onToggleFavorite(sourceChurch.id) },
            source = visitorSource, transport = visitTransport, open = onOpenUrl, onClose = { visit = false })
    }
    if (clarify && church != null && guided) {
        val links = remember(church, ownState, visitorSource) { churchScheduleLinks(church, ownState, visitorSource?.url) }
        ClarifyScheduleSheet(date, contactPhone, links, posterImport, open = onOpenUrl, onClose = { clarify = false },
            onKnown = { clarify = false; helpOwner = "$currentOwner|time" },
            onHere = onHere,
            onWebsite = if (onSetScheduleSource != null && (links.isEmpty() || canChooseUnverifiedScheduleSource(church, ownState) ||
                ownState?.sourceChangeBlock == ScheduleSourceChangeBlock.NONE && !ownState.loading &&
                    !ownState.sourceHasWithdrawals && !ownState.publicationRejected)) ({
                clarify = false
                openSourceEditor()
            }) else null,
            onVisit = if (visitorSource == null) null else ::openVisit)
    }
    val recognizing = helpOwner == "$currentOwner|now" && date == currentDate
    val byTime = helpOwner == "$currentOwner|time"
    if (now != null && (helpOwner == currentOwner || recognizing || byTime) && onReadChoice != null) {
        key(helpOwner) {
            val context = guidance?.let { if (recognizing) it.copy(choice = null) else it }
                ?: ReadingGuidance(null, emptyList(), emptyList(), emptyList(), disputed = false)
            ReadingHelpSheet(church, date, now, context, onDismiss = { helpOwner = null }, onReadFromClue = onReadFromClue,
                onRead = { worship, evening -> onReadChoice(date, worship, evening) },
                onSave = if (!recognizing && church != null && onSaveReading != null) ::saveChoice else null,
                startWithTime = byTime)
        }
    }
    if (church != null) {
        val ownerId = church.id
        val chooserDate = chooserDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (chooserDate != null && onReadServiceText != null) ServiceBookChooser(chooserDate,
            onEveningMatins = onReadChoice?.let { open -> {
                if (currentChurchId == ownerId) open(chooserDate, WorshipKind.MATINS, true)
            } },
            onDismiss = { chooserDateIso = null }, onSelect = { selectedDate, worship ->
                if (currentChurchId == ownerId) onReadServiceText(selectedDate, worship)
            })
        if (editingSource && onSetScheduleSource != null) {
            val ownState = internetSchedule?.takeIf { it.parishId == ownerId }
            ScheduleSourceSheet(churchId = ownerId, churchName = church.shortName,
                initialUrl = ownState?.website.orEmpty().ifBlank { church.website }, loading = ownState?.loading == true,
                onDismiss = { editingSource = false }, onSubmit = { url ->
                    if (currentChurchId == ownerId) {
                        editingSource = false
                        onSetScheduleSource(url)
                    }
                })
        }
    }
}

internal fun serviceReadingAction(service: ParishService): String = ServiceBookSelection.readingAction(service.title)

internal fun churchAddressLine(church: Parish): String = churchAddressLabel(church.city, church.address)

/** The source-change warning, when present, stays independently accessible above the day.
 * A rejection can also carry a withdrawal or a site identity warning. Keep those facts visible. */
internal fun churchScheduleNote(church: Parish, state: InternetScheduleState?, hasSource: Boolean,
    knownPartial: Boolean, canClarify: Boolean, canImport: Boolean): String? {
    if (state != null && !state.loading) {
        val historyShown = state.sourceChangeBlock == ScheduleSourceChangeBlock.HISTORY
        when {
            state.publicationRejected && state.sourceHasWithdrawals && !historyShown ->
                return "В прежнем расписании есть отмены или изменения. Перед поездкой свяжитесь с храмом."
            state.publicationRejected && state.sourceNeedsVerification && state.sourceChangeBlock != ScheduleSourceChangeBlock.CONFLICT ->
                return "Не удалось подтвердить, что прежнее расписание относится к этому храму. Сверьте название и адрес."
            !state.publicationRejected && state.sourceHasWithdrawals && historyShown -> return null
            !state.publicationRejected && !state.sourceHasWithdrawals && state.sourceNeedsVerification &&
                state.sourceChangeBlock == ScheduleSourceChangeBlock.CONFLICT && !knownPartial -> return null
            !state.publicationRejected && !state.sourceHasWithdrawals && !state.sourceNeedsVerification &&
                canClarify && !knownPartial && hasSource && state.status == InternetScheduleStatus.UNSUPPORTED ->
                return if (canImport) "На сайте не удалось прочитать время. Уточните его у прихода или выберите фото расписания."
                else "На сайте не удалось прочитать время. Уточните его у прихода."
        }
    }
    // When the receipt below already reports failure, give the visitor a next step.
    if (state?.status == InternetScheduleStatus.UNAVAILABLE && !state.loading && !knownPartial &&
        (!state.candidateSearchUnavailable || hasSource) &&
        !state.publicationRejected && !state.sourceNeedsVerification && !state.sourceHasWithdrawals &&
        state.sourceChangeBlock == ScheduleSourceChangeBlock.NONE && scheduleCheckReceipt(state, church.timezone, church) != null)
        return if (hasSource) "Повторите поиск или посмотрите расписание на сайте храма."
            else "Повторите поиск позже. Тексты службы уже можно читать."
    return scheduleEmptyDescription(state, hasSource, church, knownPartial)
}

@Composable
private fun ChurchScheduleSourceActions(church: Parish, state: InternetScheduleState?,
    onRefreshSchedule: (() -> Unit)?, onEditSource: (() -> Unit)?, onOpenUrl: (String) -> Unit, showSource: Boolean = true, compact: Boolean = false) {
    val source = scheduleSourceFor(church, state)
    onRefreshSchedule?.let { refresh -> OutlinedButton(onClick = refresh, enabled = state?.loading != true,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("refresh_schedule")) {
        Icon(Icons.Default.Refresh, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text("Обновить расписание")
    } }
    if (compact && !canChooseUnverifiedScheduleSource(church, state)) return
    if (showSource) source?.let { url ->
        OutlinedButton(onClick = { onOpenUrl(url) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .testTag("open_schedule_website")) {
            Icon(Icons.Default.OpenInNew, null, Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(when (val kind = churchSourceLink(url, null)?.kind ?: ChurchLinkKind.SOURCE) {
                ChurchLinkKind.IMAGE, ChurchLinkKind.PDF, ChurchLinkKind.FILE -> kind.label
                else -> "Открыть сайт"
            })
        }
    }
    if (onEditSource != null && canChooseUnverifiedScheduleSource(church, state)) {
        Text("Проверьте на сайте, что это расписание вашего храма", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = onEditSource,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("church_schedule_source_choice")) {
            Icon(Icons.Default.Edit, null, Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp)); Text("Указать источник")
        }
    }
    if (source == null && onEditSource != null) {
        OutlinedButton(onClick = onEditSource,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("edit_schedule_website")) {
            Icon(Icons.Default.Edit, null, Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp)); Text("Указать сайт")
        }
    }
}

@Composable
private fun InternetScheduleControls(state: InternetScheduleState, church: Parish, timezone: String, onRefresh: () -> Unit,
    onOpenUrl: (String) -> Unit, onEditSource: (() -> Unit)?, showRefresh: Boolean = true, showWebsite: Boolean = true,
    hasRegularGuide: Boolean = false) {
    val source = state.sourceUrl.ifBlank { state.website }
    val fetched = state.publication?.fetchedAt?.let { timestamp -> runCatching {
        Instant.parse(timestamp).atZone(ZoneId.of(timezone)).format(DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.forLanguageTag("ru")))
    }.getOrNull() }
    Column(Modifier.fillMaxWidth().testTag("internet_schedule"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val message = when {
            state.loading -> "Проверяем расписание на сайте"
            state.publicationRejected -> "Расписание не подтверждено источником"
            state.sourceHasWithdrawals -> "В источнике есть отмены или изменения"
            state.sourceNeedsVerification -> "Источник требует проверки"
            hasRegularGuide && state.status == InternetScheduleStatus.UNAVAILABLE -> "Обычный порядок сохранён. Изменения проверить не удалось."
            hasRegularGuide -> "На эту дату известен только обычный порядок прихода"
            state.status == InternetScheduleStatus.READY && state.publication?.hasCurrentParserRevision == false -> "Обновите расписание"
            state.status == InternetScheduleStatus.READY && state.publication != null -> "Расписание загружено с сайта"
            pendingSitesAreOnlyResult(state, church) -> "Найдены сайты, ожидается проверка"
            state.status == InternetScheduleStatus.READY -> "Расписание не получено"
            state.status == InternetScheduleStatus.NO_WEBSITE -> "У этого храма пока не указан сайт"
            state.status == InternetScheduleStatus.UNSUPPORTED -> "Не удалось прочитать даты и время на сайте"
            state.status == InternetScheduleStatus.UNAVAILABLE -> "Не удалось обновить расписание"
            else -> null
        }
        if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("schedule_network_status"))
        if (fetched != null) Text("Сохранено $fetched", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showRefresh) ArrivalAction(if (state.status == InternetScheduleStatus.UNAVAILABLE) "Повторить обновление" else "Обновить расписание",
            Icons.Default.Refresh, onRefresh, Modifier.testTag("refresh_schedule"), enabled = !state.loading)
        if (showWebsite) churchSourceLink(source, null)?.let { link ->
            ArrivalAction(link.kind.label, Icons.Default.OpenInNew, { onOpenUrl(link.url) },
                Modifier.testTag("open_schedule_website"), subtitle = link.host)
        }
        onEditSource?.let { edit ->
            ArrivalAction(if (state.website.isBlank()) "Указать сайт" else "Изменить сайт", Icons.Default.Edit,
                edit, Modifier.testTag("edit_schedule_website"))
        }
    }
}

internal fun friendlyDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("d MMMM, EEEE", Locale.forLanguageTag("ru")))
