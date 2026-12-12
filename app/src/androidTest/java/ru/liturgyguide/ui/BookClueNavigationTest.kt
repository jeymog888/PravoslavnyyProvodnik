package ru.liturgyguide.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
        start: BookClueTarget? = null) {
        val initialBlock = start?.blockId ?: original.id
        val initialChapter = start?.chapterId ?: oldChapter.id
        assertTrue(store.save(BookReadingPosition(book.key, book.contentHash, parish, initialBlock, initialChapter,
            mode = mode)))
        compose.setContent {
            GuideTheme(false) {
                if (mounted.value) BookReaderScreen(book, parish, store, 0, onBack = {}, onOpenUrl = {},
                    onChooseVersion = {}, onSettings = {}, readingClue = clue)
            }
        }
        settle()
        compose.onNodeWithTag("book_chapter", useUnmergedTree = true)
            .assertTextEquals(book.chapters.single { it.id == initialChapter }.title)
        val tag = if (BookClueTarget.find(book, clue) == null) "book_clue_search" else "book_clue_open"
        compose.onNodeWithTag(tag).assertIsDisplayed().assertIsEnabled()
        assertEquals(initialBlock, store.last(parish)?.blockId)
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

    @Test fun onlyAnExplicitTapOpensTheMatchedWords() {
        open()
        captureReadingScreen("10-reader-before")
        val target = requireNotNull(BookClueTarget.find(book, ReadingClue.COMMUNION))
        compose.onNodeWithTag("book_clue_open").performClick()
        settle()
        compose.onNodeWithTag("book_clue_open").assertDoesNotExist()
        compose.onNodeWithTag("book_chapter", useUnmergedTree = true).assertTextEquals("Причащение народа в храме")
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
        captureReadingScreen("12-reader-meaning")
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
        val chapter = book.chapters.single { it.title == "Херувимская песнь" }
        compose.onNodeWithTag("book_order_list").performScrollToNode(hasTestTag("book_order_item_${chapter.id}"))
        compose.onNodeWithTag("book_order_cue_${chapter.id}", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("book_order_item_${chapter.id}").performClick()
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
        compose.onNodeWithTag("book_search_sheet").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).assertIsDisplayed()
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
}
