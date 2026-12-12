package ru.liturgyguide.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class VisitFlowTest {
    @get:Rule val compose = createComposeRule()
    private var opened: Pair<WorshipKind, ReadingClue>? = null

    private fun start(largeNight: Boolean = false) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (largeNight) 2f else 1f)) {
                GuideTheme(largeNight) {
                    TodayScreen(null, Instant.parse("2026-12-12T06:00:00Z"), null, null, null,
                        {}, {}, { _, _, _ -> fail("An introduction cannot start reading") }, {}, {}, null,
                        { GuideBottomBar("home", {}, {}, {}) },
                        onReadFromClue = { _, kind, _, clue -> opened = kind to clue })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun assertExample() {
        compose.onNodeWithText("Пример службы").assertIsDisplayed()
        compose.onNodeWithTag("visit_published", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("visit_open_text").assertDoesNotExist()
    }

    @Test fun guestCatalogueExplainsItsDateAndClosesWithoutStartingAService() {
        start()
        tapHome("today_choose_without_church")
        compose.onNodeWithTag("service_chooser_hint").assertIsDisplayed()
            .assertTextContains("Время начала уточните в храме.", substring = true)
        compose.onNodeWithTag("service_chooser_date").assertIsDisplayed()
        compose.onNodeWithTag("service_book_choose_liturgy")
            .assertTextContains("От общей молитвы до Причащения").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("service_chooser_close").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .assertContentDescriptionEquals("Закрыть список текстов")
        captureReadingScreen("70-catalog")
        tap("service_chooser_close")
        compose.onNodeWithTag("service_book_chooser").assertDoesNotExist()
        compose.onNodeWithTag("guest_moments").assertTextContains("Схема храма и разбор служб")
        assertNull(opened)
    }

    @Test fun enlargedNightCatalogueKeepsAllHoursEveningMatinsAndTheOriginalDate() {
        val date = LocalDate.of(2026, 12, 31)
        val opened = mutableListOf<Pair<LocalDate, WorshipKind>>()
        var dismissals = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                GuideTheme(true) {
                    ServiceBookChooser(date, { dismissals++ }, { fail("Unexpected evening reading") }) { day, kind ->
                        opened += day to kind
                    }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("service_chooser_date").assertTextEquals("Тексты на 31 декабря 2026")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(2f, layouts.single().layoutInput.density.fontScale, .01f)
        assertFalse(layouts.single().hasVisualOverflow)
        val list = compose.onNodeWithTag("service_book_chooser")
        listOf("liturgy", "vigil", "vespers", "matins", "evening_matins", "hour1", "hour3", "hour6", "hour9").forEach {
            val tag = "service_book_choose_$it"
            list.performScrollToNode(hasTestTag(tag))
            val row = compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            if (it == "hour3") row.assertTextContains(ReadingClue.THIRD_PSALM.label)
            if (it == "hour6") row.assertTextContains(ReadingClue.SIXTH_PSALM.label)
        }
        compose.onNodeWithTag("service_book_choose_hour9").performClick()
        compose.runOnIdle {
            assertEquals(1, dismissals)
            assertEquals(listOf(date to WorshipKind.HOUR9), opened)
        }
    }

    @Test fun previewIsUndatedWithoutAPublicationAndAnExplanationIsReversible() {
        start()
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag("visit_preview"))
        compose.captureHome("27-home")
        compose.onNodeWithTag("visit_preview").performClick()
        assertExample()
        compose.onNodeWithTag("visit_question").assertDoesNotExist()
        compose.onNodeWithTag("visit_pick_VESPERS").assertDoesNotExist()
        compose.onNodeWithTag("visit_walk").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        captureReadingScreen("28-prepare")
        tap("visit_prepare")
        compose.onNodeWithTag("visit_find").performScrollTo().assertIsDisplayed()
        tap("visit_back")
        tap("visit_walk")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Общая молитва")
        tap("visit_question")
        compose.onNodeWithTag("visit_answer").performScrollTo().assertIsDisplayed()
        tap("moment_outline")
        compose.onNodeWithTag("moment_row_0").assertIsSelected()
            .assertTextContains("Господи, помилуй", substring = true)
        tap("moment_back")
        compose.onNodeWithTag("visit_answer").performScrollTo().assertIsDisplayed()
        tap("moment_next")
        compose.onNodeWithTag("visit_answer").assertDoesNotExist()
        tap("moment_close")
        tap("visit_switch")
        tap("visit_pick_VESPERS")
        tap("visit_walk")
        tap("moment_outline")
        tap("moment_group_1")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Свете тихий")
        compose.onNodeWithTag("visit_answer").assertDoesNotExist()
        tap("moment_outline")
        compose.onNodeWithTag("moment_row_2").assertIsSelected()
            .assertTextContains("Свете тихий святыя славы", substring = true)
        compose.onNodeWithTag("moment_group_0").assertIsNotSelected().assertTextContains("1–2")
        compose.onNodeWithTag("moment_group_1").assertIsSelected().assertTextContains("3")
            .assertTextContains("«Свете тихий»")
        compose.onNodeWithTag("moment_group_2").assertIsNotSelected().assertTextContains("4–5")
            .assertTextContains("«Ныне отпущаеши»")
        captureReadingScreen("29-map")
        tap("moment_group_2")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Песнь Симеона")
        tap("moment_close")
        tap("visit_switch")
        tap("visit_pick_LITURGY")
        tap("visit_walk")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Общая молитва")
        tap("moment_next")
        tap("moment_close")
        tap("visit_close")
        assertNull(opened)
    }

    private val now = Instant.parse("2026-12-12T05:59:58Z")
    private var tapTime = now
    private val church = Parish("selected", "Храм святителя Николая", "Никольский храм", "Москва",
        "ул. Садовая, 12", "", "https://parish.example/", "Europe/Moscow",
        "https://parish.example/services", "", "2026-12-01", "2026-12-31", emptyList(), "", "")
    private val morning = InternetService("2026-12-12", "09:00", "Литургия", "liturgy")
    private val tomorrow = morning.copy(date = "2026-12-13")
    private val publication = SchedulePublication(church.id, church.timezone, church.website, church.sourceUrl,
        now.toString(), listOf(morning, tomorrow))
    private val ready = InternetScheduleState(church.id, InternetScheduleStatus.READY,
        sourceUrl = church.sourceUrl, publication = publication)
    private val selectedChurch = mutableStateOf(church)
    private val schedule = mutableStateOf(ready)
    private val openedServices = mutableListOf<ParishService>()

    private var detailsOpened = 0

    private fun startPublished(onVisitSchedule: ((java.time.LocalDate) -> Unit)? = null): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            GuideTheme(false) {
                val parish = rememberParishWithSchedule(selectedChurch.value, schedule.value, now)
                TodayScreen(parish, now, schedule.value, null, null,
                    { fail("The parish is already selected") }, { detailsOpened++ },
                    { _, _, _ -> fail("A published service must keep its exact occurrence") }, {}, {}, null,
                    { GuideBottomBar("home", {}, {}, {}) }, onOpenService = { openedServices += it },
                    visitNow = { tapTime }, onVisitSchedule = onVisitSchedule)
            }
        }
        compose.waitForIdle()
        return restoration
    }

    private fun tapHome(tag: String) {
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    @Test fun selectedParishWithoutAPublicationIsReachableFromPreparation() {
        schedule.value = ready.copy(publication = null)
        startPublished()
        tapHome("visit_preview")
        assertExample()
        tap("visit_prepare")
        compose.onNodeWithTag("visit_find").assertDoesNotExist()
        compose.onNodeWithTag("visit_church").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertTextContains("Никольский храм")
        captureReadingScreen("63-visit-parish")
        tap("visit_church")
        compose.onNodeWithTag("visit_sheet").assertDoesNotExist()
        assertEquals(1, detailsOpened)
        assertTrue(openedServices.isEmpty())
    }

    @Test fun restoredIntroductionKeepsItsOwnDateAndNeverSubstitutesAnotherPublication() {
        val restoration = startPublished()
        tapHome("visit_preview")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("visit_published", useUnmergedTree = true)
            .assertTextEquals("12 декабря · 09:00 · Никольский храм")
        compose.runOnIdle { schedule.value = ready.copy(publication = publication.copy(events = listOf(tomorrow))) }
        restoration.emulateSavedInstanceStateRestore()
        assertExample()
        tap("visit_prepare")
        tap("visit_church")
        assertEquals(1, detailsOpened)
        assertTrue(openedServices.isEmpty())
    }

    @Test fun theNextVisitCanFallTomorrowEvenWhenOpenedFromToday() {
        schedule.value = ready.copy(publication = publication.copy(events = listOf(tomorrow)))
        val requested = mutableListOf<String>()
        startPublished { requested += it.toString() }
        tapHome("visit_preview")
        compose.onNodeWithTag("visit_published", useUnmergedTree = true)
            .assertTextEquals("13 декабря · 09:00 · Никольский храм")
        tap("visit_switch")
        tap("visit_pick_VESPERS")
        tap("visit_prepare")
        compose.onNodeWithTag("visit_church").performScrollTo().assertTextContains("Сверить время на 13 декабря")
        tap("visit_church")
        assertEquals(listOf(tomorrow.date), requested)
        assertTrue(openedServices.isEmpty())
        assertEquals(0, detailsOpened)
    }

    @Test fun introductionOpensOnlyTheSelectedDaysPublicationAndLetsMeExploreAnotherExample() {
        startPublished()
        tapHome("today_day_tomorrow")
        compose.onNodeWithTag("today_service_relation").assertTextEquals("Ближайшая служба по расписанию")
        tapHome("visit_preview")
        compose.onNodeWithText("По расписанию храма").assertIsDisplayed()
        compose.onNodeWithTag("visit_open_text").assertHasClickAction().assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        compose.onNodeWithTag("visit_published", useUnmergedTree = true)
            .assertTextEquals("13 декабря · 09:00 · Никольский храм")
        captureReadingScreen("61-visit-confirmed")
        tap("visit_switch")
        tap("visit_pick_VESPERS")
        assertExample()
        tap("visit_prepare")
        compose.onNodeWithTag("visit_church").performScrollTo().assertIsDisplayed()
        tap("visit_back")
        tap("visit_switch")
        tap("visit_pick_LITURGY")
        assertTrue(openedServices.isEmpty())
        tap("visit_open_text")
        assertEquals(listOf(ParishService(tomorrow.date, tomorrow.time, tomorrow.title, tomorrow.kind)), openedServices)
        compose.onNodeWithTag("visit_sheet").assertDoesNotExist()
    }

    @Test fun aWithdrawnServiceIsNeverReplacedWhileTheIntroductionIsOpen() {
        startPublished()
        tapHome("visit_preview")
        compose.onNodeWithTag("visit_open_text").assertIsDisplayed()
        compose.runOnIdle { schedule.value = ready.copy(sourceHasWithdrawals = true) }
        assertExample()
        compose.runOnIdle { schedule.value = ready.copy(publication = publication.copy(events = listOf(tomorrow))) }
        assertExample()
        tap("visit_prepare")
        compose.onNodeWithTag("visit_open_text").assertDoesNotExist()
        tap("visit_back")
        tap("visit_close")
        tapHome("visit_preview")
        compose.onNodeWithTag("visit_published", useUnmergedTree = true)
            .assertTextEquals("13 декабря · 09:00 · Никольский храм")
        assertTrue(openedServices.isEmpty())
    }

    @Test fun tapAtTheStartBeforeTheNextClockTickDoesNotOpenTomorrow() {
        startPublished()
        tapHome("visit_preview")
        compose.onNodeWithTag("visit_published", useUnmergedTree = true)
            .assertTextEquals("12 декабря · 09:00 · Никольский храм")
        compose.runOnIdle { tapTime = now.plusSeconds(2) }
        tap("visit_open_text")
        assertExample()
        assertTrue(openedServices.isEmpty())
    }

    @Test fun aNewPublicationOrAnotherBuildingCannotAttachItselfToAnOpenExample() {
        schedule.value = ready.copy(publication = publication.copy(yearInferred = true))
        startPublished()
        tapHome("visit_preview")
        assertExample()
        compose.runOnIdle { schedule.value = ready }
        assertExample()
        tap("visit_close")
        tapHome("visit_preview")
        compose.onNodeWithTag("visit_open_text").assertIsDisplayed()
        compose.runOnIdle { selectedChurch.value = church.copy(address = "ул. Лесная, 8") }
        assertExample()
        assertTrue(openedServices.isEmpty())
    }

    private fun tapWord(tag: String, word: String) {
        val node = compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.first()
        val start = layout.layoutInput.text.text.indexOf(word)
        assertTrue(start >= 0)
        val point = layout.getBoundingBox(start + 1).center
        node.performTouchInput { click(point) }
        compose.waitForIdle()
    }

    @Test fun aWordOpensInPlaceAndDoesNotAdvanceTheWalk() {
        start()
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag("visit_preview"))
        compose.onNodeWithTag("visit_preview").performClick()
        tapWord("visit_purpose", "Евангелие")
        compose.onNodeWithTag("word_title").assertTextEquals("Евангелие")
        compose.onNodeWithTag("word_close").performClick()
        tap("visit_walk")
        captureReadingScreen("31-prayer-dialogue")
        tapWord("prayer_call_speaker", "диакон")
        compose.onNodeWithTag("word_title").assertTextEquals("Диакон")
        compose.onNodeWithTag("word_close").performClick()
        tapWord("prayer_reply", "Господи")
        compose.onNodeWithTag("word_title").assertTextEquals("Господи, помилуй")
        compose.onNodeWithTag("word_meaning").assertIsDisplayed()
        captureReadingScreen("32-word")
        compose.onNodeWithTag("word_close").performClick()
        compose.onNodeWithTag("moment_heading").assertTextEquals("Общая молитва")
        tap("moment_next")
        tap("moment_next")
        tapWord("moment_explanation", "Вонмем")
        compose.onNodeWithTag("word_title").assertTextEquals("Вонмем")
        compose.onNodeWithTag("word_close").performClick()
        compose.onNodeWithTag("moment_heading").assertTextEquals("Апостол и Евангелие")
        assertNull(opened)
    }

    @Test fun nightWalkWithLargeTypeKeepsTheQuestionAndMapReachable() {
        start(largeNight = true)
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag("visit_preview"))
        compose.onNodeWithTag("visit_preview").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("visit_walk").performScrollTo().assertIsDisplayed()
        // This is the size *inside the new sheet window*, not the font scale behind it.
        val measured = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("visit_title", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(measured) }
        assertEquals(2f, measured.single().layoutInput.density.fontScale, .01f)
        captureReadingScreen("36-visit-large")
        tap("visit_prepare")
        tap("temple_point_3")
        compose.onNodeWithTag("temple_place").assertTextEquals("Хор")
        captureReadingScreen("39-temple-night")
        tap("visit_back")
        tap("visit_switch")
        tap("visit_pick_VIGIL")
        tap("visit_walk")
        tap("moment_outline")
        compose.onNodeWithTag("moment_group_0").assertTextContains("1–5").assertIsSelected()
        compose.onNodeWithTag("moment_group_1").assertTextContains("6–10").assertTextContains("Утреня")
            .assertHeightIsAtLeast(48.dp).assertHasClickAction()
        compose.onNodeWithTag("moment_group_2").assertTextContains("11").assertTextContains("Первый час")
            .assertHeightIsAtLeast(48.dp).assertHasClickAction()
        captureReadingScreen("40-outline-large")
        tap("moment_group_1")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Шестопсалмие")
        tap("visit_question")
        compose.onNodeWithTag("visit_answer").performScrollTo().assertIsDisplayed()
        tap("moment_outline")
        compose.onNodeWithTag("moment_group_1").assertIsSelected()
        tap("moment_group_2")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Первый час")
        tap("moment_close")
        compose.onNodeWithTag("visit_walk").performScrollTo().assertIsDisplayed()
    }

    @Test fun templeDiagramIsReachableFromHomeAndTheGuideAndKeepsItsSelection() {
        start()
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag("visit_preview"))
        compose.onNodeWithTag("visit_preview").performClick()
        tap("visit_prepare")
        compose.onNodeWithTag("temple_place").assertTextEquals("Царские врата")
        (1..3).forEach {
            compose.onNodeWithTag("temple_point_$it").assertHasClickAction().assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        }
        compose.onNodeWithTag("temple_point_1").assertIsSelected()
        compose.onNodeWithTag("temple_place_number").assertTextEquals("1")
        val marker = compose.onNodeWithTag("temple_point_1").getBoundsInRoot()
        captureReadingScreen("37-temple")
        tap("temple_point_2")
        compose.onNodeWithTag("temple_place").assertTextEquals("Амвон")
        tapWord("temple_explanation", "Евангелие")
        compose.onNodeWithTag("word_close").performClick()
        compose.onNodeWithTag("temple_point_2").assertIsSelected()
        tap("temple_point_3")
        compose.onNodeWithTag("temple_place").assertTextEquals("Хор")
        compose.onNodeWithTag("temple_place_number").assertTextEquals("3")
        compose.waitForIdle()
        assertEquals(marker, compose.onNodeWithTag("temple_point_1").getBoundsInRoot())
        captureReadingScreen("38-choir")
        tap("temple_objects")
        compose.onNodeWithTag("temple_object_CHALICE").assertIsSelected()
        tap("temple_object_GOSPEL")
        compose.onNodeWithTag("temple_object_title").assertTextEquals("Евангелие")
        tap("temple_object_CENSER")
        compose.onNodeWithTag("temple_object_title").assertTextEquals("Кадило")
        captureReadingScreen("49-home-objects")
        tapWord("temple_object_explanation", "ладан")
        compose.onNodeWithTag("word_title").assertTextEquals("Ладан")
        compose.onNodeWithTag("word_close").performClick()
        tap("temple_places")
        compose.onNodeWithTag("temple_point_3").assertIsSelected()
        tap("temple_objects")
        compose.onNodeWithTag("temple_object_CENSER").assertIsSelected()
        tap("visit_back")
        tap("visit_close")
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag("guest_moments"))
        compose.onNodeWithTag("guest_moments").performClick()
        tap("moment_temple")
        tap("temple_point_2")
        compose.onNodeWithTag("temple_place").assertTextEquals("Амвон")
        tap("moment_back")
        tap("moment_hours")
        tap("moment_pick_HOUR3")
        compose.onNodeWithTag("moment_heading").assertTextEquals("Псалмы")
        assertNull(opened)
    }

    @Test fun guideTextAndButtonsHaveEnoughContrastOnDayAndNightSurfaces() {
        for (c in listOf(LightColors, DarkColors)) {
            val pairs = listOf(c.onPrimary to c.primary, c.primary to c.primaryContainer,
                c.onSurface to c.surface, c.onSurfaceVariant to c.surfaceContainerLow,
                c.secondary to c.surfaceContainerLow, c.onPrimaryContainer to c.primaryContainer,
                c.onSecondary to c.secondary, c.secondary to c.background,
                c.onSecondaryContainer to c.secondaryContainer, c.primary to c.surfaceContainerLow,
                c.onSurfaceVariant to c.primaryContainer, c.secondary to c.primaryContainer)
            for ((text, background) in pairs) {
                val a = text.luminance()
                val b = background.luminance()
                val ratio = (maxOf(a,b) + .05f) / (minOf(a,b) + .05f)
                assertTrue("$text over $background = $ratio", ratio >= 4.5f)
            }
        }
    }

    @Test fun firstMorningGuessCanBeCorrectedBeforeReading() {
        start()
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag("guest_recognize"))
        compose.onNodeWithTag("guest_recognize").performClick()
        tap("observe_VOICE")
        tap("observe_MORNING")
        captureReadingScreen("30-morning")
        tap("observed_THIRD_PSALM")
        tap("reading_help_back")
        tap("reading_help_unsure")
        tap("compare_SIXTH_PSALM")
        compose.onNodeWithTag("observed_moment").assertTextEquals("Псалмы")
        assertNull(opened)
        tap("reading_help_open")
        assertEquals(WorshipKind.HOUR6 to ReadingClue.SIXTH_PSALM, opened)
    }
}
