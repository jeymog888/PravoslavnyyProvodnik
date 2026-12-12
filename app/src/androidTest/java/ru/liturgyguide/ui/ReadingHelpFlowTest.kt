package ru.liturgyguide.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.PersonalReading
import ru.liturgyguide.service.ReadingClue
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ReadingHelpFlowTest {
    @get:Rule val compose = createComposeRule()
    private val church = Parish("one", "Никольский храм", "Никольский храм", "Москва",
        "", "", "", "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val day = LocalDate.of(2026, 12, 12)
    private val saved = mutableStateOf<List<PersonalReading>>(emptyList())
    private var opened: Pair<WorshipKind, ReadingClue?>? = null

    @Composable private fun Home(content: @Composable (@Composable () -> Unit) -> Unit) {
        GuideTheme(false) { content { GuideBottomBar("home", {}, {}, {}) } }
    }

    private fun launch() {
        compose.setContent { Home { bar ->
            TodayScreen(church, Instant.parse("2026-12-12T15:00:00Z"), null, null, null, {}, {},
                { date, kind, _ -> assertEquals(day, date); opened = kind to null }, {}, {}, null, bar,
                personalReadings = saved.value,
                onReadFromClue = { date, kind, _, clue -> assertEquals(day, date); opened = kind to clue },
                onSaveReading = { date, value ->
                    assertEquals(day, date)
                    saved.value = listOfNotNull(value)
                    true
                })
        } }
    }

    private fun main(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }
    private fun tap(tag: String) {
        if (tag.startsWith("clue_") && compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()) {
            if (compose.onAllNodesWithTag("reading_help_others").fetchSemanticsNodes().isEmpty())
                compose.onNodeWithTag("reading_help_more").performScrollTo().performClick()
            if (compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty())
                compose.onNodeWithTag("reading_help_others").performScrollTo().performClick()
        }
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    @Test fun aVisitorNeedsNeitherParishNorAccountToIdentifyAReading() {
        compose.setContent { Home { bar ->
            TodayScreen(null, Instant.parse("2026-12-12T15:00:00Z"), null, null, null, {}, {},
                { _, kind, _ -> opened = kind to null }, {}, {}, null, bar,
                onReadFromClue = { _, kind, _, clue -> opened = kind to clue })
        } }
        compose.waitForIdle()
        compose.captureHome("01-arrival")
        main("guest_recognize").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reading_help").assertIsDisplayed()
        compose.onNodeWithTag("reading_help_more").assertIsDisplayed()
        captureReadingScreen("02-guest")
        tap("clue_COMMUNION")
        compose.onNodeWithTag("reading_help_save").assertDoesNotExist()
        compose.onNodeWithTag("reading_help_open").assertTextEquals("Открыть текст службы")
        compose.onNodeWithTag("answer_moment").assertTextEquals("Что происходит и что дальше")
        captureReadingScreen("03-communion")
        tap("answer_moment")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Причащение")
        tap("moment_close")
        compose.runOnIdle { assertNull(opened) }
        tap("reading_help_open")
        compose.runOnIdle { assertEquals(WorshipKind.LITURGY to ReadingClue.COMMUNION, opened) }
    }

    @Test fun returningFromALatePhraseKeepsTheWholeListAndItsPosition() {
        launch()
        main("today_correct_service").performClick()
        tap("reading_help_more")
        tap("reading_help_others")
        val phrase = compose.onNodeWithTag("clue_VESPERS_PRAYER")
        phrase.performScrollTo().assertIsDisplayed()
        val before = phrase.fetchSemanticsNode().boundsInRoot.top
        phrase.performClick()
        compose.onNodeWithTag("reading_help_result").assertTextEquals("Вечерня")
        tap("reading_help_back")
        compose.waitForIdle()
        // No tap helper or automatic scrolling between the return and this assertion.
        phrase.assertIsDisplayed()
        assertEquals(before, phrase.fetchSemanticsNode().boundsInRoot.top, 3f)
        assertNull(opened)
        assertTrue(saved.value.isEmpty())
    }

    @Test fun theFirstPartOfAPublishedMorningIsNotLostBetweenTheHoursAndLiturgy() {
        val text = "Утреня. Часы. Литургия. Панихида"
        val row = ru.liturgyguide.model.ParishService(day.toString(), "09:00", text, "service_block")
        val local = church.copy(scheduleValidFrom = day.toString(), scheduleValidUntil = day.toString(), schedule = listOf(row))
        compose.setContent { Home { bar ->
            TodayScreen(local, Instant.parse("2026-12-12T06:12:00Z"), null, null, null, {}, {},
                { date, kind, evening ->
                    assertEquals(day, date)
                    assertFalse(evening)
                    opened = kind to null
                }, {}, {}, null, bar)
        } }
        main("today_choose_unknown_service").assertTextEquals("Выбрать часть службы").performClick()
        compose.onNodeWithTag("morning_part_MATINS").assertIsDisplayed()
        compose.onNodeWithTag("morning_part_LITURGY").assertExists()
        compose.onNodeWithTag("morning_part_HOUR6").assertExists()
        compose.waitForIdle()
        captureReadingScreen("51-morning-parts")
        tap("morning_close")
        assertNull(opened)
        main("today_choose_unknown_service").performClick()
        tap("morning_part_MATINS")
        compose.runOnIdle { assertEquals(WorshipKind.MATINS to null, opened); assertTrue(saved.value.isEmpty()) }
    }

    @Test fun aGroupOfHoursAsksForWordsBeforeSelectingANumberedHour() {
        launch()
        main("today_correct_service").performClick()
        tap("observe_VOICE")
        tap("observe_MORNING")
        tap("observed_BEFORE_LITURGY")
        compose.onNodeWithTag("reading_help_open").assertDoesNotExist()
        compose.onNodeWithTag("reading_help_result").assertDoesNotExist()
        compose.onNodeWithTag("compare_THIRD_PSALM").assertIsDisplayed()
        compose.waitForIdle()
        captureReadingScreen("50-hours")
        tap("compare_SIXTH_PSALM")
        compose.runOnIdle {
            assertEquals(WorshipKind.HOUR6 to ReadingClue.SIXTH_PSALM, opened)
            assertTrue(saved.value.isEmpty())
        }
    }

    @Test fun anAnswerOverridesSaturdayWithoutCreatingAnAppointment() {
        launch()
        main("today_reading_suggestion").assertTextEquals("Всенощное бдение")
        captureReadingScreen("04-saturday")
        main("today_correct_service").performClick()
        tap("clue_COMMUNION")
        compose.onNodeWithTag("reading_help_result").assertTextEquals("Литургия")
        tap("reading_help_retry")
        tap("clue_CHERUBIC")
        compose.waitForIdle()
        captureReadingScreen("05-cherubic")
        tap("reading_help_open")
        compose.runOnIdle {
            assertEquals(WorshipKind.LITURGY to ReadingClue.CHERUBIC, opened)
            assertTrue(saved.value.isEmpty())
        }
    }

    @Test fun timeAloneNarrowsOptionsAndNeedsAnExplicitSave() {
        launch()
        main("today_correct_service").performClick()
        tap("reading_help_by_time")
        compose.onNodeWithTag("reading_help_known_time").performScrollTo().performTextInput("930")
        compose.waitForIdle()
        captureReadingScreen("06-known-time")
        compose.onNodeWithTag("at_time_LITURGY").assertTextContains("«Благословенно Царство…», затем просят о мире")
        compose.onNodeWithTag("at_time_HOUR3").assertTextContains("Читают «Услыши, Господи, правду мою…»")
        compose.onNodeWithTag("at_time_MATINS").assertTextContains("Один человек читает шесть псалмов", substring = true)
        tap("reading_help_time_reasons")
        compose.onNodeWithTag("at_time_LITURGY").assertTextContains("На утренней литургии", substring = true)
        tap("reading_help_time_reasons")
        compose.runOnIdle { assertTrue(saved.value.isEmpty()); assertNull(opened) }
        tap("at_time_LITURGY")
        compose.runOnIdle { assertTrue(saved.value.isEmpty()) }
        tap("reading_help_save")
        main("today_service_time").assertTextEquals("09:30")
        captureReadingScreen("07-personal")
        main("today_personal_summary").assertTextEquals("12 декабря · Литургия")
        main("today_correct_service").performClick()
        tap("reading_help_remove")
        tap("reading_help_keep")
        compose.runOnIdle { assertEquals("09:30", saved.value.single().time) }
        tap("reading_help_remove")
        tap("reading_help_confirm_remove")
        main("today_reading_suggestion").assertTextEquals("Всенощное бдение")
        compose.runOnIdle { assertTrue(saved.value.isEmpty()); assertNull(opened) }
    }

    @Test fun aPublishedStartKeepsItsSourceBesideTheCueWithoutExpandingAnything() {
        val service = ru.liturgyguide.model.ParishService(day.toString(), "09:30", "Литургия", "liturgy")
        val local = church.copy(scheduleValidFrom = day.toString(), scheduleValidUntil = day.toString(),
            schedule = listOf(service))
        val now = Instant.parse("2026-12-12T06:00:00Z")
        val guidance = readingGuidance(local, day, now, null, emptyList(), hasDatedEntries = true)
        compose.setContent {
            GuideTheme(false) {
                ReadingHelpSheet(local, day, now, guidance, onDismiss = {}, onRead = { _, _ -> fail() },
                    onReadFromClue = null, onSave = null, startWithTime = true)
            }
        }
        compose.onNodeWithTag("reading_help_known_time").performTextInput("930")
        compose.onNodeWithText("В расписании храма на 12.12.2026 эта служба указана в 09:30.").assertExists()
        compose.onNodeWithTag("at_time_LITURGY").assertTextContains("«Благословенно Царство…», затем просят о мире")
        compose.onNodeWithTag("at_time_HOUR3").assertDoesNotExist()
        compose.onNodeWithTag("reading_help_time_reasons").assertDoesNotExist()
    }

    @Test fun tomorrowKeepsTheDateBasedAdviceInsteadOfAskingWhatIsHappeningNow() {
        val tomorrow = day.plusDays(1)
        val now = Instant.parse("2026-12-12T15:00:00Z")
        val guidance = readingGuidance(church, tomorrow, now, null, emptyList(), hasDatedEntries = false)
        compose.setContent {
            GuideTheme(false) {
                ReadingHelpSheet(church, tomorrow, now, guidance, onDismiss = {}, onRead = { _, _ -> fail() },
                    onReadFromClue = null, onSave = null, startWithTime = true)
            }
        }
        compose.onNodeWithTag("reading_help_known_time").performTextInput("930")
        compose.onNodeWithTag("at_time_LITURGY").assertTextContains("Воскресным утром", substring = true)
        compose.onNodeWithTag("reading_help_time_sights").assertDoesNotExist()
        compose.onNodeWithTag("reading_help_manual").assertTextContains("Выбрать по названию")
    }

    @Test fun manualCorrectionRejectsInvalidTimeAndAllowsReadingWithoutSaving() {
        launch()
        main("today_correct_service").performClick()
        tap("reading_help_manual")
        compose.waitForIdle()
        compose.onNodeWithText("Номер часа не указывает время начала.", substring = true).assertExists()
        captureReadingScreen("08-manual")
        tap("choose_VESPERS")
        compose.onNodeWithTag("reading_help_time").performScrollTo().performTextReplacement("2660")
        compose.onNodeWithTag("reading_help_time").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        compose.onNodeWithTag("reading_help_save").performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithTag("reading_help_error")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.runOnIdle { assertTrue(saved.value.isEmpty()); assertNull(opened) }
        captureReadingScreen("09-invalid-time")
        compose.onNodeWithTag("reading_help_time").performTextClearance()
        compose.onNodeWithTag("reading_help_error").assertDoesNotExist()
        compose.onNodeWithTag("reading_help_save").assertIsEnabled()
        tap("reading_help_read_only")
        compose.runOnIdle {
            assertEquals(WorshipKind.VESPERS, opened?.first)
            assertTrue(saved.value.isEmpty())
        }
    }

    @Test fun unsureGivesAWayBackToAnEveningClueWithoutEditingAnything() {
        launch()
        main("today_correct_service").performClick()
        tap("reading_help_unsure")
        compose.onNodeWithTag("observe_READER").assertIsDisplayed()
        compose.waitForIdle()
        captureReadingScreen("15-unsure")
        tap("reading_help_clock")
        compose.onNodeWithTag("reading_help_alternative_0").assertExists()
        tap("reading_help_retry")
        tap("clue_QUIET_LIGHT")
        compose.onNodeWithTag("reading_help_result").assertTextEquals("Вечерня")
        captureReadingScreen("16-evening")
        tap("reading_help_open")
        compose.runOnIdle {
            assertEquals(WorshipKind.VESPERS to ReadingClue.QUIET_LIGHT, opened)
            assertTrue(saved.value.isEmpty())
        }
    }

    @Test fun aMorningPlanDoesNotPutTheEveningVisitorInTheEditForm() {
        val morning = PersonalReading(church.id, day.toString(), WorshipKind.LITURGY, "09:30")
        saved.value = listOf(morning)
        launch()
        main("today_recognize_now").assertIsDisplayed().performClick()
        compose.waitForIdle()
        captureReadingScreen("42-now")
        compose.onNodeWithTag("reading_help_time").assertDoesNotExist()
        tap("observe_SONG")
        tap("observed_QUIET_LIGHT")
        compose.onNodeWithTag("reading_help_remember").assertDoesNotExist()
        tap("reading_help_open")
        compose.runOnIdle {
            assertEquals(WorshipKind.VESPERS to ReadingClue.QUIET_LIGHT, opened)
            assertEquals(listOf(morning), saved.value)
        }
    }

    @Test fun changingServiceDoesNotCopyTheSavedTimeOrRewriteTheOriginalOnOpen() {
        val original = PersonalReading(church.id, day.toString(), WorshipKind.LITURGY, "09:30")
        saved.value = listOf(original)
        launch()
        main("today_correct_service").performClick()
        tap("reading_help_kind")
        tap("choose_VESPERS")
        compose.onNodeWithTag("reading_help_time").assertTextContains("")
        tap("reading_help_read_only")
        compose.runOnIdle {
            assertEquals(WorshipKind.VESPERS, opened?.first)
            assertEquals(listOf(original), saved.value)
        }
    }

    @Test fun visitorCanChooseByTimeInLargeDarkTextWithoutCreatingARecord() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                GuideTheme(true) {
                    ReadingHelpSheet(null, day, Instant.parse("2026-12-12T06:00:00Z"),
                        ReadingGuidance(null, emptyList(), emptyList(), emptyList(), false),
                        onDismiss = {}, onRead = { kind, _ -> opened = kind to null },
                        onReadFromClue = null, onSave = null)
                }
            }
        }
        tap("reading_help_by_time")
        compose.onNodeWithTag("reading_help_known_time").performScrollTo().performTextInput("930")
        compose.onNodeWithTag("reading_help_known_time").performImeAction()
        compose.onNodeWithTag("reading_help_known_time").assertTextContains("09:30")
        compose.onNodeWithText("Местное время · 09:30").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("По времени храма", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("at_time_LITURGY").performScrollTo().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("reading_help_save").assertDoesNotExist()
        captureReadingScreen("77-guest-time-large")
        for (text in listOf("Читают «Услыши, Господи, правду мою…»", "Не разбираю слов")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            assertTextFitsLayout(layouts.single(), text)
        }
        compose.onNodeWithTag("reading_help_time_sights").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        tap("observed_COMMUNION")
        tap("reading_help_retry")
        tap("reading_help_return_time")
        compose.onNodeWithTag("reading_help_known_time").performScrollTo().assertTextContains("09:30")
        compose.runOnIdle { assertNull(opened) }
        tap("at_time_LITURGY")
        compose.runOnIdle { assertEquals(WorshipKind.LITURGY, opened?.first) }
    }
}
