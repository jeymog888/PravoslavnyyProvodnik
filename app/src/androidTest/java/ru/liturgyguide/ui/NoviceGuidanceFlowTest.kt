package ru.liturgyguide.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.ReadingClue
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class NoviceGuidanceFlowTest {
    @get:Rule val compose = createComposeRule()
    private var opened: ReadingClue? = null
    private val dark = mutableStateOf(false)

    private fun start(compact: Boolean = false): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (compact) 2f else 1f)) {
                GuideTheme(dark.value) {
                    Box(if (compact) Modifier.widthIn(max = 320.dp) else Modifier) {
                        TodayScreen(null, Instant.parse("2026-12-12T06:00:00Z"), null, null, null,
                            {}, {}, { _, _, _ -> fail("Must not open or save a book implicitly") }, {}, {}, null,
                            { GuideBottomBar("home", {}, {}, {}) },
                            onReadFromClue = { _, kind, _, clue ->
                                assertEquals(WorshipKind.LITURGY, kind)
                                opened = clue
                            }, onToggleDark = { dark.value = !dark.value })
                    }
                }
            }
        }
        compose.waitForIdle()
        return restoration
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun launch() {
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag("guest_recognize"))
        compose.onNodeWithTag("guest_recognize").assertIsDisplayed().performClick()
    }

    @Test fun chalicePromptsSeparateWhatISeeFromWhatIHear() {
        val restoration = start(compact = true)
        launch()
        tap("observe_CUP")
        compose.onNodeWithTag("observe_WAIT_CUP").performScrollTo().assertHeightIsAtLeast(48.dp)
            .assertTextContains("Какие слова можно услышать?")
        compose.onNodeWithTag("reading_help_unsure").performScrollTo().assertHeightIsAtLeast(48.dp)
            .assertTextContains("На что посмотреть?")
        tap("observe_WAIT_CUP")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("observed_COMMUNION").performScrollTo()
            .assertTextContains("Со страхом Божиим", substring = true)
        tap("observed_COMMUNION")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Причащение")
        assertNull(opened)
        tap("reading_help_back")
        tap("reading_help_back")
        tap("reading_help_unsure")
        compose.onNodeWithTag("compare_COMMUNION").performScrollTo()
            .assertTextContains("по одному", substring = true)
        tap("compare_GREAT_ENTRANCE")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Великий вход")
        assertNull(opened)
        tap("reading_help_open")
        assertEquals(ReadingClue.GREAT_ENTRANCE, opened)
    }

    @Test fun aChaliceNeedsContextAndAnUncertainVisitorCanWait() {
        start()
        launch()
        tap("observe_CUP")
        compose.onNodeWithTag("reading_help_open").assertDoesNotExist()
        captureReadingScreen("17-cup")
        tap("observe_WAIT_CUP")
        tap("reading_help_unsure")
        captureReadingScreen("18-compare")
        tap("compare_GREAT_ENTRANCE")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Великий вход")
        tap("answer_moment")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Великий вход")
        captureReadingScreen("19-meaning")
        tap("moment_next")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Символ веры")
        tap("moment_previous")
        tap("moment_outline")
        // The fifth step belongs to the middle group, even though its shortcut opens step four.
        compose.onNodeWithTag("moment_group_0").assertIsNotSelected().assertTextContains("1–3")
        compose.onNodeWithTag("moment_group_1").assertIsSelected().assertTextContains("4–8")
            .assertTextContains("«Иже Херувимы»").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("moment_row_4").assertIsSelected().assertTextContains("Великий вход")
        compose.onNodeWithTag("moment_group_2").assertIsNotSelected().assertTextContains("9–10")
            .assertTextContains("Подходят к Чаше")
        captureReadingScreen("20-outline")
        tap("moment_close")
        assertNull(opened)
        tap("reading_help_open")
        assertEquals(ReadingClue.GREAT_ENTRANCE, opened)
    }

    @Test fun anObjectIsAnExplanationBeforeItIsAClue() {
        start()
        launch()
        compose.onNodeWithTag("observe_PROCESSION").assertTextContains("Узнать предмет по рисунку")
        tap("observe_PROCESSION")
        compose.onNodeWithTag("observe_CENSER").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("reading_help_open").assertDoesNotExist()
        captureReadingScreen("43-objects")
        tap("observe_CENSER")
        compose.onNodeWithTag("censer_meaning").assertTextContains("ладан", substring = true)
        compose.onNodeWithTag("reading_help_result").assertDoesNotExist()
        captureReadingScreen("44-censer")
        tap("reading_help_back")
        tap("observe_CARRIED_BOOK")
        compose.onNodeWithTag("reading_help_open").assertDoesNotExist()
        tap("observe_GOSPEL_BOOK")
        tap("reading_help_back")
        tap("observed_LITTLE_ENTRANCE")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Вход с Евангелием")
        captureReadingScreen("45-entrance")
        tap("answer_moment")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Вход с Евангелием")
        captureReadingScreen("46-entrance-guide")
        tap("moment_close")
        assertNull(opened)
        tap("reading_help_open")
        assertEquals(ReadingClue.LITTLE_ENTRANCE, opened)
    }

    @Test fun dimmingTheLightsAndReadingAloneNeverDetermineTheService() {
        start(compact = true)
        compose.onNodeWithTag("today_toggle_dark").performClick()
        launch()
        tap("observe_STILL")
        tap("observe_READER")
        compose.onNodeWithTag("reading_help_open").assertDoesNotExist()
        captureReadingScreen("47-quiet")
        tap("reading_help_unsure")
        compose.onNodeWithTag("observed_SIX_PSALMS").assertDoesNotExist()
        compose.onNodeWithTag("observe_READER").assertDoesNotExist()
        tap("reading_help_back")
        tap("observed_SIX_PSALMS")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Шестопсалмие")
        tap("reading_help_retry")
        tap("observe_PROCESSION")
        compose.onNodeWithTag("observe_CARRIED_BOOK").assertHeightIsAtLeast(48.dp)
        captureReadingScreen("48-objects-night")
        tap("observe_CUP")
        tap("observed_COMMUNION")
        assertNull(opened)
        compose.onNodeWithTag("observed_moment").assertTextEquals("Причащение")
    }

    @Test fun aCommonPrayerAndBacktrackingNeverLoseTheAnswer() {
        start()
        launch()
        tap("observe_SONG")
        tap("observe_MERCY")
        compose.onNodeWithTag("reading_help_open").assertDoesNotExist()
        tap("reading_help_back")
        tap("observe_PRAYER")
        captureReadingScreen("21-prayer")
        tap("observed_LORDS_PRAYER")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Молитва Господня")
        tap("reading_help_back")
        tap("reading_help_back")
        tap("observed_CREED")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Символ веры")
        assertNull(opened)
    }

    @Test fun nightModeAndLargeTypeRemainNavigableWithoutAParish() {
        start(compact = true)
        compose.onNodeWithTag("today_toggle_dark").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertTrue(dark.value)
        captureReadingScreen("22-large")
        launch()
        tap("observe_VOICE")
        tap("observe_GOSPEL_BOOK")
        tap("observed_GOSPEL")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Апостол и Евангелие")
        captureReadingScreen("23-gospel")
        tap("reading_help_open")
        assertEquals(ReadingClue.GOSPEL, opened)
    }

    @Test fun aVisitorCanRecognizeActionsWithoutKnowingTheWords() {
        start()
        launch()
        tap("reading_help_unsure")
        compose.onNodeWithTag("reading_help_open").assertDoesNotExist()
        tap("observed_GREAT_ENTRANCE")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Великий вход")
        tap("reading_help_back")
        tap("observed_COMMUNION")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Причащение")
        assertNull(opened)
        tap("reading_help_back")
        tap("reading_help_back")
        tap("observe_SONG")
        tap("observe_MERCY")
        compose.onNodeWithTag("prayer_reply").assertTextContains("Господи, помилуй", substring = true)
        compose.onNodeWithTag("reading_help_open").assertDoesNotExist()
        captureReadingScreen("35-common-prayer")
        assertNull(opened)
    }

    @Test fun welcomeUsesTheFullAppHeaderAndDarkTheme() {
        start()
        captureReadingScreen("24-start")
        compose.onNodeWithTag("today_toggle_dark").performClick()
        compose.waitForIdle()
        captureReadingScreen("25-night")
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag("guest_moments"))
        compose.onNodeWithTag("guest_moments").performClick()
        tap("moment_pick_VESPERS")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Начало вечерни")
        captureReadingScreen("26-vespers")
        tap("moment_back")
        tap("moment_pick_LITURGY")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Общая молитва")
        assertNull(opened)
    }
}
