package ru.liturgyguide.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import ru.liturgyguide.model.*
import ru.liturgyguide.service.SpeechGuide
import ru.liturgyguide.service.SpeechGuideState
import ru.liturgyguide.service.SpeechStatus
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.book.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class BookPageItem(val id: String, val chapter: BookChapter, val block: BookBlock?,
    val quietGroup: BookQuietPrayerGroup? = null)
private data class BookSearchLine(val hit: BookSearchHit, val offset: Int)
private data class BookSearchResult(val bookKey: ServiceBookKey, val bookHash: String, val query: String,
    val mode: BookReadingMode, val corpus: List<Pair<ServiceBookKey, String>>, val hits: List<BookLocatedSearchHit>)
private class BookPositioningOwner(var job: Job? = null)
private data class BookDedicationReaderSession(val owner: Any, val controls: BookDedicationControls)
private class BookDedicationReturnWork { var job: Job? = null }
/** Only temporary presentation state: never serialized as a prayer or a saved book coordinate. */
private data class BookMeaningPresentationAnchor(val itemId: String, val fraction: Float,
    val followingGapFraction: Float = 0f)
private data class BookMeaningReaderSession(val owner: Any, val content: BookMeaningContent,
    val presentationAnchor: BookMeaningPresentationAnchor?, val returnKeyboardFocus: Boolean)
private data class BookJumpOrigin(val position: BookReadingPosition, val presentation: BookMeaningPresentationAnchor?,
    val clue: ReadingClue? = null)
private data class BookPauseMark(val origin: BookJumpOrigin, val point: BookPausePoint? = null)
private data class BookWordMark(val blockId: String, val mode: BookReadingMode, val range: IntRange)
private fun BookSearchHit.wordMark() = BookWordMark(blockId, mode, matchStart until matchEndExclusive)

/** Temporary return points in Android instance state. Never add a second reading-history entry.
 * rememberSaveable inputs reset a live composition but do not validate restored instance state. */
private fun bookJumpSaver(book: ServiceBook, parishId: String?, journey: BookJourneyContext?,
    visibility: BookVisibilityScope) = listSaver<BookJumpOrigin?, Any>(
    save = { origin ->
        origin?.let {
            val encoded = runCatching { BookReadingCodec.encode(it.position) }.getOrNull() ?: return@let null
            buildList<Any> {
                add(encoded)
                add(it.clue?.name.orEmpty())
                it.presentation?.let { anchor ->
                    add(anchor.fraction)
                    add(anchor.followingGapFraction)
                }
            }
        }.orEmpty()
    },
    restore = { values ->
        runCatching {
            require(values.size == 2 || values.size == 4)
            val prior = requireNotNull(BookReadingCodec.decode(values[0] as String))
            require(prior.key == book.key && prior.contentHash == book.contentHash && prior.parishId == parishId &&
                prior.journeyContext == journey && prior.mode != BookReadingMode.MEANING)
            val chapter = book.chapters.single { it.id == prior.chapterId }
            require(visibility.isVisible(chapter.blocks.single { it.id == prior.blockId }, prior.showAltar))
            val clue = (values[1] as String).takeIf { it.isNotEmpty() }?.let { ReadingClue.valueOf(it) }
            val presentation = if (values.size == 4) {
                require(visibility.quietGroup?.introductionId == prior.blockId)
                val fraction = values[2] as Float
                val gap = values[3] as Float
                require(fraction in 0f..1f && gap in 0f..1f && (gap == 0f || fraction == 1f))
                BookMeaningPresentationAnchor("quiet:${prior.blockId}", fraction, gap)
            } else null
            BookJumpOrigin(prior, presentation, clue)
        }.getOrNull()
    }
)

/** A pause belongs to one text layout. Only its semantic anchor survives recreation.
 * The old pixel offset can refer to a different line after rotation or a font change. */
private fun bookPauseSaver(jumpSaver: Saver<BookJumpOrigin?, Any>, mode: BookReadingMode, showAltar: Boolean,
    pendingTarget: Boolean) = Saver<BookPauseMark?, Any>(
    save = { mark -> with(jumpSaver) { save(mark?.origin) } },
    restore = { value ->
        jumpSaver.restore(value)?.takeIf {
            !pendingTarget && it.clue == null && it.position.mode == mode && it.position.showAltar == showAltar
        }?.let { BookPauseMark(it) }
    }
)

private fun BookPauseMark.movedAway(list: LazyListState, items: List<BookPageItem>, spacing: Int): Boolean {
    val index = list.firstVisibleItemIndex
    val offset = list.firstVisibleItemScrollOffset
    point?.let { return it.movedTo(index, offset) }
    val layout = list.layoutInfo
    val top = layout.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    val position = origin.position
    val presentation = origin.presentation
    val itemId = presentation?.itemId ?: when (position.anchorKind) {
        BookAnchorKind.END -> null
        BookAnchorKind.HEADER -> "chapter:${position.chapterId}"
        BookAnchorKind.BLOCK -> position.blockId
    }
    val gap = presentation?.followingGapFraction ?: position.followingGapFraction
    // At an inter-paragraph gap Compose can report the next item with a positive offset.
    if (gap > 0f && top.offset in 1..spacing && items.getOrNull(index - 1)?.id == itemId) return false
    if (items.getOrNull(index)?.id != itemId) return true
    val fraction = presentation?.fraction ?: position.fraction
    val pausedOffset = (top.size * fraction).roundToInt() + (spacing * gap).roundToInt()
    return BookPausePoint(index, pausedOffset, layout.viewportSize.height).movedTo(index, offset)
}

/** Identity equality is intentional: Kotlin local function references ignore their captured values in equals. */
private class BookReaderEvents(
    val changeMode: (BookReadingMode) -> Unit,
    val acceptUpdate: () -> Unit,
    val openOptions: () -> Unit,
    val openCalendar: () -> Unit,
    val choosePart: (ServiceBookKey) -> Unit,
    val chooseVersion: (ServiceBookKey) -> Unit,
    val chooseLocatedHit: (BookLocatedSearchHit) -> Unit,
    val openDedication: () -> Unit,
    val beginDedication: suspend (PatronalEventProof, PatronalProfileLookup) -> BookDedicationStart,
    val returnDedicationSource: () -> Unit,
    val reopenActive: () -> Unit,
)

/** Wait for the dialog to release this actual Android window, with no timing guess or retained listener. */
private suspend fun View.awaitReaderWindowFocus(): Boolean = suspendCancellableCoroutine { continuation ->
    val observer = viewTreeObserver
    if (!isAttachedToWindow || !observer.isAlive) {
        continuation.resume(false)
        return@suspendCancellableCoroutine
    }
    lateinit var listener: ViewTreeObserver.OnWindowFocusChangeListener
    fun finish() {
        if (!continuation.isActive) return
        if (observer.isAlive) observer.removeOnWindowFocusChangeListener(listener)
        continuation.resume(true)
    }
    listener = ViewTreeObserver.OnWindowFocusChangeListener { focused -> if (focused) finish() }
    observer.addOnWindowFocusChangeListener(listener)
    continuation.invokeOnCancellation { if (observer.isAlive) observer.removeOnWindowFocusChangeListener(listener) }
    // Installing first closes the race between checking focus and registering its callback.
    if (hasWindowFocus()) finish()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookReaderScreen(book: ServiceBook, parishId: String?, readingStore: BookReadingStore,
    textSize: Int, onBack: () -> Unit, onOpenUrl: (String) -> Unit,
    onChooseVersion: (ServiceBookKey) -> Unit, onSettings: () -> Unit,
    isSaved: Boolean = true, loadWarning: String? = null,
    onRefresh: () -> Unit = {}, refreshing: Boolean = false, onAcceptUpdate: ((BookReadingPosition) -> Boolean)? = null,
    churchTypeInfo: String? = null, journeyContext: BookJourneyContext? = null,
    onChoosePart: (ServiceBookKey) -> Boolean = { false },
    onChooseJourneyVersion: (ServiceBookKey) -> Boolean = { false },
    searchCorpusLoader: (suspend () -> BookSearchCorpus)? = null,
    onChooseSearchHit: (BookLocatedSearchHit) -> Boolean = { false },
    pendingSearchTarget: BookLocatedSearchHit? = null,
    onPendingSearchHandled: (BookLocatedSearchHit) -> Boolean = { true },
    offlineControls: BookOfflineControls? = null, dedicationControls: BookDedicationControls? = null,
    russianUpdate: BookRussianUpdateDescriptor? = null, russianUpdateOwner: Any? = null,
    readingClue: ReadingClue? = null, bookSession: Int = 0) {
    val journey = journeyContext?.validatedFor(book.key, parishId)
    val clueTarget = remember(book.key, book.contentHash, readingClue) { BookClueTarget.find(book, readingClue) }
    var clueHandled by rememberSaveable(book.key.canonical(), book.contentHash, parishId, readingClue) { mutableStateOf(false) }
    val hourReview = remember(book.key, book.contentHash, journey?.isHoursLiturgyTexts) {
        BookHourSourceReview.of(book, journey?.isHoursLiturgyTexts == true)
    }
    var uncheckedPlaybackAllowed by remember(book.key, book.contentHash) { mutableStateOf(false) }
    val blocksHourPlayback = hourReview.blocksPlayback &&
        (hourReview.status == BookHourReviewStatus.CONFLICT || !uncheckedPlaybackAllowed)
    val polyeleosBook = book.key.topLevel == "3" && book.rankSelection?.topLevel == "3"
    val uncheckedPolyeleosJourney = book.key.worship == WorshipKind.MATINS && book.key.topLevel == null &&
        journey?.let { ServiceBookSelection.isPolyeleosMatins(it.title) } == true
    val visibility = remember(book.key, book.contentHash) { BookVisibilityScope.of(book) }
    val clueLocation = remember(book.key, book.contentHash, readingClue) {
        if (readingClue == null || clueTarget == null) null
        else bookClueShortcut(book, visibility, readingClue, clueTarget)?.location
    }
    val dismissal = remember(book) { BookFirstHourDismissalScope.of(book) }
    val openingDisplay = remember(book) { BookMatinsOpeningDisplay.of(book) }
    val restored = remember(book.contentHash, parishId) { readingStore.restore(book, parishId) }
    val initial = remember(restored) { restored?.forTextReading() }
    val initialSearch = remember(book.contentHash, parishId) { pendingSearchTarget?.validatedFor(book) }
    var targetUnresolved by remember { mutableStateOf(pendingSearchTarget != null) }
    var targetError by remember { mutableStateOf<String?>(null) }
    val latestPendingHandled by rememberUpdatedState(onPendingSearchHandled)
    fun cancelPendingTarget(): Boolean {
        if (!targetUnresolved) return true
        if (initialSearch == null || !latestPendingHandled(initialSearch)) {
            targetError = "Не удалось отменить переход. Попробуйте еще раз"
            return false
        }
        targetUnresolved = false
        targetError = null
        return true
    }
    var storedMode by rememberSaveable(book.contentHash, initialSearch?.identity) { mutableStateOf(initialSearch?.hit?.mode ?: initial?.mode ?: BookReadingMode.ORIGINAL) }
    var lastTextMode by rememberSaveable(book.contentHash, initialSearch?.identity) {
        mutableStateOf(initialSearch?.hit?.mode ?: initial?.lastTextMode ?: initial?.mode?.takeUnless { it == BookReadingMode.MEANING } ?: BookReadingMode.ORIGINAL)
    }
    // Also normalize the old enum restored by Android's saved-instance state, not only disk.
    val mode = storedMode.takeUnless { it == BookReadingMode.MEANING }
        ?: lastTextMode.takeUnless { it == BookReadingMode.MEANING } ?: BookReadingMode.ORIGINAL
    var pendingSearch by remember { mutableStateOf(initialSearch?.hit) }
    var searchLine by remember { mutableStateOf<BookSearchLine?>(null) }
    var wordsPerMinute by rememberSaveable(book.contentHash) { mutableIntStateOf(initial?.wordsPerMinute ?: BookAutoScroll.DEFAULT_RATE) }
    var showAltar by rememberSaveable(book.contentHash, initialSearch?.identity) {
        mutableStateOf(initial?.showAltar == true || initial?.blockId?.let(visibility::isQuiet) == true ||
            restored?.takeIf { it.mode == BookReadingMode.MEANING }?.blockId?.let { id ->
                book.blocks.singleOrNull { it.id == id }?.let(visibility::isPrivate)
            } == true ||
            initialSearch?.let { target -> book.blocks.singleOrNull { it.id == target.hit.blockId }?.let(visibility::isPrivate) } == true)
    }
    fun visible(block: BookBlock) = visibility.isVisible(block, showAltar)
    fun firstVisible(chapter: BookChapter) = visibility.firstVisible(chapter, showAltar)
    var playing by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val meaningOwner = remember(book.key, book.contentHash, parishId) { Any() }
    // One reversible jump within this edition. Neither the marker nor another book's
    // coordinates belong in the permanent reading history.
    val jumpSaver = remember(meaningOwner, journey) { bookJumpSaver(book, parishId, journey, visibility) }
    var jumpOrigin by rememberSaveable(meaningOwner, journey, stateSaver = jumpSaver) {
        mutableStateOf<BookJumpOrigin?>(null)
    }
    var wordMark by remember(meaningOwner, journey) {
        // Recompute the mark from verified source words, never from saved translation offsets.
        mutableStateOf(clueLocation?.hit?.takeIf {
            readingClue != null && jumpOrigin?.clue == readingClue && initialSearch == null &&
                initial?.blockId == it.blockId && mode == it.mode
        }?.wordMark())
    }
    var optionsOfferAtTop by remember(meaningOwner) { mutableStateOf(false) }
    var optionsOfferShown by remember(meaningOwner) { mutableStateOf(false) }
    val noticeLifetime = remember(book.key, book.contentHash, parishId, journey, russianUpdateOwner) { Any() }
    var russianGeometry by remember(noticeLifetime, mode) { mutableStateOf<BookRussianTextGeometry?>(null) }
    var readerViewport by remember(noticeLifetime) { mutableStateOf<Rect?>(null) }
    var optionsRussianTarget by remember(noticeLifetime) { mutableStateOf<BookRussianNoticeTarget?>(null) }
    var optionsRussianClaim by remember(noticeLifetime) { mutableStateOf<BookRussianOptionsClaim?>(null) }
    var optionsRussianSpace by remember(noticeLifetime) { mutableStateOf(false) }
    LaunchedEffect(noticeLifetime) { if (sheet == "options") sheet = null }
    val latestMeaningOwner by rememberUpdatedState(meaningOwner)
    var meaningSession by remember(meaningOwner) { mutableStateOf<BookMeaningReaderSession?>(null) }
    var meaningOpening by remember(meaningOwner) { mutableStateOf(false) }
    var meaningReturnAnchor by remember(meaningOwner) { mutableStateOf<BookMeaningPresentationAnchor?>(null) }
    var meaningReturnRevision by remember(meaningOwner) { mutableIntStateOf(-1) }
    val meaningFocus = remember { FocusRequester() }
    // A keyboard may be connected while the reader is operated entirely by touch.
    // Restore only the button that actually owned focus, and only while it is placed.
    var meaningButtonFocused by remember { mutableStateOf(false) }
    var meaningCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val meaningTarget = Modifier.focusRequester(meaningFocus)
        .onFocusChanged { meaningButtonFocused = it.isFocused }
        .onGloballyPositioned { meaningCoordinates = it }
    val inputModeManager = LocalInputModeManager.current
    var meaningFocusReturnRequested by remember(meaningOwner) { mutableStateOf(false) }
    var microphoneFirst by remember { mutableStateOf(false) }
    val cursor = remember(book.contentHash, parishId) { BookReadingCursor((initial ?: BookReadingPosition(
        book.key, book.contentHash, parishId, book.blocks.first().id, book.chapters.first().id,
        anchorKind = BookAnchorKind.HEADER)).let { saved -> initialSearch?.hit?.let { hit ->
            saved.copy(chapterId = hit.chapterId, blockId = hit.blockId, fraction = 0f, followingGapFraction = 0f,
                anchorKind = BookAnchorKind.BLOCK, mode = hit.mode, lastTextMode = hit.mode)
        } ?: saved }) }
    var saveError by remember { mutableStateOf(false) }
    var updateFailureRevision by remember(meaningOwner) { mutableIntStateOf(0) }
    var partSwitchError by remember { mutableStateOf<String?>(null) }
    var switchingPart by remember { mutableStateOf(false) }
    var superseded by remember { mutableStateOf(false) }
    LaunchedEffect(sheet, superseded) {
        if (sheet != null || superseded) meaningSession = null
    }
    val dedicationOwner = remember(book.key, book.contentHash, parishId, dedicationControls?.services,
        dedicationControls?.parishId) { Any() }
    val latestDedicationOwner by rememberUpdatedState(dedicationOwner)
    val latestDedicationControls by rememberUpdatedState(dedicationControls)
    var dedicationSession by remember { mutableStateOf<BookDedicationReaderSession?>(null) }
    var dedicationActionError by remember { mutableStateOf<String?>(null) }
    var dedicationReturning by remember { mutableStateOf(false) }
    val dedicationReturnWork = remember { BookDedicationReturnWork() }
    val dedicationEntryId = remember(book.contentHash, book.patronalSelection) {
        book.blocks.firstOrNull { !visibility.isPrivate(it) && it.kind == BookBlockKind.LOCAL_VARIATION }?.id
            ?: if (book.patronalSelection == null) book.blocks.firstOrNull {
                !visibility.isPrivate(it) && BookText.normalized(it.original) == "тропарь храма"
            }?.id else null
    }
    LaunchedEffect(dedicationOwner) {
        if (dedicationSession?.owner?.let { it !== dedicationOwner } == true) {
            dedicationSession = null
            if (sheet == "dedication") sheet = null
        }
    }
    val scope = rememberCoroutineScope()
    var positioning by remember { mutableStateOf(true) }
    val positioningOwner = remember { BookPositioningOwner() }
    var seekRevision by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val itemSpacingPx = with(density) { 20.dp.roundToPx() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val items = remember(book.contentHash, showAltar, mode) {
        book.chapters.filter { chapter -> chapter.blocks.any(::visible) }.flatMap { chapter ->
            buildList {
                add(BookPageItem("chapter:${chapter.id}", chapter, null))
                for (block in chapter.blocks) {
                    if (visible(block)) add(BookPageItem(block.id, chapter, block))
                    visibility.quietGroup?.takeIf { it.introductionId == block.id }?.let { group ->
                        add(BookPageItem("quiet:${group.introductionId}", chapter, block, group))
                    }
                }
            }
        }
    }
    val spokenWords = remember(items, mode, book.key) {
        items.associate { item -> item.id to item.block?.takeIf { item.quietGroup == null && visible(it) }?.let { block ->
            BookBlockPresentation.spokenText(book, block, dismissal, mode)?.let(BookAutoScroll::wordCount)
        } }
    }
    val list = rememberLazyListState()
    // These are presentation keys only. Published block IDs and saved bookmarks stay unchanged.
    // A list measured in Russian must never be interpreted as Original geometry.
    val layoutPrefix = "${book.contentHash}:${mode.name}:$showAltar:"
    val pauseSaver = remember(jumpSaver, layoutPrefix, targetUnresolved) {
        bookPauseSaver(jumpSaver, mode, showAltar, targetUnresolved)
    }
    var pauseMark by key(bookSession) {
        rememberSaveable(meaningOwner, journey, layoutPrefix, stateSaver = pauseSaver) {
            mutableStateOf<BookPauseMark?>(null)
        }
    }
    val showPauseReturn by remember(meaningOwner, journey, layoutPrefix, list, itemSpacingPx, bookSession) { derivedStateOf {
        !playing && !positioning && !switchingPart && !superseded && !list.isScrollInProgress &&
            pauseMark?.movedAway(list, items, itemSpacingPx) == true
    } }
    val itemKeys = remember(items, layoutPrefix) { items.associateBy { "${layoutPrefix}page:${it.id}" } }
    val endKey = "${layoutPrefix}end"
    val currentItem by remember(items, itemKeys, endKey, list) { derivedStateOf {
        val measured = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
        (measured?.key as? String)?.let(itemKeys::get) ?: if (measured?.key == endKey) items.last()
        else items.firstOrNull { it.chapter.id == cursor.value.chapterId } ?: items.first()
    } }
    val observedRussianTarget by remember(items, itemKeys, list, russianGeometry, readerViewport, mode) { derivedStateOf {
        if (mode != BookReadingMode.RUSSIAN) return@derivedStateOf null
        val measured = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
            ?: return@derivedStateOf null
        if (measured.offset + measured.size <= list.layoutInfo.viewportStartOffset ||
            measured.offset >= list.layoutInfo.viewportEndOffset) return@derivedStateOf null
        val item = (measured.key as? String)?.let(itemKeys::get) ?: return@derivedStateOf null
        val block = item.block ?: return@derivedStateOf null
        if (item.quietGroup != null || visibility.isPrivate(block) || !BookBlockPresentation.isSpoken(book, block, dismissal) ||
            BookBlockPresentation.effectiveRussian(book, block, dismissal) != null) return@derivedStateOf null
        val geometry = russianGeometry?.takeIf { it.blockId == block.id } ?: return@derivedStateOf null
        val viewport = readerViewport ?: return@derivedStateOf null
        if (geometry.layout.layoutInput.text.text != block.original) return@derivedStateOf null
        val line = (0 until geometry.layout.lineCount).firstOrNull { index ->
            geometry.bounds.top + geometry.layout.getLineTop(index) >= viewport.top &&
                geometry.bounds.top + geometry.layout.getLineBottom(index) <= viewport.bottom
        } ?: return@derivedStateOf null
        BookRussianNoticeTarget(block.id, Rect(maxOf(viewport.left, geometry.bounds.left),
            geometry.bounds.top + geometry.layout.getLineTop(line), minOf(viewport.right, geometry.bounds.right),
            geometry.bounds.top + geometry.layout.getLineBottom(line)))
    } }
    fun russianClaim(target: BookRussianNoticeTarget? = observedRussianTarget): BookRussianOptionsClaim? {
        val descriptor = russianUpdate ?: return null
        if (russianUpdateOwner == null || onAcceptUpdate == null || mode != BookReadingMode.RUSSIAN ||
            positioning || targetUnresolved || switchingPart || superseded || meaningOpening || list.isScrollInProgress ||
            target == null || observedRussianTarget?.blockId != target.blockId ||
            !descriptor.matches(book.key, book.contentHash, russianUpdateOwner) || target.blockId !in descriptor.newlyRussianBlockIds)
            return null
        return BookRussianOptionsClaim(noticeLifetime, descriptor.pairIdentity, target.blockId)
    }
    val currentChapter = currentItem.chapter
    val currentSectionTitle = remember(book, currentItem.id) { currentItem.block?.let {
        BookMeaningBriefCatalog.forPlace(book, currentChapter, it.id)
            ?.takeIf { brief -> brief.topicId == BookMeaningBriefCatalog.HOURS_COMMON_PRAYER_TOPIC }?.title
            ?: BookAfterCommunionMeaning.forPlace(book, currentChapter, it)?.title
    } ?: openingDisplay.title(currentChapter) }
    val currentLocalVariation by remember(itemKeys, list) { derivedStateOf {
        val measured = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
        (measured?.key as? String)?.let(itemKeys::get)?.block?.takeIf { it.kind == BookBlockKind.LOCAL_VARIATION }
    } }

    fun viewport(): BookViewport? {
        val index = list.firstVisibleItemIndex
        val measured = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index && it.size > 0 } ?: return null
        val visible = (measured.key as? String)?.let(itemKeys::get) ?: if (measured.key == endKey) items.last() else return null
        // Compose may retire the preceding item while its following space is still
        // visible. Recover that semantic anchor from the next item's positive offset.
        if (measured.offset in 1..itemSpacingPx && index > 0) {
            val preceding = items.getOrNull(index - 1) ?: return null
            if (preceding.quietGroup != null) return BookViewport(preceding.chapter.id,
                preceding.quietGroup.introductionId, 0f, BookAnchorKind.BLOCK)
            val blockId = preceding.block?.id ?: firstVisible(preceding.chapter)?.id
                ?: preceding.chapter.blocks.first().id
            return BookViewport(preceding.chapter.id, blockId, 1f,
                if (preceding.block == null) BookAnchorKind.HEADER else BookAnchorKind.BLOCK,
                ((itemSpacingPx - measured.offset).toFloat() / itemSpacingPx).coerceIn(0f, 1f))
        }
        if (visible.quietGroup != null) return BookViewport(visible.chapter.id,
            visible.quietGroup.introductionId, 0f, BookAnchorKind.BLOCK)
        val kind = when { measured.key == endKey -> BookAnchorKind.END; visible.block == null -> BookAnchorKind.HEADER; else -> BookAnchorKind.BLOCK }
        val blockId = visible.block?.id ?: firstVisible(visible.chapter)?.id ?: visible.chapter.blocks.first().id
        val fraction = (-measured.offset.toFloat() / measured.size).coerceIn(0f, 1f)
        val gap = if (kind == BookAnchorKind.END) 0f else
            ((-measured.offset - measured.size).toFloat() / itemSpacingPx).coerceIn(0f, 1f)
        return BookViewport(visible.chapter.id, blockId, fraction, kind, gap)
    }
    fun meaningPresentationAnchor(): BookMeaningPresentationAnchor? {
        val index = list.firstVisibleItemIndex
        val measured = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index && it.size > 0 } ?: return null
        if (measured.offset in 1..itemSpacingPx && index > 0) {
            val preceding = items.getOrNull(index - 1)?.takeIf { it.quietGroup != null } ?: return null
            return BookMeaningPresentationAnchor(preceding.id, 1f,
                ((itemSpacingPx - measured.offset).toFloat() / itemSpacingPx).coerceIn(0f, 1f))
        }
        val item = (measured.key as? String)?.let(itemKeys::get)?.takeIf { it.quietGroup != null } ?: return null
        return BookMeaningPresentationAnchor(item.id, (-measured.offset.toFloat() / measured.size).coerceIn(0f, 1f),
            ((-measured.offset - measured.size).toFloat() / itemSpacingPx).coerceIn(0f, 1f))
    }
    // The active route owns occurrence metadata, including explicit null for standalone reading.
    fun snapshot() = cursor.snapshot(mode, wordsPerMinute, showAltar)
        .copy(lastTextMode = lastTextMode, journeyContext = journey)
    fun position(): BookReadingPosition {
        meaningSession?.takeIf { it.owner === meaningOwner }?.let { return it.content.position }
        if (!positioning) viewport()?.let { cursor.observe(it, mode) }
        return snapshot()
    }
    // Focus loss, onPause and onStop can all fire for one interruption. Only the
    // transition out of playback owns the return point, just like a tap on Pause.
    val pauseAtCurrentLine by rememberUpdatedState(newValue = {
        if (playing) {
            playing = false
            if (!positioning && !targetUnresolved && !superseded && !switchingPart) {
                val location = BookPausePoint(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset,
                    list.layoutInfo.viewportSize.height)
                pauseMark = BookPauseMark(BookJumpOrigin(position(), meaningPresentationAnchor()), location)
            }
        }
    })
    fun rememberPlace(clue: ReadingClue? = null) {
        pauseMark = null
        jumpOrigin = if (!positioning && !targetUnresolved && !superseded && !switchingPart)
            BookJumpOrigin(position(), meaningPresentationAnchor(), clue) else null
        wordMark = null
        clueHandled = true
    }
    fun returnToPlace(fromPause: Boolean = false) {
        val origin = (if (fromPause) pauseMark?.origin else jumpOrigin) ?: return
        val prior = origin.position
        if (latestMeaningOwner !== meaningOwner || prior.key != book.key || prior.contentHash != book.contentHash ||
            prior.parishId != parishId || prior.journeyContext != journey || positioning || targetUnresolved ||
            superseded || switchingPart || meaningOpening || meaningSession != null) return
        playing = false
        pendingSearch = null
        searchLine = null
        positioning = true
        meaningReturnAnchor = origin.presentation
        meaningReturnRevision = seekRevision + 1
        storedMode = prior.mode
        lastTextMode = prior.lastTextMode ?: prior.mode
        showAltar = prior.showAltar
        cursor.observe(BookViewport(prior.chapterId, prior.blockId, prior.fraction, prior.anchorKind,
            prior.followingGapFraction), prior.mode)
        pauseMark = null
        if (!fromPause) {
            wordMark = null
            jumpOrigin = null
        }
        sheet = null
        seekRevision++
    }
    suspend fun scrollToCursor(): Boolean {
        var anchor = cursor.value
        val presentation = meaningReturnAnchor?.takeIf { target ->
            meaningReturnRevision == seekRevision && items.any { it.id == target.itemId &&
                it.chapter.id == anchor.chapterId && it.quietGroup?.introductionId == anchor.blockId }
        }
        val hiddenAnchor = when (anchor.anchorKind) {
            BookAnchorKind.BLOCK -> items.none { it.block?.id == anchor.blockId }
            BookAnchorKind.HEADER -> items.none { it.chapter.id == anchor.chapterId }
            BookAnchorKind.END -> false
        }
        if (hiddenAnchor) {
            val oldIndex = book.chapters.indexOfFirst { it.id == anchor.chapterId }.coerceAtLeast(0)
            val chapter = items.firstOrNull { item -> book.chapters.indexOf(item.chapter) >= oldIndex }?.chapter ?: items.last().chapter
            cursor.seek(chapter.id, firstVisible(chapter)?.id ?: chapter.blocks.first().id,
                BookAnchorKind.HEADER)
            anchor = cursor.value
        }
        val index = when {
            presentation != null -> items.indexOfFirst { it.id == presentation.itemId }
            anchor.anchorKind == BookAnchorKind.HEADER -> items.indexOfFirst { it.chapter.id == anchor.chapterId }
            anchor.anchorKind == BookAnchorKind.END -> items.size
            else -> items.indexOfFirst { it.quietGroup == null && it.block?.id == anchor.blockId }.takeIf { it >= 0 }
                ?: items.indexOfFirst { it.chapter.id == anchor.chapterId }
        }.coerceAtLeast(0)
        val targetKey = if (index == items.size) endKey else "${layoutPrefix}page:${items[index].id}"
        val nextKey = if (index + 1 == items.size) endKey else items.getOrNull(index + 1)?.let { "${layoutPrefix}page:${it.id}" }
        // Composition and Android measure need not complete in one frame. First wait for this
        // edition/mode's item provider, then wait for the requested fragment's actual geometry.
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any {
            (it.key as? String)?.let(itemKeys::containsKey) == true || it.key == endKey
        } }.first { it }
        list.scrollToItem(index)
        suspend fun measuredTarget() = snapshotFlow {
            list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index && it.key == targetKey && it.size > 0 }
        }.first { it != null }!!
        val height = measuredTarget().size
        val fraction = presentation?.fraction ?: anchor.fraction
        val gap = presentation?.followingGapFraction ?: anchor.followingGapFraction
        var targetOffset = 0
        if ((presentation != null || anchor.anchorKind != BookAnchorKind.END) && fraction > 0f) {
            targetOffset = if (gap > 0f)
                height + (itemSpacingPx * gap).roundToInt().coerceIn(0, itemSpacingPx - 1)
            else if (presentation != null) (height * fraction).roundToInt().coerceIn(0, height)
            // Repeated language changes must not lose a pixel on every round trip.
            else (height * fraction).roundToInt().coerceIn(0, height - 1)
            list.scrollToItem(index, targetOffset)
        }
        val target = pendingSearch?.takeIf { it.mode == mode && it.blockId == anchor.blockId }
        if (targetUnresolved && target == null) {
            targetError = "Координаты найденной строки недоступны. Повторите переход или продолжите чтение вручную"
            return false
        }
        if (target != null) {
            // First compose this block, then use its real line layout and the text's
            // offset below speaker/translation labels. No character-to-height estimate.
            val line = withTimeoutOrNull(1_500) {
                snapshotFlow { pendingSearch to searchLine }.first { (pending, line) -> pending != target || line?.hit == target }.second
            }
            if (line != null && pendingSearch == target) {
                targetOffset = (line.offset - with(density) { 12.dp.roundToPx() }).coerceIn(0, height - 1)
                list.scrollToItem(index, targetOffset)
            } else if (targetUnresolved) {
                targetError = "Не удалось найти строку в открытом тексте. Повторите переход или продолжите чтение вручную"
                return false
            }
        }
        snapshotFlow {
            val measured = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }
            measured != null && (measured.key == targetKey && kotlin.math.abs(measured.offset + targetOffset) <= 1 ||
                (gap > 0f || presentation != null && fraction == 1f) &&
                measured.index == index + 1 && measured.key == nextKey &&
                kotlin.math.abs(measured.offset - (height + itemSpacingPx - targetOffset)) <= 1)
        }.first { it }
        if (target != null && pendingSearch == target) {
            if (targetUnresolved) {
                val incoming = initialSearch
                val measured = viewport()
                if (!isSaved || incoming == null || incoming.validatedFor(book) == null || incoming.hit != target ||
                    measured == null || measured.chapterId != target.chapterId || measured.blockId != target.blockId ||
                    measured.kind != BookAnchorKind.BLOCK) {
                    targetError = "Не удалось проверить найденную строку. Повторите переход или продолжите чтение вручную"
                    return false
                }
                // position() deliberately ignores the viewport while positioning. Commit the
                // measured line, including its fraction and following gap, before consuming
                // the serialized request so recreation can never lose an uncommitted jump.
                cursor.observe(measured, mode)
                if (!readingStore.saveReading(snapshot())) {
                    targetError = "Не удалось сохранить найденную строку. Повторите переход или продолжите чтение вручную"
                    return false
                }
                if (!latestPendingHandled(incoming)) {
                    targetError = "Не удалось завершить переход. Повторите переход или продолжите чтение вручную"
                    return false
                }
                targetUnresolved = false
                targetError = null
            }
            if (searchLine?.hit == target) wordMark = target.wordMark()
            pendingSearch = null
        }
        return true
    }
    val positioningRequest = layoutPrefix to seekRevision
    val latestPositioningRequest by rememberUpdatedState(positioningRequest)
    LaunchedEffect(book.contentHash, mode, showAltar, seekRevision) {
        val work = currentCoroutineContext()[Job]!!
        positioningOwner.job = work
        positioning = true
        playing = false
        try {
            val jumped = if (targetUnresolved) withTimeoutOrNull(4_000) { scrollToCursor() } ?: false else scrollToCursor()
            if (!jumped && targetUnresolved && targetError == null)
                targetError = "Не удалось найти строку в открытом тексте. Повторите переход или продолжите чтение вручную"
        } finally {
            if (positioningOwner.job === work) {
                positioningOwner.job = null
                // A superseded job cannot declare the new layout ready. A manual drag can
                // cancel this request and resume saving the actual visible reading position.
                if (latestPositioningRequest == positioningRequest) {
                    meaningReturnAnchor = null
                    positioning = false
                }
            }
        }
    }
    val latestPosition by rememberUpdatedState(newValue = { position() })
    val canSavePosition by rememberUpdatedState(isSaved && !targetUnresolved)
    LaunchedEffect(book.contentHash, mode, showAltar, wordsPerMinute, isSaved, targetUnresolved) {
        snapshotFlow { if (positioning || targetUnresolved || meaningSession != null) null else viewport() }.collectLatest { visible ->
            if (visible == null) return@collectLatest
            cursor.observe(visible, mode)
            delay(400)
            // Small cursor writes are serialized on the owner thread. A late IO job cannot
            // overwrite the more recent synchronous lifecycle snapshot.
            if (!superseded && isSaved && !targetUnresolved) saveError = !readingStore.saveReading(snapshot())
        }
    }
    DisposableEffect(lifecycle, meaningOwner, view) {
        fun suspendReading(leavingBook: Boolean = false) {
            view.keepScreenOn = false
            if (leavingBook) playing = false else pauseAtCurrentLine()
            if (!positioning && !superseded && canSavePosition)
                saveError = !readingStore.saveReading(latestPosition())
        }
        // Split-screen and the system notification shade can take focus without onPause.
        // Recover the screen-on flag only. Playback always needs a new, explicit tap.
        val tree = view.viewTreeObserver
        val focusObserver = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused) view.keepScreenOn = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            else if (playing) suspendReading() else view.keepScreenOn = false
        }
        if (tree.isAlive) tree.addOnWindowFocusChangeListener(focusObserver)
        view.keepScreenOn = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && view.hasWindowFocus()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) view.keepScreenOn = view.hasWindowFocus()
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) suspendReading()
        }
        lifecycle.addObserver(observer)
        onDispose {
            if (tree.isAlive) tree.removeOnWindowFocusChangeListener(focusObserver)
            lifecycle.removeObserver(observer)
            suspendReading(leavingBook = true)
        }
    }
    val manualScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    pauseAtCurrentLine()
                    if (!cancelPendingTarget()) return Offset.Zero
                    pendingSearch = null
                    positioningOwner.job?.cancel()
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(playing, wordsPerMinute, mode, blocksHourPlayback, lifecycle) {
        if (!playing) return@LaunchedEffect
        if (blocksHourPlayback || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            playing = false
            return@LaunchedEffect
        }
        var previous = withFrameNanos { it }
        while (playing && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            val frame = withFrameNanos { it }
            // Pause can arrive while awaiting this frame. Do not move one last pixel
            // after the lifecycle observer has already saved the visible line.
            if (!playing || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) break
            val elapsed = ((frame - previous) / 1_000_000_000f).coerceIn(0f, .1f)
            previous = frame
            val visible = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex } ?: continue
            val item = (visible.key as? String)?.let(itemKeys::get)
            if (item == null && visible.key != endKey) continue
            // The source does not contain this hymn, so its duration cannot be inferred.
            // Keep the actual viewport unchanged until the reader explicitly continues.
            if (item?.block?.kind == BookBlockKind.LOCAL_VARIATION) {
                playing = false
                break
            }
            val speed = BookAutoScroll.pixelsPerSecond(visible.size.toFloat(), with(density) { 20.dp.toPx() },
                item?.let { spokenWords[it.id] }, wordsPerMinute)
            val remaining = visible.offset + visible.size + with(density) { 20.dp.toPx() } - list.layoutInfo.viewportStartOffset
            val consumed = list.scrollBy(BookAutoScroll.frameDistance(speed, elapsed, remaining))
            if (consumed == 0f && !list.canScrollForward) playing = false
        }
    }
    fun preparePlayback(): Boolean {
        if (positioning || superseded || switchingPart || meaningOpening || meaningSession != null ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return false
        pauseMark = null
        val cancellingTarget = targetUnresolved
        if (!cancelPendingTarget()) return false
        if (cancellingTarget) { pendingSearch = null; positioningOwner.job?.cancel() }
        return !targetUnresolved
    }
    fun openMeaning() {
        if (meaningOpening || meaningSession != null || sheet != null || positioning || targetUnresolved || switchingPart || superseded) return
        // Stop the frame loop synchronously. stopScroll also ends a manual fling before
        // materializing the actual viewport; no suspension separates capture from the sheet.
        playing = false
        meaningFocusReturnRequested = false
        meaningOpening = true
        val owner = meaningOwner
        val returnKeyboardFocus = meaningButtonFocused && inputModeManager.inputMode == InputMode.Keyboard
        scope.launch {
            try {
                list.stopScroll()
                currentCoroutineContext().ensureActive()
                if (latestMeaningOwner !== owner || positioning || targetUnresolved || switchingPart || superseded || sheet != null) return@launch
                val captured = position()
                val presentation = meaningPresentationAnchor()
                val content = (if (presentation != null) BookMeaningContent.captureQuietGroup(book, captured, dismissal)
                    else BookMeaningContent.capture(book, captured, dismissal)) ?: return@launch
                if (isSaved) saveError = !readingStore.saveReading(captured)
                meaningSession = BookMeaningReaderSession(owner, content, presentation, returnKeyboardFocus)
            } finally {
                if (latestMeaningOwner === owner) meaningOpening = false
            }
        }
    }
    fun changeMode(value: BookReadingMode) {
        if (value == BookReadingMode.MEANING) { openMeaning(); return }
        if (value == mode) return
        if (!cancelPendingTarget()) return
        meaningFocusReturnRequested = false
        position()
        meaningSession = null
        playing = false
        positioning = true
        pendingSearch = null
        lastTextMode = value
        storedMode = value
    }
    fun changePrivateVisibility(nextAltar: Boolean) {
        if (switchingPart || superseded || !cancelPendingTarget()) return
        playing = false
        scope.launch {
            val pendingPosition = if (positioning) position() else null
            positioningOwner.job?.cancel()
            list.stopScroll()
            currentCoroutineContext().ensureActive()
            if (switchingPart || superseded) return@launch
            val current = pendingPosition ?: position()
            val currentBlock = book.blocks.singleOrNull { it.id == current.blockId }
            var target = current.copy(showAltar = nextAltar)
            if (current.anchorKind != BookAnchorKind.END && currentBlock != null &&
                !visibility.isVisible(currentBlock, nextAltar)) {
                val group = visibility.quietGroup?.takeIf { current.blockId in it.blockIds }
                if (group != null) target = target.copy(chapterId = group.chapterId, blockId = group.introductionId,
                    fraction = 0f, followingGapFraction = 0f, anchorKind = BookAnchorKind.BLOCK)
                else {
                    val oldIndex = book.chapters.indexOfFirst { it.id == current.chapterId }.coerceAtLeast(0)
                    val chapter = book.chapters.drop(oldIndex).firstOrNull { visibility.firstVisible(it, nextAltar) != null }
                        ?: book.chapters.lastOrNull { visibility.firstVisible(it, nextAltar) != null }
                        ?: return@launch
                    target = target.copy(chapterId = chapter.id,
                        blockId = requireNotNull(visibility.firstVisible(chapter, nextAltar)).id,
                        fraction = 0f, followingGapFraction = 0f, anchorKind = BookAnchorKind.HEADER)
                }
            }
            if (isSaved && !readingStore.saveReading(target)) { saveError = true; return@launch }
            if (target.blockId != current.blockId || target.anchorKind != current.anchorKind)
                cursor.seek(target.chapterId, target.blockId, target.anchorKind, target.fraction)
            pendingSearch = null
            searchLine = null
            positioning = true
            showAltar = nextAltar
            seekRevision++
        }
    }
    fun openSearch(useMicrophone: Boolean) { playing = false; microphoneFirst = useMicrophone; sheet = "search" }
    fun openCalendar() {
        playing = false
        sheet = "calendar"
        offlineControls?.onCheck?.invoke()
    }
    fun openDedication() {
        val controls = latestDedicationControls ?: return
        if (controls.parishId != parishId || controls.busy || switchingPart || superseded) return
        playing = false
        dedicationActionError = null
        // Retain all three typed states. An unreadable profile is never absence.
        dedicationSession = BookDedicationReaderSession(dedicationOwner, controls)
        sheet = "dedication"
    }
    suspend fun beginDedication(proof: PatronalEventProof, expectedProfile: PatronalProfileLookup): BookDedicationStart {
        val selection = dedicationSession ?: return BookDedicationStart.STALE_ROUTE
        if (selection.owner !== latestDedicationOwner || sheet != "dedication" || switchingPart || superseded ||
            selection.controls.expectedProfile != expectedProfile) return BookDedicationStart.STALE_ROUTE
        if (!cancelPendingTarget()) return BookDedicationStart.STORAGE_FAILED
        playing = false
        microphoneFirst = false
        val pendingPosition = if (positioning) position() else null
        positioningOwner.job?.cancel()
        list.stopScroll()
        currentCoroutineContext().ensureActive()
        val controls = latestDedicationControls ?: return BookDedicationStart.STALE_ROUTE
        if (selection.owner !== latestDedicationOwner || dedicationSession !== selection ||
            sheet != "dedication" || controls.parishId != parishId || superseded) return BookDedicationStart.STALE_ROUTE
        val current = pendingPosition ?: position()
        // The live parent verifies ownership before it commits this cursor. No
        // child save may race a changed route or an independently accepted book.
        val started = controls.beginSourceChange(proof, expectedProfile, current)
        if (started == BookDedicationStart.OPENED) {
            superseded = true
            sheet = null
            dedicationSession = null
            pendingSearch = null
            searchLine = null
        }
        return started
    }
    fun returnDedicationSource() {
        val controls = latestDedicationControls ?: return
        if (controls.onReturn == null || controls.busy || dedicationReturning || switchingPart || superseded) return
        if (!cancelPendingTarget()) return
        val owner = dedicationOwner
        playing = false
        dedicationReturning = true
        dedicationActionError = null
        dedicationReturnWork.job = scope.launch {
            try {
                val pendingPosition = if (positioning) position() else null
                positioningOwner.job?.cancel()
                list.stopScroll()
                currentCoroutineContext().ensureActive()
                if (owner !== latestDedicationOwner || sheet != "calendar" || superseded) return@launch
                if (latestDedicationControls?.onReturn?.invoke(pendingPosition ?: position()) == true) {
                    superseded = true
                    sheet = null
                } else dedicationActionError = "Не удалось вернуться к прежнему тексту. Попробуйте еще раз"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { dedicationActionError = "Не удалось вернуться к прежнему тексту. Попробуйте еще раз" }
            finally { dedicationReturning = false }
        }
    }
    fun reopenActive() {
        if (switchingPart || superseded || !cancelPendingTarget()) return
        playing = false
        microphoneFirst = false
        sheet = null
        // Retire this reader before its parent can mount another accepted edition.
        // Neither disposal nor the lifecycle observer may publish the old cursor.
        superseded = true
        if (offlineControls?.onReopenActive?.invoke() == true) {
            positioningOwner.job?.cancel()
            pendingSearch = null
            searchLine = null
        } else {
            superseded = false
            partSwitchError = "Не удалось открыть текст заново. Попробуйте еще раз"
        }
    }
    fun continueAfterLocalVariation() {
        if (positioning || switchingPart || superseded || !cancelPendingTarget()) return
        // Read the measured item again after resolving any pending search transaction.
        val measured = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex } ?: return
        val current = (measured.key as? String)?.let(itemKeys::get)
            ?.takeIf { it.block?.kind == BookBlockKind.LOCAL_VARIATION } ?: return
        val index = measured.index
        if (items.getOrNull(index)?.id != current.id) return
        val next = items.getOrNull(index + 1)
        playing = false
        positioningOwner.job?.cancel()
        positioning = true
        pendingSearch = null
        searchLine = null
        if (next == null) cursor.seek(current.chapter.id, requireNotNull(current.block).id, BookAnchorKind.END)
        else {
            val blockId = next.block?.id ?: firstVisible(next.chapter)?.id
                ?: next.chapter.blocks.first().id
            cursor.seek(next.chapter.id, blockId, if (next.block == null) BookAnchorKind.HEADER else BookAnchorKind.BLOCK)
        }
        seekRevision++
    }
    fun acceptUpdate() {
        if (!cancelPendingTarget()) return
        playing = false
        // The current text may not exist on disk. Publish only the saved successor's
        // rebased cursor, in one commit, without an intermediate dangling bookmark.
        superseded = onAcceptUpdate?.invoke(position()) == true
        if (superseded) sheet = null else updateFailureRevision++
    }
    fun openOptions() {
        playing = false
        // Placement belongs to this opening, not to a later asynchronous candidate.
        optionsOfferAtTop = onAcceptUpdate != null
        optionsOfferShown = optionsOfferAtTop
        optionsRussianTarget = observedRussianTarget
        optionsRussianClaim = russianClaim(optionsRussianTarget)
        optionsRussianSpace = optionsRussianClaim != null
        sheet = "options"
    }
    fun saveAndChangeBook(target: ServiceBookKey, accept: (ServiceBookKey) -> Boolean) {
        if (journey == null || target == book.key || switchingPart || superseded) return
        if (!cancelPendingTarget()) return
        playing = false
        microphoneFirst = false
        pendingSearch = null
        searchLine = null
        sheet = null
        switchingPart = true
        scope.launch {
            try {
                // Preserve an in-progress semantic seek, otherwise use the stopped viewport.
                val pendingPosition = if (positioning) position() else null
                positioningOwner.job?.cancel()
                list.stopScroll()
                val current = pendingPosition ?: position()
                partSwitchError = when {
                    !isSaved -> "Текст пока не сохранен. Обновите его в настройках чтения"
                    !readingStore.saveReading(current) -> "Не удалось сохранить место. Вы остались в этой части"
                    !accept(target) -> "Не удалось открыть выбранный текст. Попробуйте еще раз"
                    else -> { superseded = true; null }
                }
            } finally { switchingPart = false }
        }
    }
    fun choosePart(target: ServiceBookKey) {
        if (journey != null && target in journey.parts) saveAndChangeBook(target, onChoosePart)
    }
    fun chooseVersion(target: ServiceBookKey) {
        if (journey == null) { sheet = null; onChooseVersion(target) }
        else if (journey.replacePart(book.key, target) != null) saveAndChangeBook(target, onChooseJourneyVersion)
    }
    fun chooseLocatedHit(located: BookLocatedSearchHit) {
        if (switchingPart || superseded) return
        if (located.bookKey == book.key) {
            val hit = located.validatedFor(book)?.hit ?: return
            if (!cancelPendingTarget()) return
            playing = false
            rememberPlace(if (located == clueLocation) readingClue else null)
            positioning = true
            cursor.seek(hit.chapterId, hit.blockId)
            searchLine = null
            pendingSearch = hit
            storedMode = hit.mode
            lastTextMode = hit.mode
            if (book.blocks.singleOrNull { it.id == hit.blockId }?.let(visibility::isPrivate) == true) showAltar = true
            sheet = null
            seekRevision++
            return
        }
        if (journey == null || located.bookKey !in journey.parts || located.validated() == null) return
        if (!cancelPendingTarget()) return
        playing = false
        switchingPart = true
        partSwitchError = null
        scope.launch {
            try {
                val pendingPosition = if (positioning) position() else null
                positioningOwner.job?.cancel()
                list.stopScroll()
                val current = pendingPosition ?: position()
                partSwitchError = when {
                    !isSaved -> "Текст пока не сохранен. Обновите его в настройках чтения"
                    !readingStore.saveReading(current) -> "Не удалось сохранить место. Вы остались в этой части"
                    !onChooseSearchHit(located) -> "Не удалось открыть найденный текст. Попробуйте еще раз"
                    else -> { superseded = true; sheet = null; null }
                }
            } finally { switchingPart = false }
        }
    }
    // The UI keeps stable forwarding lambdas, while every composition publishes its
    // current mode, item maps and parent actions in a fresh owner-scoped bundle.
    // Wrapping ::changeMode in rememberUpdatedState alone would still compare equal.
    val events = BookReaderEvents(
        changeMode = { value -> changeMode(value) }, acceptUpdate = { acceptUpdate() },
        openOptions = { openOptions() },
        openCalendar = { openCalendar() }, choosePart = { value -> choosePart(value) },
        chooseVersion = { value -> chooseVersion(value) }, chooseLocatedHit = { value -> chooseLocatedHit(value) },
        openDedication = { openDedication() }, beginDedication = { proof, expected -> beginDedication(proof, expected) },
        returnDedicationSource = { returnDedicationSource() }, reopenActive = { reopenActive() })
    val eventState = remember(meaningOwner) { mutableStateOf(events) }
    eventState.value = events
    val currentEvents by eventState
    val acceptCalendarUpdate: () -> Unit = { currentEvents.acceptUpdate() }
    val chooseDedication: () -> Unit = { currentEvents.openDedication() }


    BoxWithConstraints(Modifier.fillMaxSize()) {
    // Use this reader's actual space, including split-screen and in-app constraints.
    val shortViewport = maxHeight < 420.dp
    val tightHeader = shortViewport && maxWidth < 420.dp
    val compactPlayback = useCompactPlayback(maxHeight, density.fontScale)
    val compactIntro = density.fontScale >= 1.5f || shortViewport
    val toolbarMode = compactIntro
    val expandedCompactToolbar = density.fontScale >= 1.5f && !shortViewport
    // Reserve the same two-line title and controls before, during and after playback.
    // Tighten their spacing in small large-type windows, never the prayer or touch targets.
    val denseToolbar = expandedCompactToolbar && compactPlayback && density.fontScale > 1.5f
    val compactLabels = shortViewport || density.fontScale > 1.5f ||
        (maxWidth < 360.dp && density.fontScale > 1.1f)
    Scaffold(containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = {
            BookUpdateNoticeHost(noticeLifetime, book.key, book.contentHash, russianUpdateOwner,
                russianUpdate, observedRussianTarget, readerViewport,
                visible = sheet == null && meaningSession == null,
                allowInformation = mode == BookReadingMode.RUSSIAN && !positioning && !targetUnresolved &&
                    !switchingPart && !superseded && !meaningOpening && !playing && !list.isScrollInProgress && isSaved,
                updateAvailable = onAcceptUpdate != null, errorRevision = updateFailureRevision, errorMessage = loadWarning,
                onReview = { blockId ->
                    if (russianClaim()?.blockId == blockId && !positioning && !targetUnresolved && !superseded)
                        currentEvents.openOptions()
                })
        },
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = GuideMetrics.readingWidth).statusBarsPadding()) {
                    val inset = if (tightHeader) 4.dp else 12.dp
                    Row(Modifier.fillMaxWidth().padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(inset)) {
                        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("book_back")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
                        }
                        BookChapterButton(
                            title = currentSectionTitle,
                            chapterNumber = remember(book, currentChapter.id) {
                                book.chapters.indexOfFirst { it.id == currentChapter.id } + 1
                            },
                            subtitle = when {
                                compactLabels -> null
                                journey?.isEveningTexts == true -> "${book.key.worship.title} · базовый текст"
                                journey != null && journey.parts.size > 1 ->
                                    "${book.key.worship.title} · ${journey.parts.indexOf(book.key) + 1} из ${journey.parts.size}"
                                else -> book.key.worship.title
                            },
                            short = shortViewport, dense = denseToolbar, modifier = Modifier.weight(1f),
                            onClick = { playing = false; sheet = "order" })
                        if (toolbarMode && !expandedCompactToolbar) BookModePicker(mode, { currentEvents.changeMode(it) }, onOpen = {
                            playing = false; meaningFocusReturnRequested = false
                        }, compact = true, iconOnly = true,
                            meaningEnabled = !positioning && !targetUnresolved && !meaningOpening, meaningTarget = meaningTarget)
                        if (!expandedCompactToolbar) BookReaderSettingsButton(onAcceptUpdate != null,
                            onClick = { currentEvents.openOptions() })
                    }
                    if (expandedCompactToolbar) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                        .padding(top = if (denseToolbar) 3.dp else 12.dp, bottom = if (denseToolbar) 2.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BookModePicker(mode, { currentEvents.changeMode(it) }, onOpen = {
                            playing = false; meaningFocusReturnRequested = false
                        }, compact = true, meaningIconOnly = true, modifier = Modifier.weight(1f), dense = denseToolbar,
                            meaningEnabled = !positioning && !targetUnresolved && !meaningOpening, meaningTarget = meaningTarget)
                        BookReaderSettingsButton(onAcceptUpdate != null,
                            onClick = { currentEvents.openOptions() })
                    }
                    if (!toolbarMode) BookModePicker(mode, { currentEvents.changeMode(it) }, onOpen = {
                        playing = false; meaningFocusReturnRequested = false
                    },
                        meaningEnabled = !positioning && !targetUnresolved && !meaningOpening, meaningTarget = meaningTarget)
                    if (hourReview.needsReview) TextButton(onClick = { playing = false; sheet = "hour_review" },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_hours_review")) {
                        Text(if (hourReview.compositionOnly) "Набор включает не все части - подробнее" else "Текст часов требует сверки - подробнее")
                    }
                    if (journey?.isEveningTexts == true) journey.parts.singleOrNull { it != book.key }?.let { other ->
                        TextButton(onClick = { currentEvents.choosePart(other) }, enabled = !switchingPart,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_open_other_part")) {
                            Text(if (other.worship == WorshipKind.MATINS) "Открыть утреню" else "Открыть вечерню")
                        }
                    }
                    if (saveError) Text("Не удалось сохранить место",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).testTag("book_save_error"))
                    targetError?.let { message ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).testTag("book_search_jump_error")) {
                            Text(message, color = MaterialTheme.colorScheme.error)
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val retryButton: @Composable (Modifier) -> Unit = { modifier ->
                                    TextButton(onClick = { targetError = null; searchLine = null; seekRevision++ },
                                        modifier = modifier.heightIn(min = 48.dp).testTag("book_search_jump_retry")) { Text("Повторить переход") }
                                }
                                val manualButton: @Composable (Modifier) -> Unit = { modifier ->
                                    TextButton(onClick = {
                                        if (cancelPendingTarget()) { pendingSearch = null; positioningOwner.job?.cancel() }
                                    }, modifier = modifier.heightIn(min = 48.dp).testTag("book_search_jump_cancel")) { Text("Читать вручную") }
                                }
                                if (maxWidth < 340.dp || density.fontScale > 1.3f) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        retryButton(Modifier.fillMaxWidth())
                                        manualButton(Modifier.fillMaxWidth())
                                    }
                                } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    retryButton(Modifier.weight(1f))
                                    manualButton(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    partSwitchError?.let { Text(it,
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
                            .testTag("book_part_switch_error").semantics { liveRegion = LiveRegionMode.Polite }) }
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = GuideMetrics.readingWidth).navigationBarsPadding()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (playing) {
                        Box(Modifier.fillMaxWidth().padding(top = if (compactPlayback) 0.dp else 6.dp), contentAlignment = Alignment.Center) {
                            BookPlaybackTempo(wordsPerMinute, compactPlayback) { faster ->
                                if (playing && !switchingPart && !superseded)
                                    wordsPerMinute = bookTempoStep(wordsPerMinute, faster)
                            }
                        }
                    } else if (showPauseReturn && !compactPlayback) {
                        BookPauseReturn({ returnToPlace(fromPause = true) }, { pauseMark = null })
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        BookReaderAction("Найти", Icons.Default.Search, "Найти место", { openSearch(false) },
                            Modifier.weight(1f).testTag("book_find"), iconsOnly = compactLabels)
                        BookReaderAction(if (blocksHourPlayback) "Сверить" else if (currentLocalVariation != null) "Дальше"
                            else if (playing) "Пауза" else "Прокрутка",
                            if (blocksHourPlayback) Icons.Default.Info else if (currentLocalVariation != null)
                                Icons.AutoMirrored.Filled.ArrowForward else if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (blocksHourPlayback) "Проверить текст часов" else if (currentLocalVariation != null)
                                "Продолжить после местного песнопения" else if (playing) "Остановить прокрутку" else "Прокручивать текст",
                            { if (blocksHourPlayback) { playing = false; sheet = "hour_review" }
                            else if (currentLocalVariation != null) continueAfterLocalVariation()
                            else if (playing) pauseAtCurrentLine()
                            else if (preparePlayback()) playing = true },
                            Modifier.weight(1f).testTag("book_play"), emphasized = true, iconsOnly = compactLabels)
                        BookReaderAction("Микрофон", Icons.Default.Mic, "Найти по микрофону", { openSearch(true) },
                            Modifier.weight(1f).testTag("book_microphone"), iconsOnly = compactLabels)
                    }
                }
            }
        }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            // In a short window a wrapped offer and live tempo row can crowd out the prayer.
            // Playback only defers the offer. Pausing brings it back without seeking.
            if (readingClue != null && !clueHandled && !targetUnresolved && !superseded && !switchingPart &&
                !(compactPlayback && playing)) {
                BookClueOffer(clueTarget.takeIf { clueLocation != null }, compactIntro,
                    showOriginal = mode == BookReadingMode.RUSSIAN, enabled = !positioning, onDismiss = { clueHandled = true }) {
                    if (!clueHandled && meaningOwner === latestMeaningOwner && !positioning && !switchingPart &&
                        !superseded && !targetUnresolved) {
                        // Capture the current language and position before measuring the original line.
                        if (clueLocation == null) openSearch(false)
                        else currentEvents.chooseLocatedHit(clueLocation)
                    }
                }
                if (!compactPlayback) Spacer(Modifier.height(6.dp))
            } else if (jumpOrigin != null && !shortViewport && !superseded && !switchingPart && !targetUnresolved) {
                BookReturnToPlace(!positioning && !meaningOpening, compactIntro, { returnToPlace() }) {
                    jumpOrigin = null
                    wordMark = null
                }
                if (!compactPlayback) Spacer(Modifier.height(6.dp))
            }
            LazyColumn(Modifier.weight(1f).widthIn(max = GuideMetrics.readingWidth).fillMaxWidth().nestedScroll(manualScroll)
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInRoot()
                    if (readerViewport != bounds) readerViewport = bounds
                }
                .pointerInput(Unit) {
                    // Touch means "let me read" even without dragging. Observe the
                    // initial event without consuming links, scrolling or other gestures.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        pauseAtCurrentLine()
                        val cancellingTarget = targetUnresolved
                        if (cancelPendingTarget()) {
                            pendingSearch = null
                            if (cancellingTarget) positioningOwner.job?.cancel()
                        }
                    }
                }.testTag("book_content"),
                state = list, contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                items(items, key = { "${layoutPrefix}page:${it.id}" }) { item ->
                    // Keep the top inset inside the header: LazyColumn's leading content
                    // padding would reveal a clipped tail of the previous prayer after a jump.
                    if (item.quietGroup != null) {
                        val expanded = showAltar
                        OutlinedCard(Modifier.fillMaxWidth().testTag("book_quiet_group")) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(item.quietGroup.title, style = MaterialTheme.typography.titleMedium)
                                Text(item.quietGroup.explanation, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = { changePrivateVisibility(!expanded) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_quiet_toggle")) {
                                    Text(if (expanded) "Свернуть тихие и алтарные тексты" else "Показать тихие и алтарные тексты")
                                }
                            }
                        }
                    } else if (item.block == null) Column(Modifier.fillMaxWidth().padding(
                        top = if (item.chapter.id == items.first().chapter.id && !compactIntro) 20.dp else 8.dp, bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (item.chapter.id == items.first().chapter.id) {
                            if (!compactIntro) Text(if (polyeleosBook) "Полиелейная утреня" else book.title,
                                style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                            if (polyeleosBook || uncheckedPolyeleosJourney) Text(
                                if (polyeleosBook) "По календарю Азбуки веры"
                                else "Прежний вариант утрени - полиелейный порядок не проверен",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("book_rank_note"))
                            val date = LocalDate.parse(book.key.date).format(DateTimeFormatter.ofPattern(
                                if (compactIntro) "dd.MM.uuuu" else "d MMMM uuuu", Locale.forLanguageTag("ru")))
                            Text(if (compactIntro) "${if (polyeleosBook) "Полиелейная утреня" else book.key.worship.title} · $date"
                                else "Тексты на $date",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("book_saved"))
                            loadWarning?.takeIf { updateFailureRevision == 0 }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            BookDetailsButton(offlineControls, isSaved, { currentEvents.openCalendar() }, Modifier.testTag("book_open_calendar"))
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(openingDisplay.title(item.chapter), style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif),
                            modifier = Modifier.testTag("book_section_title_${item.chapter.id}").semantics { heading() })
                    } else BookTextBlock(book, item.block, mode, textSize, dismissal,
                        searchHit = pendingSearch?.takeIf { it.blockId == item.block.id && it.mode == mode },
                        markedWords = wordMark?.takeIf { it.blockId == item.block.id && it.mode == mode }?.range,
                        searchRevision = seekRevision,
                        onSearchLine = { line -> if (pendingSearch == line.hit) searchLine = line },
                        russianGeometryOwner = noticeLifetime,
                        onRussianGeometry = ({ geometry: BookRussianTextGeometry ->
                            if (russianGeometry != geometry) russianGeometry = geometry
                        }).takeIf { mode == BookReadingMode.RUSSIAN && currentItem.id == item.id &&
                            BookBlockPresentation.effectiveRussian(book, item.block, dismissal) == null },
                        onChooseDedication = chooseDedication.takeIf { dedicationControls != null && item.block.id == dedicationEntryId },
                        dedicationBusy = dedicationControls?.busy == true)
                }
                item(key = endKey) {
                    // A full end page lets the last short chapter and the END anchor align at the top too.
                    Column(Modifier.fillParentMaxHeight(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    HorizontalDivider()
                    Text("Конец последования", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("book_end"))
                    journey?.parts?.getOrNull(journey.parts.indexOf(book.key) + 1)?.let { next ->
                        Button(onClick = { currentEvents.choosePart(next) }, enabled = !switchingPart,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("book_next_part")) {
                            Text(if (journey.isEveningTexts) "Открыть утреню"
                                else if (journey.isHoursLiturgyTexts) bookPartAction(next.worship) else "Перейти к утрене")
                        }
                    }
                    TextButton(onClick = { sheet = "sources" }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Источники и состав текста") }
                    }
                }
            }
        }
    }
    }
    LaunchedEffect(meaningOwner, meaningFocusReturnRequested, positioning, targetUnresolved,
        meaningOpening, meaningSession, sheet, superseded) {
        if (sheet != null || superseded) {
            meaningFocusReturnRequested = false
            return@LaunchedEffect
        }
        if (!meaningFocusReturnRequested || positioning || targetUnresolved || meaningOpening ||
            meaningSession != null) return@LaunchedEffect
        // Scaffold and BoxWithConstraints subcompose the enabled button during measure.
        // The parent effect can start before that pass or inside Android's focus callback.
        if (!view.awaitReaderWindowFocus()) return@LaunchedEffect
        withFrameNanos { }
        if (meaningFocusReturnRequested && view.hasWindowFocus() && latestMeaningOwner === meaningOwner &&
            meaningSession == null && sheet == null && !superseded && !positioning && !targetUnresolved && !meaningOpening &&
            inputModeManager.inputMode == InputMode.Keyboard && view.isAttachedToWindow &&
            meaningCoordinates?.isAttached == true) meaningFocus.requestFocus()
        meaningFocusReturnRequested = false
    }
    meaningSession?.takeIf { it.owner === meaningOwner && sheet == null && !superseded }?.let { session ->
        fun dismissMeaning() {
            if (latestMeaningOwner !== session.owner || meaningSession !== session) return
            // Reapply the same semantic anchor if text reflowed while the modal was open.
            // No chapter seek or language switch is involved.
            meaningReturnAnchor = session.presentationAnchor
            meaningReturnRevision = seekRevision + 1
            positioning = true
            seekRevision++
            meaningSession = null
            playing = false
            meaningFocusReturnRequested = session.returnKeyboardFocus
        }
        BookMeaningSheet(session.content, textSize, { dismissMeaning() }, onOpenUrl = { url ->
            if (latestMeaningOwner === session.owner && meaningSession === session && !superseded) onOpenUrl(url)
        })
    }
    fun dismissBookSheet() {
        dedicationReturnWork.job?.cancel()
        sheet = null
        dedicationSession = null
    }
    if (sheet != null) GuideModalSheet(
        modifier = if (sheet == "options") Modifier.testTag("book_options_sheet") else Modifier,
        onDismiss = ::dismissBookSheet) {
        when (sheet) {
            "hour_review" -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (hourReview.compositionOnly) "Неполный набор частей" else "Текст часов требует сверки",
                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("book_hours_review_title"))
                Text(hourReview.message, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("book_hours_review_message"))
                targetError?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("book_hours_playback_error"))
                }
                if (hourReview.status == BookHourReviewStatus.UNKNOWN && !hourReview.compositionOnly)
                    Button(onClick = {
                        playing = false
                        if (preparePlayback()) {
                            uncheckedPlaybackAllowed = true
                            sheet = null
                            playing = true
                        }
                    },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_hours_allow_unchecked_playback")) {
                        Text("Прокручивать этот текст")
                    }
                journey?.takeIf { it.isHoursLiturgyTexts }?.parts?.singleOrNull {
                    it.worship == WorshipKind.LITURGY && it != book.key
                }?.let { liturgy ->
                    Button(onClick = { currentEvents.choosePart(liturgy) }, enabled = !switchingPart,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_hours_open_liturgy")) {
                        Text("Открыть литургию")
                    }
                }
                if (hourReview.status == BookHourReviewStatus.UNKNOWN && !hourReview.compositionOnly)
                    OutlinedButton(onClick = { sheet = null; onRefresh() }, enabled = !refreshing,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_hours_refresh")) {
                        Text("Обновить и проверить текст")
                    }
                OutlinedButton(onClick = { onOpenUrl(BookHourSourceReview.guidanceUrl(book)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Богослужебные указания") }
                OutlinedButton(onClick = { onOpenUrl(book.sourceUrl) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (book.key.worship == WorshipKind.LITURGY) "Исходный текст литургии" else "Исходный текст часа")
                }
                TextButton(onClick = { sheet = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Читать самостоятельно")
                }
            }
            "search" -> BookSearchSheet(book, microphoneFirst, lastTextMode,
                onSelect = { currentEvents.chooseLocatedHit(BookLocatedSearchHit(book.key, book.contentHash, it)) },
                otherPart = journey?.parts?.singleOrNull { it != book.key }?.worship,
                onOpenOtherPart = { journey?.parts?.singleOrNull { it != book.key }?.let { currentEvents.choosePart(it) } },
                corpusLoader = searchCorpusLoader, onSelectLocated = { currentEvents.chooseLocatedHit(it) },
                selectionError = partSwitchError, selecting = switchingPart, dismissal = dismissal,
                onDismiss = ::dismissBookSheet)
            "order" -> Column(Modifier.fillMaxWidth().heightIn(max = 640.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Порядок службы", modifier = Modifier.weight(1f).semantics { heading() },
                        style = if (density.fontScale >= 1.5f) MaterialTheme.typography.titleMedium
                            else MaterialTheme.typography.headlineSmall)
                    FilledTonalIconButton(onClick = { openSearch(false) }, modifier = Modifier.size(48.dp)
                        .testTag("book_order_find")) {
                        Icon(Icons.Default.Search, "Найти по словам")
                    }
                    IconButton(onClick = ::dismissBookSheet, modifier = Modifier.size(48.dp).testTag("book_order_close")) {
                        Icon(Icons.Default.Close, "Закрыть порядок службы")
                    }
                }
                val bothReturns = showPauseReturn && jumpOrigin != null
                if (!bothReturns && (showPauseReturn || jumpOrigin != null)) {
                    BookOrderReturn(showPauseReturn, !positioning) { returnToPlace(it) }
                }
                // Keep the list usable with large type and in landscape. Help stays available in options too.
                if (jumpOrigin == null && !showPauseReturn && density.fontScale < 1.5f &&
                    androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 540) GuideMomentAction(
                    book.key.worship, readingClue.takeIf { clueTarget?.chapterId == currentChapter.id }, "book_order_meaning")
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("book_order_list"),
                    state = rememberLazyListState(initialFirstVisibleItemIndex =
                        if (bothReturns || journey != null && journey.parts.size > 1) 0 else
                            book.chapters.indexOfFirst { it.id == currentChapter.id }.coerceAtLeast(0)),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Keep both actions reachable without pinning two rows above the chapters in landscape.
                    if (bothReturns) {
                        item { BookOrderReturn(true, !positioning) { returnToPlace(it) } }
                        item { BookOrderReturn(false, !positioning) { returnToPlace(it) } }
                    }
                    journey?.takeIf { it.parts.size > 1 }?.let { context -> item {
                        BookJourneyParts(context, book.key, { currentEvents.choosePart(it) }, "book_journey_parts", switchingPart)
                    } }
                    itemsIndexed(book.chapters, key = { _, chapter -> chapter.id }) { index, chapter ->
                        BookOrderEntry(chapter, openingDisplay.title(chapter), index, chapter.id == currentChapter.id,
                            visibility, clueTarget) {
                            if (!cancelPendingTarget()) return@BookOrderEntry
                            rememberPlace()
                            pendingSearch = null
                            cursor.seek(chapter.id, firstVisible(chapter)?.id ?: chapter.blocks.first().id, BookAnchorKind.HEADER)
                            if (chapter.blocks.none(::visible)) showAltar = true
                            positioning = true
                            sheet = null
                            seekRevision++
                        }
                    }
                }
            }
            // The dialog's real available height, rather than the reading Box, bounds this viewport.
            // Its fixed fraction keeps the expanded sheet anchor unchanged when a late offer appends.
            "options" -> Box(Modifier.fillMaxWidth().fillMaxHeight(.9f).testTag("book_options_viewport")) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).testTag("book_options"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val updateAvailable = onAcceptUpdate != null
                    val showOffer = optionsOfferShown || updateAvailable
                    if (updateAvailable && !optionsOfferShown) SideEffect {
                        optionsOfferShown = true
                        // A newly appended bottom offer may freeze the current proof; a top
                        // generic offer never grows when a descriptor arrives late.
                        if (!optionsOfferAtTop) {
                            optionsRussianClaim = russianClaim(optionsRussianTarget)
                            optionsRussianSpace = optionsRussianClaim != null
                        }
                    }
                    val contextualProof = optionsRussianClaim?.let { frozen ->
                        frozen.owner === noticeLifetime && russianClaim(optionsRussianTarget) == frozen
                    } == true
                    val updateWarning = loadWarning ?: if (updateFailureRevision > 0)
                        "Не удалось открыть обновленный текст. Вы остались в прежней редакции" else null
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Чтение", style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.weight(1f).semantics { heading() })
                        IconButton(onClick = ::dismissBookSheet, modifier = Modifier.size(48.dp).testTag("book_options_close")) {
                            Icon(Icons.Default.Close, "Закрыть настройки чтения")
                        }
                    }
                    if (showOffer && optionsOfferAtTop) BookUpdateOffer(updateAvailable, updateWarning,
                        reserveRussianContext = optionsRussianSpace, russianContextCurrent = contextualProof,
                        onAccept = { currentEvents.acceptUpdate() })
                    BookDetailsButton(offlineControls, isSaved, { currentEvents.openCalendar() }, Modifier.testTag("book_options_offline"))
                    Text("Темп прокрутки: $wordsPerMinute слов/мин", style = MaterialTheme.typography.titleMedium)
                    Slider(value = wordsPerMinute.toFloat(), onValueChange = { wordsPerMinute = it.toInt() },
                        modifier = Modifier.semantics { contentDescription = "Темп прокрутки"; stateDescription = "$wordsPerMinute слов в минуту" },
                        valueRange = BookAutoScroll.MIN_RATE.toFloat()..BookAutoScroll.MAX_RATE.toFloat())
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(value = showAltar, role = Role.Switch, onValueChange = { changePrivateVisibility(it) }),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Тихие молитвы и алтарные тексты", Modifier.weight(1f))
                        Switch(showAltar, onCheckedChange = null)
                    }
                    OutlinedButton(onClick = { sheet = null; onSettings() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Размер текста и тема") }
                    GuideMomentAction(book.key.worship, readingClue.takeIf { clueTarget?.chapterId == currentChapter.id }, "book_options_meaning")
                    TextButton(onClick = { sheet = "sources" }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Источники и вариант службы") }
                    OutlinedButton(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("book_refresh")) {
                        Text(if (refreshing) "Обновляем текст" else "Обновить текст и перевод")
                    }
                    if (!showOffer) loadWarning?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (showOffer && !optionsOfferAtTop) BookUpdateOffer(updateAvailable, updateWarning,
                        reserveRussianContext = optionsRussianSpace, russianContextCurrent = contextualProof,
                        onAccept = { currentEvents.acceptUpdate() })
                }
            }
            "calendar" -> BookCalendarContent(book, onOpenUrl, journey, offlineControls,
                onChoosePart = { currentEvents.choosePart(it) }, onReopenActive = { currentEvents.reopenActive() },
                onRefresh = onRefresh, refreshing = refreshing,
                onAcceptUpdate = acceptCalendarUpdate.takeIf { onAcceptUpdate != null },
                dedicationControls = dedicationControls, onChooseDedication = chooseDedication,
                onReturnDedication = { currentEvents.returnDedicationSource() }, dedicationReturning = dedicationReturning,
                dedicationActionError = dedicationActionError, onDismiss = ::dismissBookSheet)
            "dedication" -> dedicationSession?.let { selection ->
                val controls = selection.controls
                BookDedicationChooser(controls.services, controls.parishId, controls.parishTitle,
                    controls.calendarYear, controls.expectedProfile, onOpen = { proof, expected -> currentEvents.beginDedication(proof, expected) },
                    onDismiss = { sheet = null; dedicationSession = null }, onOpenUrl = onOpenUrl)
            }
            "sources" -> LazyColumn(Modifier.heightIn(max = 600.dp), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Состав книги", style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.weight(1f).semantics { heading() })
                        IconButton(onClick = ::dismissBookSheet, modifier = Modifier.size(48.dp).testTag("book_sources_close")) {
                            Icon(Icons.Default.Close, "Закрыть сведения о книге")
                        }
                    }
                    churchTypeInfo?.let {
                        Spacer(Modifier.height(12.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("book_church_type"))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(when {
                        polyeleosBook -> "Полиелейный вариант по календарю Азбуки веры. Основную память выбрал источник; в храме выбор песнопений может отличаться"
                        uncheckedPolyeleosJourney -> "Продолжено прежнее чтение утрени. Для этого варианта полиелейный порядок не проверялся"
                        else -> "Полное последование источника. На приходе отдельные молитвы и песнопения могут сокращаться или отличаться"
                    })
                    Spacer(Modifier.height(12.dp))
                    Text("Краткие пояснения в разделе \"Смысл\" подготовлены Феорией", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(if (refreshing) "Обновляем текст" else "Обновить текст и перевод")
                    }
                }
                items(book.notices.filterNot(BookHourSourceReview::isInternalNotice)) { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (hourReview.status != BookHourReviewStatus.NOT_APPLICABLE) item {
                    Text(hourReview.message, style = MaterialTheme.typography.bodyMedium)
                }
                item {
                    OutlinedButton(onClick = { currentEvents.openCalendar() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text("О дне и службе")
                    }
                }
                if (book.blocks.any { it.russian != null && it.translationSource == BookTranslationIndex.FEORIA_TRANSLATION_SOURCE }) {
                    item {
                        Text("Перевод Феории: отдельные фрагменты переведены нами с церковнославянского оригинала. Это русский текст молитв, а не краткие пояснения раздела \"Смысл\"",
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("book_feoria_translation_origin"))
                    }
                }
                items((listOf(BookSource(book.sourceTitle, book.sourceUrl)) + book.sources)
                    .filterNot { it == BookTranslationIndex.FEORIA_TRANSLATION_SOURCE }.distinctBy { it.url }) { source ->
                    TextButton(onClick = { onOpenUrl(source.url) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(source.title) }
                }
                if (book.key.topLevel == null && book.mainEventOptions.size > 1) {
                    item { Text("Вариант дня", style = MaterialTheme.typography.titleMedium) }
                    items(book.mainEventOptions) { option ->
                        OutlinedButton(onClick = { currentEvents.chooseVersion(book.key.copy(mainEvent = option.value)) }, enabled = !switchingPart,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(option.title) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BookJourneyDescription(journey: BookJourneyContext, key: ServiceBookKey) {
    val format = remember { DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru")) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (journey.isEveningTexts || journey.isPartialPublishedText) "В расписании: ${LocalDate.parse(journey.civilDate).format(format)}, ${journey.time}"
            else "По расписанию: ${LocalDate.parse(journey.civilDate).format(format)}, ${journey.time} - начало всей службы",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("book_journey_schedule"))
        Text(if (journey.isHoursLiturgyTexts || journey.isPartialPublishedText && key.worship == WorshipKind.LITURGY)
            "Тексты на ${LocalDate.parse(key.date).format(format)}"
            else "Тексты на ${LocalDate.parse(key.date).format(format)}. Вечерняя служба относится к следующему церковному дню",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("book_journey_date"))
        if (journey.isPartialPublishedText) {
            val available = when (key.worship) {
                WorshipKind.VESPERS -> "вечерня"
                WorshipKind.VIGIL -> "всенощное бдение"
                WorshipKind.LITURGY -> "литургия"
                else -> key.worship.title.lowercase()
            }
            Text("Доступный текст: $available",
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("book_partial_available"))
            ServiceBookSelection.excludedScope(journey.title)?.let { note ->
                Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("book_partial_scope"))
            }
        }
        if (journey.isEveningTexts) Text("Это базовые тексты. Расписание не уточняет порядок службы; песнопения и дополнительные части в храме могут отличаться",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("book_evening_texts_note"))
        if (journey.isHoursLiturgyTexts) Text(ServiceBookSelection.hoursLiturgyScope(journey.title),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("book_hours_liturgy_note"))
    }
}

@Composable
internal fun BookJourneyParts(journey: BookJourneyContext, activeKey: ServiceBookKey,
    onChoose: (ServiceBookKey) -> Unit, tag: String, switching: Boolean) {
    val fontScale = LocalDensity.current.fontScale
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (journey.isEveningTexts) "Доступные тексты · выбрана ${if (activeKey.worship == WorshipKind.MATINS) "утреня" else "вечерня"}"
            else "${activeKey.worship.title} · ${journey.parts.indexOf(activeKey) + 1} из ${journey.parts.size}",
            style = MaterialTheme.typography.labelLarge)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val button: @Composable (ServiceBookKey, Modifier) -> Unit = { part, modifier ->
                val current = part == activeKey
                GuideTab(active = current, onSelect = { onChoose(part) }, enabled = !switching,
                    modifier = modifier
                        .testTag((when (tag) {
                            "book_journey_parts" -> "book_part_"
                            "book_failed_parts" -> "book_failed_part_"
                            else -> "book_intro_part_"
                        }) + part.worship.name.lowercase())) {
                    Text(part.worship.title, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                }
            }
            if (journey.parts.size > 2 || fontScale >= 1.5f || maxWidth < 280.dp) {
                Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    journey.parts.forEach { button(it, Modifier.fillMaxWidth()) }
                }
            } else Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                journey.parts.forEach { button(it, Modifier.weight(1f)) }
            }
        }
    }
}

internal fun bookPartAction(kind: WorshipKind): String = when (kind) {
    WorshipKind.LITURGY -> "Открыть литургию"
    WorshipKind.HOUR3 -> "Открыть третий час"
    WorshipKind.HOUR6 -> "Открыть шестой час"
    WorshipKind.MATINS -> "Открыть утреню"
    WorshipKind.VESPERS -> "Открыть вечерню"
    else -> "Открыть: ${kind.title}"
}

/** Keep the same reading viewport while one- and two-line section names alternate.
 * In a very short window the chapter number corresponds to the order sheet. */
@Composable
private fun BookChapterButton(title: String, chapterNumber: Int, subtitle: String?, short: Boolean, dense: Boolean,
    modifier: Modifier, onClick: () -> Unit) {
    val titleStyle = if (dense) MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp)
        else MaterialTheme.typography.titleSmall
    val captionStyle = MaterialTheme.typography.labelSmall
    val density = LocalDensity.current
    val minimum = with(density) {
        if (short) 48.dp else titleStyle.lineHeight.toDp() * 2 +
            (if (subtitle != null) captionStyle.lineHeight.toDp() else 0.dp) + (if (dense) 4.dp else 10.dp)
    }
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = minimum).testTag("book_order"),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = if (short || dense) 4.dp else 8.dp, vertical = if (dense) 2.dp else 4.dp)) {
        if (short) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val measurer = rememberTextMeasurer()
                val labelWidth = measurer.measure(AnnotatedString(title), style = titleStyle,
                    softWrap = false, maxLines = 1).size.width
                // Include the icon, gap and an extra pixel at each edge for the
                // rounded glyph advance. Give Text the full remaining constrained
                // width instead of its unconstrained no-wrap intrinsic width.
                val fits = labelWidth + with(density) { 16.dp.roundToPx() + 4.dp.roundToPx() } + 2 <= constraints.maxWidth
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (fits) {
                        Text(title, style = titleStyle, maxLines = 1, textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).testTag("book_chapter"))
                        Icon(Icons.Default.ExpandMore, "Порядок службы", Modifier.size(16.dp))
                    } else {
                        Icon(Icons.AutoMirrored.Filled.List, "Порядок службы. Раздел $chapterNumber. $title",
                            Modifier.size(20.dp))
                        Text(chapterNumber.toString(), style = MaterialTheme.typography.labelLarge,
                            maxLines = 1, textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).testTag("book_chapter"))
                    }
                }
            }
        } else {
            Column(Modifier.weight(1f)) {
                // Use the entire space left by the chevron. Shrinking to a rounded
                // intrinsic width can report overflow even when two lines fit.
                Text(title, style = titleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().testTag("book_chapter"))
                if (subtitle != null) Text(subtitle, style = captionStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.ExpandMore, "Порядок службы")
        }
    }
}

@Composable
internal fun BookModePicker(mode: BookReadingMode, onSelect: (BookReadingMode) -> Unit, onOpen: () -> Unit,
    compact: Boolean = false, iconOnly: Boolean = false, meaningEnabled: Boolean = true,
    meaningTarget: Modifier = Modifier, meaningIconOnly: Boolean = iconOnly, modifier: Modifier = Modifier,
    dense: Boolean = false) {
    var expanded by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    // Measure the actual font, including the user's scale, before allocating touch targets.
    val languages = listOf(BookReadingMode.ORIGINAL, BookReadingMode.RUSSIAN)
    val minimumWidths = BookReadingMode.entries.map { value ->
        val measured = measurer.measure(AnnotatedString(value.title), style = style, softWrap = false, maxLines = 1)
        with(density) { measured.size.width.toDp() + 18.dp }.coerceAtLeast(48.dp)
    }
    val embedded = meaningIconOnly && !iconOnly
    BoxWithConstraints(if (iconOnly || embedded) modifier else modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val needsMenu = compact || minimumWidths.fold(24.dp) { total, width -> total + width } > maxWidth
        if (needsMenu) {
            val horizontalPadding = 8.dp
            val iconGap = 8.dp
            val iconSize = 24.dp
            val labelWidthPx = measurer.measure(AnnotatedString(mode.title), style = style,
                softWrap = false, maxLines = 1).size.width
            val meaningLabelWidthPx = measurer.measure(AnnotatedString(BookReadingMode.MEANING.title), style = style,
                softWrap = false, maxLines = 1).size.width
            // Fix the right-hand allocation before giving the remaining pixels to the language.
            // width() also prevents Material's implicit minimum from exceeding this budget.
            val meaningWidthPx = with(density) {
                if (meaningIconOnly) 48.dp.roundToPx()
                else maxOf(48.dp.roundToPx(), ButtonDefaults.MinWidth.roundToPx(),
                    meaningLabelWidthPx + 2 * horizontalPadding.roundToPx())
            }
            val meaningWidth = with(density) { meaningWidthPx.toDp() }
            val languageWidthPx = constraints.maxWidth - with(density) { 12.dp.roundToPx() } - meaningWidthPx
            val showChevron = with(density) {
                labelWidthPx + 2 * horizontalPadding.roundToPx() + iconGap.roundToPx() + iconSize.roundToPx() <= languageWidthPx
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (iconOnly) IconButton(onClick = { onOpen(); expanded = true }, modifier = Modifier.size(48.dp).testTag("book_mode_menu")) {
                    Icon(Icons.Default.Translate, "Язык текста: ${mode.title}")
                } else OutlinedButton(onClick = { onOpen(); expanded = true },
                    contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = if (dense) 4.dp else 12.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("book_mode_menu")
                        .semantics { contentDescription = "Язык текста: ${mode.title}" }) {
                    Text(mode.title, style = style, modifier = Modifier.testTag("book_mode_menu_label"))
                    if (showChevron) {
                        Spacer(Modifier.width(iconGap)); Icon(Icons.Default.ExpandMore, null, modifier = Modifier.size(iconSize))
                    }
                }
                val meaningModifier = Modifier.testTag("book_mode_meaning")
                    .then(meaningTarget)
                if (meaningIconOnly) IconButton(onClick = { onSelect(BookReadingMode.MEANING) }, enabled = meaningEnabled,
                    modifier = meaningModifier.size(48.dp)) { Icon(Icons.Default.Info, "Смысл этого места") }
                else OutlinedButton(onClick = { onSelect(BookReadingMode.MEANING) }, enabled = meaningEnabled,
                    contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 12.dp),
                    modifier = meaningModifier.width(meaningWidth).heightIn(min = 48.dp)) { Text("Смысл", style = style) }
            }
            DropdownMenu(expanded, { expanded = false }) {
                languages.forEach { value -> DropdownMenuItem(
                    text = { Text(value.title, modifier = Modifier.testTag("book_mode_menu_label_${value.name.lowercase()}")) },
                    trailingIcon = if (mode == value) ({ Icon(Icons.Default.Check, null) }) else null,
                    modifier = Modifier.testTag("book_mode_${value.name.lowercase()}").semantics { selected = mode == value },
                    onClick = { expanded = false; onSelect(value) }) }
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val languageSpace = minimumWidths[0] + minimumWidths[1] + 12.dp
            Row(Modifier.weight(languageSpace.value).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                languages.forEachIndexed { index, value ->
                    GuideTab(active = mode == value, onSelect = { onSelect(value) },
                        modifier = Modifier.weight(minimumWidths[index].value)
                            .testTag("book_mode_${value.name.lowercase()}")) {
                        Text(value.title, style = style, maxLines = 1, softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)
                                .testTag("book_mode_label_${value.name.lowercase()}"))
                    }
                }
            }
            OutlinedButton(onClick = { onSelect(BookReadingMode.MEANING) }, enabled = meaningEnabled,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                modifier = Modifier.weight(minimumWidths.last().value).heightIn(min = 48.dp)
                    .testTag("book_mode_meaning")
                    .then(meaningTarget)) {
                Text("Смысл", style = style, maxLines = 1, softWrap = false, modifier = Modifier.testTag("book_mode_label_meaning"))
            }
        }
    }
}

@Composable
private fun BookTextBlock(book: ServiceBook, block: BookBlock, mode: BookReadingMode, textSize: Int,
    dismissal: BookFirstHourDismissalScope,
    searchHit: BookSearchHit? = null, searchRevision: Int = 0, onSearchLine: (BookSearchLine) -> Unit = {},
    markedWords: IntRange? = null,
    onChooseDedication: (() -> Unit)? = null, dedicationBusy: Boolean = false,
    onRussianGeometry: ((BookRussianTextGeometry) -> Unit)? = null, russianGeometryOwner: Any? = null) {
    var textLayout by remember(block.id, mode) { mutableStateOf<TextLayoutResult?>(null) }
    var textTop by remember(block.id, mode) { mutableStateOf<Float?>(null) }
    var textBounds by remember(block.id, mode) { mutableStateOf<Rect?>(null) }
    val currentGeometryReceiver by rememberUpdatedState(onRussianGeometry)
    // A new reader lifetime can reuse the measured Compose text node. Re-emit
    // that unchanged geometry to its new owner instead of waiting for relayout.
    LaunchedEffect(textLayout, textBounds, onRussianGeometry != null, russianGeometryOwner) {
        val layout = textLayout
        val bounds = textBounds
        if (layout != null && bounds != null) currentGeometryReceiver?.invoke(BookRussianTextGeometry(block.id, bounds, layout))
    }
    LaunchedEffect(searchHit, textLayout, textTop, searchRevision) {
        val hit = searchHit
        val layout = textLayout
        val top = textTop
        if (hit != null && layout != null && top != null && hit.matchStart in layout.layoutInput.text.text.indices) {
            val line = layout.getLineForOffset(hit.matchStart)
            onSearchLine(BookSearchLine(hit, (top + layout.getLineTop(line)).roundToInt()))
        }
    }
    val rubric = block.kind == BookBlockKind.RUBRIC || block.kind == BookBlockKind.LOCAL_VARIATION
    val localVariation = block.kind == BookBlockKind.LOCAL_VARIATION
    val effectiveRussian = BookBlockPresentation.effectiveRussian(book, block, dismissal)
    val legacyPrayer = BookBlockPresentation.isLegacyPrayer(book, block, dismissal)
    val container = Modifier.fillMaxWidth().testTag("book_block_${block.id}").let {
        if (localVariation) it.background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large).padding(16.dp) else it
    }
    Column(container, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (localVariation) Text("Местное песнопение", style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface)
        if (block.speaker != null) Text(block.speaker, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.tertiary)
        if (mode == BookReadingMode.RUSSIAN && effectiveRussian == null && (!rubric || legacyPrayer))
            Text("Этот фрагмент пока в оригинале", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("book_missing_russian_${block.id}"))
        if (mode == BookReadingMode.RUSSIAN && effectiveRussian != null && block.translationSource == BookTranslationIndex.FEORIA_TRANSLATION_SOURCE && !rubric)
            Text("Перевод Феории", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("book_feoria_translation_${block.id}"))
        val text = if (mode == BookReadingMode.RUSSIAN) effectiveRussian ?: block.original else block.original
        // A colour span preserves the edition, source offsets and measured line breaks.
        val marker = MaterialTheme.colorScheme.secondary
        val markedInk = MaterialTheme.colorScheme.onSecondary
        val passage = remember(text, markedWords, marker, markedInk) {
            if (markedWords == null || markedWords.isEmpty() || markedWords.first < 0 || markedWords.last >= text.length)
                AnnotatedString(text)
            else buildAnnotatedString {
                append(text)
                addStyle(SpanStyle(color = markedInk, background = marker), markedWords.first, markedWords.last + 1)
            }
        }
        Text(passage, style = if (rubric) MaterialTheme.typography.bodyMedium.copy(
            fontSize = (15 + textSize * 2).sp, lineHeight = (22 + textSize * 3).sp) else
            MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif, fontSize = (21 + textSize * 2).sp,
                lineHeight = (32 + textSize * 3).sp, letterSpacing = 0.sp),
            color = if (rubric) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("book_text_${block.id}").onGloballyPositioned { coordinates ->
                textTop = coordinates.positionInParent().y
                if (onRussianGeometry != null) {
                    val point = coordinates.positionInRoot()
                    val bounds = Rect(point.x, point.y, point.x + coordinates.size.width, point.y + coordinates.size.height)
                    if (textBounds != bounds) textBounds = bounds
                }
            },
            onTextLayout = { textLayout = it })
        if (localVariation) Text("Прокрутка останавливается здесь. После пения нажмите \"Дальше\"",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("book_local_gap_${block.id}"))
        if (onChooseDedication != null) OutlinedButton(onClick = onChooseDedication, enabled = !dedicationBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_dedication_entry")) {
            Text(if (localVariation) "Подобрать текст" else "Выбрать песнопения")
        }
    }
}

@Composable
private fun BookReaderSettingsButton(updateAvailable: Boolean, onClick: () -> Unit) {
    // The decorative badge stays inside the same target; availability cannot move the toolbar.
    Box(Modifier.size(48.dp)) {
        IconButton(onClick = onClick, modifier = Modifier.fillMaxSize().testTag("book_reader_settings")
            .semantics { if (updateAvailable) stateDescription = "Доступен обновленный текст" }) {
            Icon(Icons.Default.TextFields, "Настроить чтение")
        }
        if (updateAvailable) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(10.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            .testTag("book_update_available"))
    }
}

@Composable
private fun BookUpdateOffer(available: Boolean, warning: String?, reserveRussianContext: Boolean = false,
    russianContextCurrent: Boolean = false, onAccept: () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("book_update_offer"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Обновленный текст", style = MaterialTheme.typography.titleMedium)
        if (reserveRussianContext) Text("В обновленной редакции есть перевод выбранного фрагмента",
            style = MaterialTheme.typography.bodyMedium,
            modifier = if (russianContextCurrent) Modifier.testTag("book_update_russian_context") else
                Modifier.alpha(0f).clearAndSetSemantics { })
        // The frozen line retains its measured space after withdrawal, without
        // keeping a visible or accessible claim about the previous candidate.
        // A withdrawn offer keeps its space for this open panel but cannot retain an old action.
        Button(onClick = onAccept, enabled = available,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .testTag(if (available) "book_accept_update" else "book_update_unavailable")
                .semantics { if (!available) stateDescription = "Обновление недоступно" }) {
            Text("Открыть обновленный текст", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        warning?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("book_update_warning").semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

@Composable
private fun BookOrderReturn(fromPause: Boolean, enabled: Boolean, onReturn: (Boolean) -> Unit) {
    TextButton(onClick = { onReturn(fromPause) }, enabled = enabled, modifier = Modifier.fillMaxWidth()
        .heightIn(min = 48.dp).testTag(if (fromPause) "book_order_pause_return" else "book_order_return"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        Icon(if (fromPause) Icons.Default.Pause else Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(if (fromPause) "К месту паузы" else "К прежнему месту", Modifier.weight(1f))
    }
}

@Composable
private fun BookReaderAction(label: String, icon: ImageVector, description: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, emphasized: Boolean = false, iconsOnly: Boolean = false) {
    // Keep full spoken names and large touch targets when space calls for icons.
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = if (iconsOnly) 48.dp else 60.dp),
        shape = MaterialTheme.shapes.large, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (emphasized) MaterialTheme.colorScheme.primary else Color.Transparent,
            contentColor = if (emphasized) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val labelStyle = MaterialTheme.typography.labelLarge
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = with(density) { maxWidth.roundToPx() }
            val shorter = when (label) {
                "Прокрутка" -> "Листать"
                "Микрофон" -> "Голос"
                else -> label
            }
            // Keep normal-size labels on narrow screens without breaking a word
            // or reducing the user's text size. Only an unfit individual action
            // falls back to its fully named icon.
            val fittingLabel = if (iconsOnly) null else listOf(label, shorter).distinct().firstOrNull {
                measurer.measure(AnnotatedString(it), labelStyle, softWrap = false, maxLines = 1).size.width <= width
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, description, Modifier.size(24.dp))
                if (fittingLabel != null) Text(fittingLabel, modifier = Modifier.fillMaxWidth(), maxLines = 1, softWrap = false,
                    textAlign = TextAlign.Center, style = labelStyle)
            }
        }
    }
}

private val BookSearchFocusGrantSaver = Saver<BookSearchFocusGrant, Boolean>(
    save = { false }, restore = { BookSearchFocusGrant.restored() })
// Restoring the same microphone opening is never another authorization to record.
private val BookSearchInitialListenSaver = Saver<Boolean, Boolean>(save = { true }, restore = { true })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookSearchSheet(book: ServiceBook, startMicrophone: Boolean, preferredMode: BookReadingMode,
    onSelect: (BookSearchHit) -> Unit,
    speechFactory: SpeechGuideFactory = { context, changed -> SpeechGuide(context, changed) },
    hasMicrophonePermission: (() -> Boolean)? = null,
    speechQuerySelector: (suspend (ServiceBook, List<String>) -> String)? = null,
    otherPart: WorshipKind? = null, onOpenOtherPart: () -> Unit = {},
    corpusLoader: (suspend () -> BookSearchCorpus)? = null,
    onSelectLocated: (BookLocatedSearchHit) -> Unit = { onSelect(it.hit) },
    selectionError: String? = null, selecting: Boolean = false, dismissal: BookFirstHourDismissalScope? = null,
    onDismiss: (() -> Unit)? = null) {
    var query by rememberSaveable { mutableStateOf("") }
    var microphoneRequested by rememberSaveable { mutableStateOf(startMicrophone) }
    // Saving never serializes an unspent right or a live request. A restored opening is always spent.
    val focusGrant = rememberSaveable(saver = BookSearchFocusGrantSaver) { BookSearchFocusGrant.opening(!startMicrophone) }
    val opening = remember { Any() }
    val searchView = LocalView.current
    val searchLifecycle = LocalLifecycleOwner.current.lifecycle
    val autofocus = remember(opening, book.key, book.contentHash, searchView, searchLifecycle) {
        BookSearchFocusAttempt(opening, book.key, book.contentHash, searchView, searchLifecycle)
    }
    val currentAutofocus by rememberUpdatedState(autofocus)
    val queryFocus = remember(autofocus) { FocusRequester() }
    var queryPlaced by remember(autofocus) { mutableStateOf(false) }
    fun revokeAutofocus() { focusGrant.take(); autofocus.revoke() }
    var speechState by remember { mutableStateOf(SpeechGuideState()) }
    var permissionMessage by remember { mutableStateOf<String?>(null) }
    var pendingPermission by remember { mutableStateOf<Long?>(null) }
    var mounted by remember { mutableStateOf(true) }
    var initialRequestMade by rememberSaveable(stateSaver = BookSearchInitialListenSaver) { mutableStateOf(false) }
    var resolvingSpeech by remember { mutableStateOf(false) }
    var searchResult by remember { mutableStateOf<BookSearchResult?>(null) }
    var corpus by remember(book.key, book.contentHash) { mutableStateOf(BookSearchCorpus(listOf(book), otherPart)) }
    var warningsExpanded by remember(corpus.warnings) { mutableStateOf(false) }
    val resultScopes = remember(corpus.books.map { it.key to it.contentHash }) {
        corpus.books.associate { it.key to BookVisibilityScope.of(it) }
    }
    val dismissalScopes = remember(corpus.books, dismissal) {
        corpus.books.associate { candidate -> (candidate.key to candidate.contentHash) to
            (dismissal?.takeIf { candidate.key == book.key && candidate.contentHash == book.contentHash }
                ?: BookFirstHourDismissalScope.of(candidate)) }
    }
    val resultDisplays = remember(corpus.books) {
        corpus.books.associate { (it.key to it.contentHash) to BookMatinsOpeningDisplay.of(it) }
    }
    var corpusLoading by remember { mutableStateOf(corpusLoader != null) }
    var manualRevision by remember { mutableLongStateOf(0L) }
    var voiceRevision by remember { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    val resolver = remember(scope) { BookSpeechQueryResolver(scope, speechQuerySelector) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun changeQuery(value: String) {
        revokeAutofocus()
        resolver.cancel()
        resolvingSpeech = false
        manualRevision++
        voiceRevision = null
        query = value.take(300)
    }
    val currentCorpus by rememberUpdatedState(corpus)
    val currentLoader by rememberUpdatedState(corpusLoader)
    LaunchedEffect(book.key, book.contentHash) {
        val loader = currentLoader ?: return@LaunchedEffect
        corpusLoading = true
        try {
            val loaded = loader()
            currentCoroutineContext().ensureActive()
            // An opening owns its current edition even if an external loader returns stale data.
            corpus = if (loaded.books.firstOrNull() == book && loaded.books.map { it.key }.distinct().size == loaded.books.size) loaded
                else BookSearchCorpus(listOf(book), otherPart, "Не удалось проверить другую часть. Поиск выполнен только в открытой книге")
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { corpus = BookSearchCorpus(listOf(book), otherPart, "Не удалось проверить другую часть. Поиск выполнен только в открытой книге") }
        finally { corpusLoading = false }
    }
    fun resolveSpeech(state: SpeechGuideState) {
        val sources = currentCorpus.books
        val revision = manualRevision
        voiceRevision = revision
        resolvingSpeech = true
        resolver.resolve(sources, state.alternatives.ifEmpty { listOf(state.transcript) }) { chosen ->
            if (mounted && speechState === state && manualRevision == revision && voiceRevision == revision &&
                currentCorpus.books.map { it.key to it.contentHash } == sources.map { it.key to it.contentHash }) {
                query = chosen
                resolvingSpeech = false
            }
        }
    }
    val guide = remember(context) { speechFactory(context) { state ->
        resolver.cancel()
        resolvingSpeech = false
        speechState = state
        if (state.status == SpeechStatus.RESULT && state.transcript.isNotBlank()) {
            // Show the engine's words immediately. Refining alternatives must never block input.
            query = state.transcript
            resolveSpeech(state)
        }
    } }
    LaunchedEffect(corpus.books) {
        val state = speechState
        // A late neighbouring book may refine only the still-owned voice request.
        if (state.status == SpeechStatus.RESULT && voiceRevision == manualRevision && state.transcript.isNotBlank())
            resolveSpeech(state)
    }
    val request = remember(guide, lifecycle) { ListeningRequestOwner(
        isCurrent = { mounted }, isForeground = { lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) },
        start = { guide.start(skipSupportCheck = it) }, cancel = { pendingPermission = null; guide.stop() },
        denied = { permissionMessage = "Микрофон не разрешен. Можно найти место по словам" }) }
    pendingPermission?.let { token -> key(token) {
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (pendingPermission == token) pendingPermission = null
            request.permissionResult(token, granted)
        }
        LaunchedEffect(token) {
            if (pendingPermission != token || !mounted) return@LaunchedEffect
            try { permission.launch(Manifest.permission.RECORD_AUDIO) }
            catch (_: RuntimeException) {
                request.stop()
                permissionMessage = "Не удалось запросить микрофон. Можно найти место по словам"
            }
        }
    } }
    fun chooseMicrophone() {
        // A presentation choice never grants a new listening request or autofocus right.
        revokeAutofocus()
        microphoneRequested = true
    }
    fun listen(unchecked: Boolean = false) {
        chooseMicrophone()
        focus.clearFocus()
        keyboard?.hide()
        permissionMessage = null
        val permitted = hasMicrophonePermission?.invoke()
            ?: (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        pendingPermission = request.request(permitted, unchecked)
    }
    fun initialListen() {
        if (startMicrophone && !initialRequestMade && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            initialRequestMade = true
            listen()
        }
    }
    LaunchedEffect(guide) { speechState = guide.initialState; initialListen() }
    DisposableEffect(guide, lifecycle, request, searchView) {
        val tree = searchView.viewTreeObserver
        val focusObserver = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            // A permission request belongs to Android until its result arrives. An already
            // running recognizer, however, must not listen under another window.
            if (!focused && pendingPermission == null && speechState.isActive) request.stop()
        }
        if (tree.isAlive) tree.addOnWindowFocusChangeListener(focusObserver)
        val observer = LifecycleEventObserver { _, event -> when (event) {
            Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> request.stop()
            Lifecycle.Event.ON_PAUSE -> request.foregroundChanged()
            Lifecycle.Event.ON_RESUME -> { guide.refreshAvailability(); request.foregroundChanged(); initialListen() }
            else -> Unit
        } }
        lifecycle.addObserver(observer)
        onDispose {
            if (tree.isAlive) tree.removeOnWindowFocusChangeListener(focusObserver)
            mounted = false
            resolver.cancel()
            lifecycle.removeObserver(observer)
            request.dispose()
            guide.destroy()
        }
    }
    DisposableEffect(book.key, book.contentHash, resolver) { onDispose { resolver.cancel(); resolvingSpeech = false } }
    DisposableEffect(autofocus, searchLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY)
                revokeAutofocus()
        }
        searchLifecycle.addObserver(observer)
        onDispose { revokeAutofocus(); searchLifecycle.removeObserver(observer) }
    }
    // The function reads the current state delegates, including synchronous changes before recomposition.
    val focusAllowed by rememberUpdatedState<(BookSearchFocusAttempt, Boolean) -> Boolean>({ candidate, needsWindow ->
        mounted && currentAutofocus === candidate &&
            candidate.matches(opening, book.key, book.contentHash, searchView, searchLifecycle) &&
            candidate.valid && queryPlaced && searchView.isAttachedToWindow &&
            (!needsWindow || searchView.hasWindowFocus()) &&
            searchLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            !microphoneRequested && pendingPermission == null && !speechState.isActive && !resolvingSpeech
    })
    LaunchedEffect(autofocus) {
        // Spend before the first suspension, including waiting for the first field layout.
        if (!focusGrant.take()) return@LaunchedEffect
        val job = requireNotNull(currentCoroutineContext()[Job])
        autofocus.bind(job)
        try {
            snapshotFlow { queryPlaced }.first { it }
            currentCoroutineContext().ensureActive()
            if (!focusAllowed(autofocus, false)) return@LaunchedEffect
            if (!searchView.awaitReaderWindowFocus()) return@LaunchedEffect
            currentCoroutineContext().ensureActive()
            if (!focusAllowed(autofocus, true)) return@LaunchedEffect
            withFrameNanos { }
            currentCoroutineContext().ensureActive()
            if (!focusAllowed(autofocus, true) || !autofocus.claim()) return@LaunchedEffect
            queryFocus.requestFocus()
            // requestFocus may invoke synchronous callbacks; they can revoke this same request.
            if (focusAllowed(autofocus, true)) keyboard?.show()
        } finally { autofocus.unbind(job) }
    }
    val searchAllowed = !speechState.isActive && pendingPermission == null && !resolvingSpeech && query.trim().length >= 2
    val requestedQuery = query
    val corpusIdentity = corpus.books.map { it.key to it.contentHash }
    LaunchedEffect(book.key, book.contentHash, corpusIdentity, requestedQuery, preferredMode, searchAllowed) {
        if (!searchAllowed) return@LaunchedEffect
        // Avoid competing full-book scans while a person is still typing.
        delay(100)
        val found = withContext(Dispatchers.Default) {
            val searchContext = currentCoroutineContext()
            BookCorpusSearch.find(corpus.books, requestedQuery, preferredMode, dismissalScopes) { searchContext.ensureActive() }
        }
        currentCoroutineContext().ensureActive()
        searchResult = BookSearchResult(book.key, book.contentHash, requestedQuery, preferredMode, corpusIdentity, found)
    }
    val currentResult = searchResult?.takeIf { it.bookKey == book.key && it.bookHash == book.contentHash && it.query == query && it.mode == preferredMode }
    val searching = resolvingSpeech || (searchAllowed && currentResult?.corpus != corpusIdentity)
    val hits = if (searchAllowed) currentResult?.hits.orEmpty() else emptyList()
    val fullSpeechPanel = microphoneRequested || pendingPermission != null || permissionMessage != null ||
        speechState.isActive || speechState.status == SpeechStatus.ERROR
    // Keep suggestions scoped to the open edition. A late cross-book result cannot change
    // the destination of a row while the reader is reaching for it.
    val showShortcuts = query.isBlank() && !fullSpeechPanel && !searching
    val offerSights = !fullSpeechPanel && !searching && hits.isEmpty()
    var showingSights by rememberSaveable(book.key.canonical(), book.contentHash) { mutableStateOf(false) }
    var shortcuts by remember(book.key, book.contentHash) { mutableStateOf<List<BookWordShortcut>?>(null) }
    LaunchedEffect(book.key, book.contentHash, offerSights, showingSights) {
        if ((offerSights || showingSights) && shortcuts == null) {
            shortcuts = withContext(Dispatchers.Default) { bookWordShortcuts(book) }
        }
    }
    val sights = remember(shortcuts) { bookSights(shortcuts.orEmpty()) }
    fun microphoneAction() {
        chooseMicrophone()
        if (speechState.status == SpeechStatus.UNAVAILABLE) guide.refreshAvailability() else listen()
    }
    val searchList = rememberLazyListState()
    fun returnToInput() {
        revokeAutofocus()
        scope.launch {
            searchList.scrollToItem(0)
            withFrameNanos { }
            if (mounted && !microphoneRequested && !speechState.isActive && pendingPermission == null &&
                searchView.hasWindowFocus() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                searchList.layoutInfo.visibleItemsInfo.any { it.index == 0 } && queryPlaced) {
                queryFocus.requestFocus()
                keyboard?.show()
            }
        }
    }
    fun typeInstead() {
        request.stop()
        permissionMessage = null
        microphoneRequested = false
        returnToInput()
    }
    if (showingSights && sights.isNotEmpty()) {
        BookSightChoices(book.key.worship.title, sights, enabled = !selecting,
            onBack = { showingSights = false }, onSelect = onSelectLocated)
        return
    }
    // The field stays at index zero for focus restoration. Keep Close outside the
    // scrolling area so it never covers a result, including with the keyboard open.
    val pastInput by remember(searchList) { derivedStateOf { searchList.firstVisibleItemIndex > 0 } }
    // Typed matches carry their own language. Only label the verified opening phrases together.
    val originalWords = pastInput && showShortcuts && !shortcuts.isNullOrEmpty() &&
        shortcuts.orEmpty().all { it.location.hit.mode == BookReadingMode.ORIGINAL }
    Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = GuideMetrics.pageInset).focusable().testTag("book_search_header"), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val largeText = LocalDensity.current.fontScale >= 1.5f
            val title = when {
                originalWords && largeText -> "Оригинал"
                originalWords -> "Слова в оригинале"
                largeText && onDismiss != null -> "Поиск"
                else -> "Найти место"
            }
            Text(title, Modifier.weight(1f).testTag("book_search_title").semantics { heading() },
                style = when {
                    originalWords -> MaterialTheme.typography.titleSmall
                    largeText -> MaterialTheme.typography.titleMedium
                    else -> MaterialTheme.typography.headlineSmall
                })
            if (!fullSpeechPanel) TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                tooltip = { PlainTooltip { Text("Микрофон") } }, state = rememberTooltipState()) {
                FilledTonalIconButton(onClick = { microphoneAction() },
                    modifier = Modifier.size(48.dp).testTag("book_search_microphone")) {
                    Icon(Icons.Default.Mic, if (speechState.status == SpeechStatus.UNAVAILABLE)
                        "Найти по микрофону. Распознавание недоступно" else "Найти по микрофону")
                }
            }
            if (onDismiss != null) IconButton(onClick = onDismiss,
                modifier = Modifier.size(48.dp).testTag("book_search_close")) {
                Icon(Icons.Default.Close, "Закрыть поиск")
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("book_search_sheet")
            .semantics {
                paneTitle = "Поиск в книге"
                stateDescription = if (searching) "Ищу в тексте службы" else "Поиск готов"
            }, contentPadding = PaddingValues(horizontal = GuideMetrics.pageInset, vertical = 12.dp),
            state = searchList, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                OutlinedTextField(query, { changeQuery(it) },
                    label = { Text("Слова из службы", modifier = Modifier.testTag("book_search_query_label")) },
                    trailingIcon = if (query.isNotEmpty() && !speechState.isActive && pendingPermission == null) ({
                        IconButton(onClick = { changeQuery(""); queryFocus.requestFocus(); keyboard?.show() },
                            modifier = Modifier.size(48.dp).testTag("book_search_clear")) {
                            Icon(Icons.Default.Close, "Очистить поиск")
                        }
                    }) else null,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { revokeAutofocus(); keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(queryFocus).onGloballyPositioned {
                        queryPlaced = it.isAttached && it.size.width > 0 && it.size.height > 0
                    }.testTag("book_search_query"), singleLine = true,
                    enabled = !speechState.isActive && pendingPermission == null)
                Spacer(Modifier.height(12.dp))
                Text((if (corpus.books.size == 1) "Текст: " else "Тексты: ") + corpus.books.joinToString(" · ") { it.key.worship.title },
                    modifier = Modifier.testTag("book_search_scope"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (offerSights && sights.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(onClick = {
                        revokeAutofocus()
                        focus.clearFocus()
                        keyboard?.hide()
                        showingSights = true
                    }, enabled = !selecting, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_find_sights")) {
                        Icon(Icons.Default.Explore, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("По тому, что вижу")
                    }
                }
            }
            if (fullSpeechPanel) item {
                BookSpeechPanel(speechState, pendingPermission != null, permissionMessage,
                    onListen = { microphoneAction() },
                    onFinish = guide::finishListening, onCancel = request::stop,
                    onTypeInstead = { typeInstead() },
                    onTryWithoutSupport = { listen(true) })
            }
            if (corpusLoading) item {
                Text("Проверяем тексты остальных частей. Совпадения в открытой книге уже доступны",
                    modifier = Modifier.testTag("book_search_corpus_loading"), style = MaterialTheme.typography.bodyMedium)
            }
            corpus.error?.let { message -> item {
                Text(message, modifier = Modifier.testTag("book_search_corpus_error"), color = MaterialTheme.colorScheme.error)
            } }
            if (corpus.warnings.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Есть тексты, требующие сверки", modifier = Modifier.weight(1f).testTag("book_search_corpus_review_summary"),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { warningsExpanded = !warningsExpanded },
                            modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).testTag("book_search_corpus_review_toggle")
                                .semantics { stateDescription = if (warningsExpanded) "Подробности открыты" else "Подробности скрыты" }) {
                            Text(if (warningsExpanded) "Свернуть" else "Подробнее",
                                modifier = Modifier.testTag("book_search_corpus_review_toggle_label"))
                        }
                    }
                }
                if (warningsExpanded) items(corpus.warnings) { message ->
                    Text(message, modifier = Modifier.testTag("book_search_corpus_warning"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            selectionError?.let { message -> item {
                Text(message, modifier = Modifier.testTag("book_search_selection_error"), color = MaterialTheme.colorScheme.error)
            } }
            if (!speechState.isActive && pendingPermission == null) {
                if (searching) item {
                    Text("Ищу в тексте службы", modifier = Modifier.testTag("book_search_progress"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!searching && query.trim().length >= 2 && hits.isEmpty()) item {
                    Text(if (corpusLoading || corpus.error != null || corpus.books.size == 1)
                        "Совпадений в открытой книге нет. Исправьте услышанные слова или попробуйте другую короткую фразу"
                        else if (corpus.books.size == 2) "Совпадений в обеих книгах нет. Исправьте услышанные слова или попробуйте другую короткую фразу"
                        else "Совпадений в выбранных текстах нет. Исправьте услышанные слова или попробуйте другую короткую фразу",
                        modifier = Modifier.testTag("book_search_empty").semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium)
                    if (otherPart != null && corpusLoader == null) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = onOpenOtherPart, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .testTag("book_search_other_part")) {
                            Text(if (otherPart == WorshipKind.MATINS) "Открыть утреню" else "Открыть вечерню")
                        }
                    }
                }
                if (showShortcuts) {
                    item {
                        if (shortcuts.isNullOrEmpty()) Text("Введите два-три слова, которые сейчас слышите. Можно без ударений.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        else Text("Узнаёте эти слова?", style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() }.testTag("book_shortcuts_title"))
                    }
                    items(shortcuts.orEmpty(), key = { "shortcut:${it.location.identity}" }) { shortcut ->
                        BookWordShortcutRow(shortcut, !selecting) {
                            revokeAutofocus()
                            keyboard?.hide()
                            onSelectLocated(shortcut.location)
                        }
                    }
                }
                if (!searching && query.trim().length == 1) item {
                    Text("Введите ещё одну букву для поиска.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("book_search_hint"))
                }
                if (!searching && hits.size > 1) item {
                    Text("Совпадений: ${hits.size}", modifier = Modifier.testTag("book_search_count")
                        .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(hits, key = { it.identity }) { located ->
                    val hit = located.hit
                    val tag = if (located.bookKey == book.key) "book_hit_${hit.blockId}" else "book_cross_hit_${located.identity}"
                    Surface(onClick = { onSelectLocated(located) }, enabled = !selecting, modifier = Modifier.fillMaxWidth().testTag(tag),
                        color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (corpus.books.size > 1) "${located.bookKey.worship.title} · ${hit.mode.title}" else hit.mode.title,
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(resultDisplays[located.bookKey to located.contentHash]?.title(located) ?: hit.chapterTitle,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.testTag("book_hit_title_${located.identity}"))
                            corpus.books.singleOrNull { it.key == located.bookKey }?.blocks?.singleOrNull { it.id == hit.blockId }?.let { block ->
                                val scope = resultScopes[located.bookKey]
                                if (scope?.isPrivate(block) == true) Text(
                                    if (scope.isQuiet(block.id)) "Тихая молитва священника" else "Алтарный текст",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("book_hit_private_${hit.blockId}"))
                            }
                            val excerpt = remember(hit.excerpt, requestedQuery) {
                                val match = BookSearchText.find(hit.excerpt.substringBefore("\nПеред этим:"), requestedQuery)
                                buildAnnotatedString {
                                    append(hit.excerpt)
                                    if (match != null) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), match.start, match.endExclusive)
                                }
                            }
                            Text(excerpt, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (!fullSpeechPanel && !searching && (hits.size > 1 || showShortcuts && shortcuts.orEmpty().size > 1)) item {
                    TextButton(onClick = ::returnToInput, enabled = !selecting, modifier = Modifier.fillMaxWidth()
                        .heightIn(min = GuideMetrics.target).testTag("book_search_return")) {
                        Icon(Icons.Default.ArrowUpward, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Вернуться к вводу слов")
                    }
                }
            }
        }
    }
}

@Composable
private fun BookSpeechPanel(state: SpeechGuideState, pendingPermission: Boolean, permissionMessage: String?,
    onListen: () -> Unit, onFinish: () -> Unit, onCancel: () -> Unit, onTypeInstead: () -> Unit,
    onTryWithoutSupport: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val title = when {
                pendingPermission -> "Нужно разрешение на микрофон"
                state.status == SpeechStatus.CHECKING -> "Проверяю распознавание"
                state.status == SpeechStatus.STARTING -> "Включаю микрофон"
                state.status == SpeechStatus.LISTENING -> "Слушаю службу"
                state.status == SpeechStatus.PROCESSING -> "Распознаю фразу"
                state.status == SpeechStatus.RESULT -> "Фраза распознана"
                state.status == SpeechStatus.ERROR -> "Не получилось распознать"
                state.status == SpeechStatus.UNAVAILABLE -> "Микрофон недоступен"
                else -> "Найти по микрофону"
            }
            Text(title, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("book_listening_status").semantics { liveRegion = LiveRegionMode.Polite })
            if (state.isCapturing || state.status == SpeechStatus.PROCESSING) {
                if (state.status == SpeechStatus.LISTENING) {
                    Text(if (state.heardSpeech || state.transcript.isNotBlank()) "Слышу фразу. Можно нажать \"Готово\"" else "Микрофон включен. Послушаем короткую фразу",
                        style = MaterialTheme.typography.bodyMedium)
                    state.audioLevel?.let { level ->
                        LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth().height(6.dp).testTag("book_microphone_level"))
                    }
                } else if (state.status == SpeechStatus.PROCESSING) {
                    Text("Микрофон выключен. Ждем результат от телефона", style = MaterialTheme.typography.bodyMedium)
                }
                if (state.transcript.isNotBlank()) {
                    Text("Предварительно", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(state.transcript, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("book_listening_partial"))
                }
            } else if (state.status == SpeechStatus.IDLE) {
                Text("Послушаем до 15 секунд. Затем вы выберете подходящий фрагмент", style = MaterialTheme.typography.bodyMedium)
            } else if (!pendingPermission) {
                Text(state.message, style = MaterialTheme.typography.bodyMedium)
            }
            if (!pendingPermission && !state.isActive && (permissionMessage != null ||
                    state.status == SpeechStatus.ERROR || state.status == SpeechStatus.UNAVAILABLE)) {
                Button(onClick = onTypeInstead, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .testTag("book_type_instead")) {
                    Icon(Icons.Default.Keyboard, null)
                    Spacer(Modifier.width(10.dp))
                    Text("Ввести слова")
                }
            }
            when {
                state.isCapturing -> {
                    Button(onClick = onFinish, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("book_listen")) {
                        Icon(Icons.Default.Check, null); Spacer(Modifier.width(12.dp)); Text("Готово")
                    }
                    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_listening_cancel")) { Text("Отменить запись") }
                }
                state.isActive || pendingPermission -> {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("book_listening_cancel")) { Text("Отмена") }
                }
                else -> {
                    OutlinedButton(onClick = onListen, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("book_listen")) {
                        Icon(Icons.Default.Mic, null); Spacer(Modifier.width(12.dp))
                        Text(when (state.status) {
                            SpeechStatus.IDLE -> "Послушать службу"
                            SpeechStatus.UNAVAILABLE -> "Проверить микрофон"
                            else -> "Послушать еще раз"
                        })
                    }
                }
            }
            permissionMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            if (state.canTryWithoutSupport) TextButton(onClick = onTryWithoutSupport,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Попробовать без проверки") }
        }
    }
}

@Composable
private fun BookClueOffer(target: BookClueTarget?, compact: Boolean, showOriginal: Boolean,
    enabled: Boolean, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val action = when {
        target == null -> "Найти по словам"
        showOriginal -> "${target.action} · оригинал"
        else -> target.action
    }
    val explanation = target?.explanation ?: "Введите несколько слов, которые сейчас слышите."
    Surface(Modifier.widthIn(max = GuideMetrics.readingWidth).fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onOpen, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                .testTag(if (target != null) "book_clue_open" else "book_clue_search").semantics {
                    if (compact) contentDescription = "$action. $explanation"
                }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(action, style = MaterialTheme.typography.labelLarge)
                    if (!compact) Text(explanation, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Icon(if (target != null) Icons.AutoMirrored.Filled.ArrowForward else Icons.Default.Search, null, Modifier.size(20.dp))
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).testTag("book_clue_dismiss")) {
                Icon(Icons.Default.Close, "Скрыть подсказку", tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}
