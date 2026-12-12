package ru.liturgyguide.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.jsoup.Jsoup
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.ServiceBook
import ru.liturgyguide.model.ServiceBookKey
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.book.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BookClueNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val parish = "clue-${UUID.randomUUID()}"
    private val preferences = instrumentation.targetContext.getSharedPreferences(parish, Context.MODE_PRIVATE)
    private val store = BookReadingStore(preferences)
    private val book = instrumentation.context.assets.open("russian-weekday-antiphons/liturgy-2026-11-13.html")
        .bufferedReader().use { ServiceBookParser().parse(Jsoup.parse(it.readText()), ServiceBookKey("2026-11-13"), 12345L) }
    private val mounted = mutableStateOf(true)
    private val oldChapter = book.chapters.single { it.title == "Великий вход" }
    private val original = oldChapter.blocks.first { !it.isAltarText }

    @After fun close() {
        compose.runOnIdle { mounted.value = false }
        compose.waitForIdle()
        instrumentation.targetContext.deleteSharedPreferences(parish)
    }

    private fun open(clue: ReadingClue = ReadingClue.COMMUNION, mode: BookReadingMode = BookReadingMode.ORIGINAL,
        start: BookClueTarget? = null, edition: ServiceBook = book, fraction: Float = 0f): StateRestorationTester {
        val initialBlock = start?.blockId ?: original.id
        val initialChapter = start?.chapterId ?: oldChapter.id
        assertTrue(store.save(BookReadingPosition(edition.key, edition.contentHash, parish, initialBlock, initialChapter,
            mode = mode, fraction = fraction)))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            GuideTheme(false) {
                if (mounted.value) BookReaderScreen(edition, parish, store, 0, onBack = {}, onOpenUrl = {},
                    onChooseVersion = {}, onSettings = {}, readingClue = clue)
            }
        }
        settle()
        compose.onNodeWithTag("book_chapter", useUnmergedTree = true)
            .assertTextEquals(edition.chapters.single { it.id == initialChapter }.title)
        val tag = if (BookClueTarget.find(edition, clue) == null) "book_clue_search" else "book_clue_open"
        compose.onNodeWithTag(tag).assertIsDisplayed().assertIsEnabled()
        assertEquals(initialBlock, store.last(parish)?.blockId)
        return restoration
    }

    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(750)
        compose.waitForIdle()
    }

    @Test fun dismissKeepsExistingPlace() {
        open()
        compose.onNodeWithTag("book_clue_dismiss").performClick()
        settle()
        compose.onNodeWithTag("book_clue_open").assertDoesNotExist()
        assertEquals(original.id, store.last(parish)?.blockId)
    }

    @Test fun translatedClueOpensTheOriginalAndReturnsToTheRussianLine() {
        checkRussianJump("Подойдите с верой.")
    }

    @Test fun missingTranslationStillMarksTheOriginalAfterAnExplicitTap() {
        checkRussianJump(null)
    }

    private fun checkRussianJump(translation: String?) {
        val target = requireNotNull(BookClueTarget.find(book, ReadingClue.COMMUNION))
        // Make the translation shorter than the source span. Reusing the offsets would be invalid.
        val changed = book.copy(chapters = book.chapters.map { chapter ->
            chapter.copy(blocks = chapter.blocks.map { block ->
                when (block.id) {
                    target.blockId -> block.copy(russian = translation, translationSource = null)
                    original.id -> block.copy(russian = "Молитва о тех, кто собрался в храме. ".repeat(12))
                    else -> block
                }
            })
        })
        val edition = changed.copy(contentHash = ServiceBookIntegrity.contentHash(changed))
        val restoration = open(mode = BookReadingMode.RUSSIAN, edition = edition, fraction = .31f)
        val prior = requireNotNull(store.last(parish))
        assertEquals(BookReadingMode.RUSSIAN, prior.mode)
        assertEquals(.31f, prior.fraction, .005f)
        // The arrival offer disappears on return. Compare within the reading area.
        fun russianLineOffset(): Float {
            val text = compose.onNodeWithTag("book_text_${original.id}", useUnmergedTree = true)
                .assertIsDisplayed().assertTextContains("Молитва о тех", substring = true)
            return (text.getUnclippedBoundsInRoot().top - compose.onNodeWithTag("book_content").getBoundsInRoot().top).value
        }
        val offset = russianLineOffset()
        compose.onNodeWithTag("book_clue_open").assertTextContains("оригинал", substring = true).performClick()
        settle()
        fun assertOriginalAtTarget() {
            val after = requireNotNull(store.last(parish))
            assertEquals(target.blockId, after.blockId)
            assertEquals(BookReadingMode.ORIGINAL, after.mode)
            compose.onNodeWithTag("book_play").assertContentDescriptionEquals("Прокручивать текст")
            compose.onNodeWithTag("book_clue_open").assertDoesNotExist()
            val text = compose.onNodeWithTag("book_text_${target.blockId}", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().config[SemanticsProperties.Text].single()
            assertEquals(edition.blocks.single { it.id == target.blockId }.original, text.text)
            val highlighted = text.spanStyles.single { it.end > it.start }
            assertEquals(LightColors.secondary, highlighted.item.background)
            assertEquals(LightColors.onSecondary, highlighted.item.color)
            assertEquals("со страхом божиим и верою приступите",
                BookText.normalized(text.text.substring(highlighted.start, highlighted.end)))
        }
        assertOriginalAtTarget()
        if (translation != null) {
            // The original has already replaced the Russian position in permanent history.
            restoration.emulateSavedInstanceStateRestore()
            settle()
            assertOriginalAtTarget()
        }
        compose.onNodeWithTag("book_jump_return").assertIsEnabled().performClick()
        settle()
        val returned = requireNotNull(store.last(parish))
        assertEquals(prior.blockId, returned.blockId)
        assertEquals(prior.chapterId, returned.chapterId)
        assertEquals(prior.fraction, returned.fraction, .001f)
        assertEquals(prior.mode, returned.mode)
        assertEquals(prior.mode, returned.lastTextMode)
        assertEquals(offset, russianLineOffset(), 2f)
        compose.onNodeWithTag("book_play").assertContentDescriptionEquals("Прокручивать текст")
        compose.onNodeWithTag("book_clue_open").assertDoesNotExist()
        if (translation != null) restoration.emulateSavedInstanceStateRestore()
        settle()
        compose.onNodeWithTag("book_jump_return").assertDoesNotExist()
        assertEquals(returned, store.last(parish))
    }

    @Test fun onlyAnExplicitTapOpensTheMatchedWords() {
        open()
        val modeButton = compose.onNodeWithTag("book_mode_meaning").assertIsDisplayed().getBoundsInRoot()
        captureReadingScreen("10-reader-before")
        val target = requireNotNull(BookClueTarget.find(book, ReadingClue.COMMUNION))
        compose.onNodeWithTag("book_clue_open").performClick()
        settle()
        compose.onNodeWithTag("book_clue_open").assertDoesNotExist()
        compose.onNodeWithTag("book_chapter", useUnmergedTree = true).assertTextEquals("Причащение народа в храме")
        assertEquals("The two-line chapter must not move the mode buttons", modeButton,
            compose.onNodeWithTag("book_mode_meaning").getBoundsInRoot())
        compose.onNodeWithTag("book_block_${target.blockId}", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(target.blockId, store.last(parish)?.blockId)
        val displayed = compose.onNodeWithTag("book_text_${target.blockId}", useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertEquals(book.blocks.single { it.id == target.blockId }.original, displayed.text)
        assertTrue(displayed.spanStyles.any { it.end > it.start })
        captureReadingScreen("11-reader-after")
        compose.onNodeWithTag("book_mode_meaning").performClick()
        settle()
        compose.onNodeWithTag("book_meaning_title").assertIsDisplayed()
        val excerpt = compose.onNodeWithTag("book_meaning_excerpt", useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        excerpt.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get -> assertTrue(get(layouts)) }
        val hasMore = layouts.single().hasVisualOverflow
        val toggle = compose.onNodeWithTag("book_meaning_excerpt_toggle")
        if (hasMore) toggle.assertExists().assertHasClickAction() else toggle.assertDoesNotExist()
        captureReadingScreen("12-reader-meaning")
        if (hasMore) {
            toggle.performScrollTo().performClick()
            settle()
            layouts.clear()
            excerpt.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get -> assertTrue(get(layouts)) }
            assertFalse(layouts.single().hasVisualOverflow)
        }
        compose.onNodeWithTag("book_meaning_close").performClick()
        settle()
        assertEquals(target.blockId, store.last(parish)?.blockId)
        compose.onNodeWithTag("book_jump_return").assertIsEnabled().performClick()
        settle()
        assertEquals(original.id, store.last(parish)?.blockId)
        compose.onNodeWithTag("book_clue_open").assertDoesNotExist()
        compose.onNodeWithTag("book_jump_return").assertDoesNotExist()
    }

    @Test fun orderShowsPublicWordsAndRestoresThePreviousPlace() {
        open()
        compose.onNodeWithTag("book_clue_dismiss").performClick()
        compose.onNodeWithTag("book_order").performClick()
        settle()
        compose.onNodeWithTag("book_order_item_${oldChapter.id}").assertIsDisplayed().assertIsSelected()
        captureReadingScreen("13-reader-order")
        compose.onNodeWithTag("book_order_close").assertContentDescriptionEquals("Закрыть порядок службы")
            .assertHeightIsAtLeast(48.dp).performClick()
        settle()
        compose.onNodeWithTag("book_order_list").assertDoesNotExist()
        assertEquals(original.id, store.last(parish)?.blockId)
        compose.onNodeWithTag("book_order").performClick()
        settle()
        val chapter = book.chapters.single { it.title == "Херувимская песнь" }
        // The target precedes the visible chapter. Use its public lazy-list key instead
        // of traversing a changing offscreen semantics tree after the screenshot.
        compose.onNodeWithTag("book_order_list").performScrollToKey(chapter.id)
        compose.waitForIdle()
        compose.onNodeWithTag("book_order_title_${chapter.id}", useUnmergedTree = true)
            .assertIsDisplayed().assertTextEquals(chapter.title)
        compose.onNodeWithTag("book_order_cue_${chapter.id}", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("book_order_item_${chapter.id}").assertIsDisplayed().assertIsEnabled().performClick()
        settle()
        assertEquals(chapter.id, store.last(parish)?.chapterId)
        compose.onNodeWithTag("book_jump_return").performClick()
        settle()
        assertEquals(original.id, store.last(parish)?.blockId)
    }

    @Test fun twoChaliceScenesOpenDifferentPassagesAndKeepTheReadersPlace() {
        val start = requireNotNull(BookClueTarget.find(book, ReadingClue.CHERUBIC))
        open(mode = BookReadingMode.RUSSIAN, start = start)
        compose.onNodeWithTag("book_clue_dismiss").performClick()
        val scenes = listOf(ReadingClue.GREAT_ENTRANCE to "Несут Чашу и называют имена",
            ReadingClue.COMMUNION to "К Чаше подходят по одному")
        for ((clue, _) in scenes) {
            compose.onNodeWithTag("book_find").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
            settle()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("book_find_sights").fetchSemanticsNodes().isNotEmpty()
            }
            val sights = compose.onNodeWithTag("book_find_sights")
            sights.performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
            settle()
            compose.onNodeWithTag("book_search_query").assertDoesNotExist()
            compose.onNodeWithTag("book_sight_MATINS_GOSPEL").assertDoesNotExist()
            for ((option, title) in scenes) {
                compose.onNodeWithTag("book_sight_${option.name}").assertIsDisplayed()
                    .assertHeightIsAtLeast(48.dp).assertTextContains(title)
            }
            assertEquals(start.blockId, store.last(parish)?.blockId)
            if (clue == ReadingClue.GREAT_ENTRANCE) captureReadingScreen("33-reader-sights")
            compose.onNodeWithTag("book_sight_${clue.name}").performClick()
            settle()
            val target = requireNotNull(BookClueTarget.find(book, clue))
            compose.onNodeWithTag("book_block_${target.blockId}", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(target.blockId, store.last(parish)?.blockId)
            compose.onNodeWithTag("book_play").assertContentDescriptionEquals("Прокручивать текст")
            if (clue == ReadingClue.COMMUNION) captureReadingScreen("34-reader-found")
            compose.onNodeWithTag("book_jump_return").assertIsEnabled().performClick()
            settle()
            assertEquals(start.blockId, store.last(parish)?.blockId)
            assertEquals(BookReadingMode.RUSSIAN, store.last(parish)?.mode)
        }
    }

    @Test fun gospelSightUsesFamiliarWordsAndReturnsToTheSamePlace() {
        val target = requireNotNull(BookClueTarget.find(book, ReadingClue.GOSPEL))
        open(mode = BookReadingMode.RUSSIAN)
        compose.onNodeWithTag("book_clue_dismiss").performClick()
        compose.onNodeWithTag("book_find").performClick()
        settle()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("book_find_sights").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("book_find_sights").performScrollTo().performClick()
        settle()
        compose.onNodeWithTag("book_sight_MATINS_GOSPEL").assertDoesNotExist()
        val gospel = compose.onNodeWithTag("book_sight_GOSPEL").performScrollTo()
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .assertTextContains("Пели «Аллилуия», теперь читают из большой книги")
        assertEquals(original.id, store.last(parish)?.blockId)
        gospel.performClick()
        settle()
        assertEquals(target.blockId, store.last(parish)?.blockId)
        compose.onNodeWithTag("book_jump_return").assertIsEnabled().performClick()
        settle()
        assertEquals(original.id, store.last(parish)?.blockId)
        assertEquals(BookReadingMode.RUSSIAN, store.last(parish)?.mode)
    }

    @Test fun unlocatedClueOffersWordsAndReturningKeepsThePreviousLanguage() {
        open(ReadingClue.BEFORE_LITURGY, BookReadingMode.RUSSIAN)
        compose.onNodeWithTag("book_clue_open").assertDoesNotExist()
        compose.onNodeWithTag("book_clue_search").performClick()
        settle()
        closeSoftKeyboard()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("book_shortcuts_title").fetchSemanticsNodes().isNotEmpty()
        }
        val tag = "book_shortcut_COMMUNION"
        compose.onNodeWithTag("book_search_sheet").performScrollToNode(hasTestTag("book_search_return"))
        compose.onNodeWithTag("book_search_return").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        settle()
        compose.onNodeWithTag("book_search_query").assertIsDisplayed().assertIsFocused()
        compose.onNodeWithTag("book_search_close").assertHasClickAction().assertHeightIsAtLeast(48.dp)
        closeSoftKeyboard()
        settle()
        compose.onNodeWithTag("book_search_sheet").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).assertIsDisplayed()
        compose.onNodeWithTag("book_search_title", useUnmergedTree = true)
            .assertIsDisplayed().assert(hasText("Слова в оригинале") or hasText("Оригинал"))
        compose.onNodeWithTag("book_search_close").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        assertEquals(original.id, store.last(parish)?.blockId)
        captureReadingScreen("14-reader-words")
        compose.onNodeWithTag(tag).performClick()
        settle()
        val target = requireNotNull(BookClueTarget.find(book, ReadingClue.COMMUNION))
        assertEquals(target.blockId, store.last(parish)?.blockId)
        assertEquals(BookReadingMode.ORIGINAL, store.last(parish)?.mode)
        compose.onNodeWithTag("book_jump_return").performClick()
        settle()
        assertEquals(original.id, store.last(parish)?.blockId)
        assertEquals(BookReadingMode.RUSSIAN, store.last(parish)?.mode)
    }

    @Test fun closingAtTheLastSuggestionKeepsTheRussianBookmark() {
        open(mode = BookReadingMode.RUSSIAN)
        compose.onNodeWithTag("book_clue_dismiss").performClick()
        compose.onNodeWithTag("book_find").performClick()
        settle()
        closeSoftKeyboard()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("book_shortcuts_title").fetchSemanticsNodes().isNotEmpty()
        }
        settle()
        val close = compose.onNodeWithTag("book_search_close")
        val before = close.assertIsDisplayed().getBoundsInRoot()
        compose.onNodeWithTag("book_search_sheet").performScrollToNode(hasTestTag("book_search_return"))
        compose.onNodeWithTag("book_search_return").assertIsDisplayed()
        assertEquals(before, close.assertIsDisplayed().getBoundsInRoot())
        close.assertContentDescriptionEquals("Закрыть поиск").performClick()
        settle()
        compose.onNodeWithTag("book_search_sheet").assertDoesNotExist()
        assertEquals(original.id, store.last(parish)?.blockId)
        assertEquals(BookReadingMode.RUSSIAN, store.last(parish)?.mode)
        compose.onNodeWithTag("book_jump_return").assertDoesNotExist()
    }
}
