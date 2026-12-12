package ru.liturgyguide.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.*
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.book.*
import java.util.UUID
import kotlin.math.abs

/** Frames are controlled while playing, so a continuing frame loop cannot fake test idleness. */
@RunWith(AndroidJUnit4::class)
class BookReaderPlaybackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferenceName = "book-playback-${UUID.randomUUID()}"
    private val preferences = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
    private val store = BookReadingStore(preferences)
    private val mounted = mutableStateOf(true)
    private val parishId = "playback-test-parish"
    private val book = fixtureBook()
    // Non-observable inputs let the next composition open a different route without first
    // resetting the old composition's state. This exercises the Saver's own owner checks.
    private var activeBook = book
    private var activeParish = parishId
    private var bookSession = 0
    private var activeJourney: BookJourneyContext? = null

    @After fun clean() {
        // A failed assertion must not leave autoplay running when automatic time resumes.
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.runOnUiThread { mounted.value = false }
        compose.mainClock.advanceTimeBy(64)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        context.deleteSharedPreferences(preferenceName)
    }

    @Test fun playMovesTheTextAndARealManualDragStopsAllFurtherAutomaticMotion() {
        launch()
        val before = paragraphTop()
        compose.mainClock.autoAdvance = false
        play()
        advance(3_000)
        assertTrue("Play must move actual text on screen", paragraphTop() < before - 4.dp)

        // A real pointer drag, cancelled after movement to avoid adding fling inertia.
        compose.onNodeWithTag("book_content").performTouchInput {
            down(Offset(centerX, height * .7f))
            moveTo(Offset(centerX, height * .4f), delayMillis = 100)
            cancel(delayMillis = 1)
        }
        advance(700)
        assertPaused()
        val stoppedTop = paragraphTop()
        val stopped = saved()
        assertEquals("long-prayer", stopped.blockId)
        advance(3_000)
        assertPaused()
        assertTrue("Autoplay must not resume after manual scrolling", abs((paragraphTop() - stoppedTop).value) <= 1f)
        assertEquals(stopped.blockId, saved().blockId)
        assertEquals(stopped.fraction, saved().fraction, .001f)
    }

    @Test fun aPlainTapPausesAutoplayWithoutMovingTheReadingCursor() {
        launch()
        compose.mainClock.autoAdvance = false
        play()
        advance(2_000)
        val beforeTap = paragraphTop()
        compose.onNodeWithTag("book_content").performTouchInput {
            down(center)
            advanceEventTime(80)
            up()
        }
        advance(700)
        assertPaused()
        val stoppedTop = paragraphTop()
        val stopped = saved()
        assertEquals("long-prayer", stopped.blockId)
        assertTrue("A tap must not scroll or replace the visible line", abs((stoppedTop - beforeTap).value) <= 1f)

        advance(3_000)
        assertPaused()
        assertTrue("Text must stay still after the touch ends", abs((paragraphTop() - stoppedTop).value) <= 1f)
        assertEquals(stopped.blockId, saved().blockId)
        assertEquals(stopped.fraction, saved().fraction, .001f)
    }

    @Test fun adjustingTempoKeepsPlaybackRunningAndReturnRestoresThePausedLine() {
        launch()
        compose.mainClock.autoAdvance = false
        val button = compose.onNodeWithTag("book_play").getBoundsInRoot()
        play()
        advance(600)
        compose.onNodeWithTag("book_faster").assertHeightIsAtLeast(48.dp).performClick()
        advance(100)
        compose.onNodeWithTag("book_tempo").assertTextEquals("190 слов/мин")
        compose.onNodeWithTag("book_slower").performClick()
        advance(100)
        compose.onNodeWithTag("book_tempo").assertTextEquals("180 слов/мин")
        compose.onNodeWithTag("book_play").assertContentDescriptionEquals("Остановить прокрутку")
        assertEquals(button.bottom, compose.onNodeWithTag("book_play").getBoundsInRoot().bottom)
        captureReadingScreen("41-tempo")
        compose.onNodeWithTag("book_play").performClick()
        advance(700)
        assertCanReturnToPausedLine(saved(), paragraphTop())
    }

    @Test fun compactLargeTypeKeepsTheTempoAndPauseWithinReach() {
        launch(height = 480.dp, fontScale = 2f, dark = true, rate = 344)
        compose.mainClock.autoAdvance = false
        val pause = compose.onNodeWithTag("book_play").getBoundsInRoot()
        val readingTop = compose.onNodeWithTag("book_content").getBoundsInRoot().top
        val before = paragraphTop()
        play()
        advance(600)
        assertTempo(344)
        // The large-type toolbar stays in place. Reserve more than the old 141 dp
        // reading area while keeping the title and every control in view.
        assertEquals(readingTop, compose.onNodeWithTag("book_content").assertHeightIsAtLeast(175.dp)
            .getBoundsInRoot().top)
        compose.onNodeWithTag("book_chapter", useUnmergedTree = true).assertIsDisplayed()
            .assertTextEquals("Общая молитва")
        for (tag in listOf("book_order", "book_mode_menu", "book_mode_meaning", "book_reader_settings",
                "book_find", "book_microphone")) {
            compose.onNodeWithTag(tag).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
        assertEquals(pause, compose.onNodeWithTag("book_play").getBoundsInRoot())
        assertTrue(paragraphTop() < before - 4.dp)
        captureReadingScreen("60-compact-tempo")
        compose.onNodeWithTag("book_faster").performClick()
        advance(100)
        assertTempo(354)
        compose.onNodeWithTag("book_faster").performClick()
        advance(100)
        assertTempo(360)
        compose.onNodeWithTag("book_faster").assertIsNotEnabled()
        compose.onNodeWithTag("book_slower").performClick()
        advance(100)
        assertTempo(350)
        compose.onNodeWithTag("book_content").performTouchInput { click(center) }
        advance(700)
        assertPaused()
        assertEquals(350, saved().wordsPerMinute)
        assertEquals(readingTop, compose.onNodeWithTag("book_content").getBoundsInRoot().top)
        val stopped = paragraphTop()
        advance(1_000)
        assertEquals(stopped, paragraphTop())
    }

    @Test fun shortWindowKeepsMinimumTempoAndTheReadingVisible() {
        launch(height = 360.dp, fontScale = 2f, rate = 34, mode = BookReadingMode.RUSSIAN,
            clue = ReadingClue.CHERUBIC)
        // The narrowest header cannot fit the title. Give a visible chapter number
        // that is also in the order list, plus the full name for spoken navigation.
        compose.onNodeWithTag("book_order").assertIsDisplayed().assertHasClickAction()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .assertContentDescriptionEquals("Порядок службы. Раздел 3. Общая молитва")
        assertWholeChapterLabel("3")
        compose.onNodeWithTag("book_clue_open").assertIsDisplayed()
            .assertTextContains("К Херувимской песне · оригинал")
        assertEquals("long-prayer", saved().blockId)
        compose.mainClock.autoAdvance = false
        play()
        compose.onNodeWithTag("book_clue_open").assertDoesNotExist()
        assertTempo(34)
        compose.onNodeWithTag("book_content").assertHeightIsAtLeast(100.dp)
        val before = paragraphTop()
        advance(1_000)
        assertTrue(paragraphTop() < before)
        compose.onNodeWithTag("book_slower").performClick()
        advance(100)
        assertTempo(30)
        compose.onNodeWithTag("book_slower").assertIsNotEnabled()
        compose.onNodeWithTag("book_faster").performClick()
        advance(100)
        assertTempo(40)
        compose.onNodeWithTag("book_play").performClick()
        advance(700)
        assertPaused()
        assertEquals(40, saved().wordsPerMinute)
        assertEquals("long-prayer", saved().blockId)
        assertEquals(BookReadingMode.RUSSIAN, saved().mode)
        compose.onNodeWithTag("book_tempo").assertDoesNotExist()
        compose.onNodeWithTag("book_clue_open").assertIsDisplayed().assertIsEnabled().performClick()
        advance(850)
        assertPaused()
        assertEquals("cherubic-opening", saved().blockId)
        assertEquals(BookReadingMode.ORIGINAL, saved().mode)
    }

    @Test fun recreationKeepsThePausedLineAfterManualScrolling() {
        val restoration = launch(height = 480.dp)
        val (pause, top) = pauseAndScrollAway()
        restoration.emulateSavedInstanceStateRestore()
        settle()
        assertPaused()
        assertEquals("opening", saved().chapterId)
        compose.onNodeWithTag("book_order").performClick()
        settle()
        compose.onNodeWithTag("book_order_pause_return").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        settle()
        assertPaused()
        assertEquals(pause.blockId, saved().blockId)
        assertEquals(pause.fraction, saved().fraction, .001f)
        assertTrue(abs((top - paragraphTop()).value) <= 2f)
        advance(1_500)
        assertEquals(pause.fraction, saved().fraction, .001f)
        restoration.emulateSavedInstanceStateRestore()
        settle()
        compose.onNodeWithTag("book_content").performScrollToIndex(0)
        settle()
        assertNoPauseReturn()
    }

    @Test fun openingAnotherLiturgyUsingTheSameTextKeepsTheBookmarkButDropsThePause() = checkPauseIsolation {
        bookSession++
    }

    @Test fun recreationRejectsAPauseFromAnotherParish() = checkPauseIsolation {
        activeParish = "other-parish"
    }

    @Test fun recreationRejectsAPauseFromAnotherEditionWithTheSameBlocks() = checkPauseIsolation {
        val changed = book.copy(chapters = book.chapters.map { chapter ->
            if (chapter.id != "reading") chapter else chapter.copy(blocks = chapter.blocks.map {
                it.copy(original = it.original + " Аминь.")
            })
        })
        activeBook = changed.copy(contentHash = ServiceBookIntegrity.contentHash(changed))
        assertNotEquals(book.contentHash, activeBook.contentHash)
        assertTrue(store.save(saved().copy(contentHash = activeBook.contentHash)))
    }

    @Test fun recreationRejectsAPauseFromAnotherServiceWithTheSameBook() = checkPauseIsolation {
        activeJourney = requireNotNull(BookJourneyContext(parishId, book.key.date, "08:00", "Литургия. Панихида",
            listOf(book.key), schemaVersion = 2, partSet = BookPartSetKind.PARTIAL_PUBLISHED_TEXT)
            .validatedFor(book.key, parishId))
    }

    @Test fun changingLanguageClearsThePauseEvenAfterRecreation() {
        val restoration = launch(height = 480.dp)
        pauseAndScrollAway()
        selectMode(BookReadingMode.ORIGINAL, BookReadingMode.RUSSIAN)
        settle()
        restoration.emulateSavedInstanceStateRestore()
        settle()
        assertEquals(BookReadingMode.RUSSIAN, saved().mode)
        assertNoPauseReturn()
    }

    private fun pauseAndScrollAway(): Pair<BookReadingPosition, Dp> {
        compose.mainClock.autoAdvance = false
        play()
        advance(2_000)
        compose.onNodeWithTag("book_play").performClick()
        advance(700)
        assertPaused()
        val pause = saved()
        val top = paragraphTop()
        compose.onNodeWithTag("book_content").performScrollToIndex(0)
        advance(700)
        assertEquals("opening", saved().chapterId)
        compose.mainClock.autoAdvance = true
        return pause to top
    }

    private fun checkPauseIsolation(changeRoute: () -> Unit) {
        val restoration = launch(height = 480.dp)
        pauseAndScrollAway()
        compose.runOnIdle(changeRoute)
        restoration.emulateSavedInstanceStateRestore()
        settle()
        compose.onNodeWithTag("book_chapter", useUnmergedTree = true).assertTextEquals("Начало")
        val opening = requireNotNull(store.last(activeParish))
        assertEquals("opening", opening.chapterId)
        assertEquals(activeBook.contentHash, opening.contentHash)
        assertEquals(activeJourney, opening.journeyContext)
        assertNoPauseReturn()
    }

    private fun assertNoPauseReturn() {
        assertPaused()
        compose.onNodeWithTag("book_pause_return").assertDoesNotExist()
        compose.onNodeWithTag("book_order").performClick()
        settle()
        compose.onNodeWithTag("book_order_list").assertIsDisplayed()
        compose.onNodeWithTag("book_order_pause_return").assertDoesNotExist()
    }

    @Test fun shortWindowOffersBothReturnPointsAfterAJumpAndPause() {
        launch(height = 360.dp, mode = BookReadingMode.RUSSIAN, clue = ReadingClue.CHERUBIC)
        val prior = saved()
        compose.onNodeWithTag("book_clue_open").performClick()
        settle()
        assertEquals("cherubic-opening", saved().blockId)
        compose.mainClock.autoAdvance = false
        play()
        advance(500)
        compose.onNodeWithTag("book_play").performClick()
        advance(700)
        val pause = saved()
        compose.onNodeWithTag("book_content").performScrollToIndex(0)
        advance(700)
        assertNotEquals(pause.blockId, saved().blockId)
        assertPaused()
        // The modal has its own window. Let its first layout and slide finish after playback stops.
        compose.mainClock.autoAdvance = true
        assertWholeChapterLabel("Начало")
        compose.onNodeWithTag("book_order").performClick()
        settle()
        compose.onNodeWithTag("book_order_list").assertIsDisplayed()
        captureReadingScreen("64-reader-return")
        compose.onNodeWithTag("book_order_pause_return").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("book_order_return").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        advance(750)
        assertPaused()
        assertEquals(prior.blockId, saved().blockId)
        assertEquals(prior.mode, saved().mode)
        assertEquals(prior.fraction, saved().fraction, .001f)
    }

    private fun assertWholeChapterLabel(expected: String) {
        compose.onNodeWithTag("book_chapter", useUnmergedTree = true)
            .assertIsDisplayed().assertTextEquals(expected)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get ->
                val layouts = mutableListOf<TextLayoutResult>()
                assertTrue(get(layouts))
                val layout = layouts.single()
                assertEquals(1, layout.lineCount)
                assertFalse("Chapter label must fit: $expected, size=${layout.size}, " +
                    "paragraph=${layout.multiParagraph.width}×${layout.multiParagraph.height}, " +
                    "line=${layout.getLineRight(0)}×${layout.getLineBottom(0)}, limits=${layout.layoutInput.constraints}",
                    layout.hasVisualOverflow)
                assertFalse("The short window must not leave only an ellipsis", layout.isLineEllipsized(0))
                assertEquals(expected.length, layout.getLineEnd(0, visibleEnd = true))
            }
    }

    private fun assertTempo(rate: Int) {
        compose.onNodeWithTag("book_play").assertContentDescriptionEquals("Остановить прокрутку")
        compose.onNodeWithTag("book_content").assertIsDisplayed().assertHeightIsAtLeast(80.dp)
        for (tag in listOf("book_slower", "book_faster", "book_play")) {
            compose.onNodeWithTag(tag).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
        compose.onNodeWithTag("book_tempo").assertIsDisplayed().assertTextEquals("$rate слов/мин")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get ->
                val layouts = mutableListOf<TextLayoutResult>()
                assertTrue(get(layouts))
                val layout = layouts.single()
                assertFalse("Tempo $rate at ${layout.size}, ${layout.lineCount} lines, " +
                    "paragraph ${layout.multiParagraph.width} × ${layout.multiParagraph.height}", layout.hasVisualOverflow)
            }
    }

    private fun assertCanReturnToPausedLine(paused: BookReadingPosition, top: Dp) {
        compose.onNodeWithTag("book_pause_return").assertDoesNotExist()
        compose.onNodeWithTag("book_content").performScrollToIndex(0)
        advance(700)
        assertNotEquals(paused.blockId, saved().blockId)
        if (compose.onAllNodesWithTag("book_pause_return").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithTag("book_pause_return").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        } else {
            compose.onNodeWithTag("book_order").performClick()
            advance(700)
            compose.onNodeWithTag("book_order_pause_return").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        }
        advance(750)
        assertPaused()
        assertEquals(paused.blockId, saved().blockId)
        assertEquals(paused.fraction, saved().fraction, .001f)
        assertTrue(abs((top - paragraphTop()).value) <= 2f)
        compose.onNodeWithTag("book_pause_return").assertDoesNotExist()
        advance(1500)
        assertEquals(paused.fraction, saved().fraction, .001f)
    }

    @Test fun leavingResumedStateSavesTheCurrentPlaceAndReturningDoesNotRestartPlay() {
        launch(dark = true)
        compose.mainClock.autoAdvance = false
        play()
        advance(2_000)
        val beforePause = paragraphTop()

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        val paused = saved() // The lifecycle observer must save immediately, without debounce.
        assertEquals("long-prayer", paused.blockId)
        assertTrue("The saved place must include progress made while playing", paused.fraction > .2f)
        // Do not ask the Compose harness to wait for an active UI while it is paused.
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals(paused, saved())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        advance(700)
        assertPaused()
        assertTrue("Returning to the app must keep the same visible line", abs((paragraphTop() - beforePause).value) <= 1f)
        val resumedTop = paragraphTop()
        advance(3_000)
        assertPaused()
        assertTrue("Time spent away must not cause delayed movement", abs((paragraphTop() - resumedTop).value) <= 1f)
        assertEquals(paused.blockId, saved().blockId)
        assertEquals(paused.fraction, saved().fraction, .001f)
        // A scroll after a call or notification must be as reversible as a scroll after tapping Pause.
        assertCanReturnToPausedLine(paused, beforePause)
    }

    @Test fun changingLanguageWhilePlayingKeepsTheFragmentAndLeavesItPaused() {
        launch()
        compose.mainClock.autoAdvance = false
        play()
        advance(2_000)
        selectMode(BookReadingMode.ORIGINAL, BookReadingMode.RUSSIAN)
        advance(700)
        assertPaused()
        val russian = saved()
        assertEquals(BookReadingMode.RUSSIAN, russian.mode)
        assertEquals("long-prayer", russian.blockId)
        assertTrue(russian.fraction > .2f)
        val russianTop = paragraphTop()
        advance(3_000)
        assertTrue("A language switch must not restart autoplay", abs((paragraphTop() - russianTop).value) <= 1f)
        assertEquals(russian.fraction, saved().fraction, .001f)

        selectMode(BookReadingMode.RUSSIAN, BookReadingMode.ORIGINAL)
        advance(700)
        assertPaused()
        val original = saved()
        assertEquals(BookReadingMode.ORIGINAL, original.mode)
        assertEquals(russian.blockId, original.blockId)
        assertEquals(russian.chapterId, original.chapterId)
        assertEquals(russian.fraction, original.fraction, .001f)
        val originalTop = paragraphTop()
        advance(3_000)
        assertTrue(abs((paragraphTop() - originalTop).value) <= 1f)
    }

    @Test fun explainingAPlayingParagraphStopsItAndKeepsTheLatestLineWithoutAHiddenChapterFeed() {
        launch()
        compose.mainClock.autoAdvance = false
        play()
        advance(2_000)
        val before = paragraphTop()
        compose.onNodeWithTag("book_mode_meaning").performClick()
        advance(700)
        val captured = saved()
        assertEquals("reading", captured.chapterId)
        assertEquals("long-prayer", captured.blockId)
        assertEquals(BookReadingMode.ORIGINAL, captured.mode)
        compose.onNodeWithTag("book_meaning_title").assertTextEquals("Общая молитва")
        compose.onNodeWithText("Тихая молитва в алтаре").assertDoesNotExist()
        advance(3_000)
        assertEquals(captured, saved())
        compose.onNodeWithTag("book_meaning_close").performClick()
        advance(700)
        assertPaused()
        assertTrue(abs((paragraphTop() - before).value) <= 2f)
        assertEquals(captured.blockId, saved().blockId)
        assertEquals(captured.fraction, saved().fraction, .001f)
        val returned = paragraphTop()
        advance(3_000)
        assertTrue(abs((paragraphTop() - returned).value) <= 1f)
    }

    @Test fun oldMeaningAtAnAltarOnlyChapterRehydratesAsPausedOriginalAtItsPrivateAnchor() {
        launch(mode = BookReadingMode.MEANING, chapterId = "altar-only", blockId = "altar-1", fraction = .3f)
        assertEquals(BookReadingMode.ORIGINAL, saved().mode)
        assertEquals("altar-only", saved().chapterId)
        assertEquals("altar-1", saved().blockId)
        assertEquals(.3f, saved().fraction, .01f)
        assertTrue(saved().showAltar)
        compose.onNodeWithTag("book_meaning_sheet").assertDoesNotExist()
        assertPaused()
    }

    @Test fun endPageKeepsTheLastChapterInTheHeader() {
        launch()
        compose.onNodeWithTag("book_content").performScrollToNode(hasTestTag("book_end"))
        settle()
        compose.onNodeWithTag("book_chapter", useUnmergedTree = true).assertTextEquals("Завершение")
    }

    private fun launch(mode: BookReadingMode = BookReadingMode.ORIGINAL, chapterId: String = "reading",
        blockId: String = "long-prayer", fraction: Float = .2f, dark: Boolean = false,
        height: Dp? = null, fontScale: Float? = null, rate: Int = 180, clue: ReadingClue? = null): StateRestorationTester {
        assertTrue(store.save(BookReadingPosition(book.key, book.contentHash, parishId, blockId, chapterId,
            fraction = fraction, mode = mode, wordsPerMinute = rate, showAltar = false)))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides (fontScale?.let { Density(density.density, it) } ?: density)) {
                GuideTheme(dark) {
                    if (mounted.value) Box(if (height == null) Modifier else Modifier.size(320.dp, height)) {
                        BookReaderScreen(activeBook, activeParish, store, 0, onBack = {}, onOpenUrl = {},
                            onChooseVersion = {}, onSettings = {}, readingClue = clue, journeyContext = activeJourney,
                            bookSession = bookSession)
                    }
                }
            }
        }
        settle()
        return restoration
    }

    private fun play() {
        compose.onNodeWithTag("book_play").performClick()
        advance(64)
        compose.onNodeWithTag("book_play").assertContentDescriptionEquals("Остановить прокрутку")
    }

    private fun selectMode(from: BookReadingMode, to: BookReadingMode) {
        val tag = "book_mode_${to.name.lowercase()}"
        if (compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) compose.onNodeWithTag(tag).performClick()
        else {
            // The accessible mode picker becomes a dropdown under large system fonts.
            compose.onNodeWithTag("book_mode_menu").performClick()
            advance(400)
            compose.onNodeWithText(to.title).performClick()
        }
    }

    private fun assertPaused() = compose.onNodeWithTag("book_play").assertContentDescriptionEquals("Прокручивать текст")
    private fun paragraphTop() = compose.onNodeWithTag("book_block_long-prayer").assertIsDisplayed().getUnclippedBoundsInRoot().top
    private fun saved(): BookReadingPosition = requireNotNull(BookReadingStore(preferences).last(parishId))
    private fun advance(millis: Long) { compose.mainClock.advanceTimeBy(millis); compose.waitForIdle() }
    private fun settle() { compose.waitForIdle(); advance(650) }

    private fun fixtureBook(): ServiceBook {
        fun prayer(id: String, original: String, russian: String = original, altar: Boolean = false) =
            BookBlock(id, BookBlockKind.PRAYER, null, original, russian, isAltarText = altar)
        val chapters = listOf(
            BookChapter("opening", "Начало", "Собираемся для молитвы", (1..7).map {
                prayer("opening-$it", "Господи, помоги нам внимательно слушать и понимать молитву. ".repeat(4)) }),
            BookChapter("altar-only", "Тихая молитва в алтаре", "Священник молится о собравшихся", listOf(
                prayer("altar-1", "Молитва в алтаре о мире и помощи всем людям. ".repeat(8), altar = true),
                prayer("altar-2", "Продолжение тихой молитвы священника. ".repeat(8), altar = true))),
            BookChapter("reading", "Общая молитва", "Вместе благодарим Бога и просим помощи", listOf(
                prayer("long-prayer", "Господи, помоги нам сохранить мир и любовь в наших сердцах. ".repeat(100),
                    "Господь, помоги нам жить в мире, беречь друг друга и совершать добрые дела. ".repeat(110)))),
            BookChapter("cherubic", "Херувимская песнь", "Хор поёт", listOf(
                prayer("cherubic-opening", "Иже Херувимы тайно образующе и Животворящей Троице…"))),
            BookChapter("ending", "Завершение", "Продолжаем молитву делами", (1..6).map {
                prayer("ending-$it", "Благодарим Тебя за помощь и просим научить нас добру. ".repeat(4)) })
        )
        val key = ServiceBookKey("2026-11-14")
        val book = ServiceBook(key = key, title = "Литургия", sourceUrl = key.sourceUrl(), sourceTitle = "Тестовое последование",
            fetchedAtMillis = 1_794_348_000_000, selectedEventTitle = null, chapters = chapters, contentHash = "")
        return book.copy(contentHash = ServiceBookIntegrity.contentHash(book))
    }
}
