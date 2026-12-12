package ru.liturgyguide.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.LocalDate

/** Fixed local days. Calendar navigation is a preview until the user applies a date. */
@RunWith(AndroidJUnit4::class)
class ParishCalendarFlowTest {
    @get:Rule val compose = createComposeRule()
    private val now = Instant.parse("2026-12-29T04:00:00Z")
    private val today = LocalDate.of(2026, 12, 29)
    private val url = "https://parish.example/schedule/"
    private val church = Parish("nikola", "Никольский храм", "Никольский храм", "Москва",
        "ул. Садовая, 7", "", "https://parish.example/", "Europe/Moscow", url, "", "", "", emptyList(), "", "")
    private val morning = ParishService("2026-12-29", "08:00", "Часы. Литургия", "service_block")
    private val evening = ParishService("2026-12-29", "17:00", "Вечерня", "service_block")
    private val future = ParishService("2027-01-01", "09:30", "Литургия", "liturgy")
    private val publication = SchedulePublication(church.id, church.timezone, church.website, url, now.toString(),
        listOf(evening, future, morning).map { InternetService(it.date, it.time, it.title, it.kind) })
    private val ready = InternetScheduleState(church.id, InternetScheduleStatus.READY, sourceUrl = url,
        checkedAt = now.toString(), publication = publication)
    private val opened = mutableListOf<ParishService>()

    private fun row(service: ParishService) = "calendar_" + agendaServiceTag(service)
    private fun visible(tag: String, container: String = "calendar_content"): SemanticsNodeInteraction {
        compose.onNodeWithTag(container).performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
    }
    private fun gridVisible() = compose.onAllNodesWithTag("calendar_grid").fetchSemanticsNodes().isNotEmpty()

    @Test fun serviceShowsMarkedDaysAndOpensTheExactOccurrenceAcrossTheYearWithoutChangingTheParentDay() {
        compose.setContent { GuideTheme(false) {
            TodayScreen(church.withInternetSchedule(ready, now), now, ready, null, null,
                onFindChurch = {}, onChurchDetails = {}, onOpenBook = { _, _, _ -> fail("An occurrence must retain its scope") },
                onResumeBook = {}, onRefresh = {}, onResumeLegacy = null, bottomBar = {},
                onOpenService = { opened += it })
        } }
        visible("today_day_calendar", "main_content").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("parish_calendar").assertIsDisplayed()
        if (gridVisible()) {
            compose.onNodeWithTag("calendar_day_2026-12-29").assertIsSelected()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 записи"))
            compose.onNodeWithTag("calendar_day_2026-12-30").assertIsNotSelected()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Нет записей"))
            compose.onNodeWithTag("calendar_next_month").performClick()
            compose.onNodeWithTag("calendar_day_2027-01-29").assertIsSelected()
            compose.onNodeWithTag("calendar_prev_month").performClick()
            compose.onNodeWithTag("calendar_day_2026-12-29").assertIsSelected()
        }
        visible(row(morning)).assertTextContains("Часы и литургия").assertHeightIsAtLeast(48.dp)
        compose.onNode(hasText(morning.title) and hasAnyAncestor(hasTestTag("parish_calendar"))).assertDoesNotExist()
        visible(row(evening)).assertTextContains("17:00")
        compose.onNodeWithTag("calendar_today").performClick()
        compose.waitForIdle()
        captureReadingScreen("89-calendar")
        if (gridVisible()) compose.onNodeWithTag("calendar_day_2026-12-30").performClick()
        else visible("calendar_next_day").performClick()
        visible("calendar_gap").assertTextContains("Это не значит, что служб не будет.", substring = true)
        val next = visible("calendar_nearest").assertTextContains("Посмотреть 1 января 2027")
            .assertTextContains("09:30 · Литургия")
        visible("calendar_apply").assertTextEquals("Выбрать 30 декабря")
        compose.onNodeWithTag(row(future)).assertDoesNotExist()
        captureReadingScreen("90-calendar-gap")
        next.performClick()
        visible(row(future)).assertTextContains("09:30").performClick()
        compose.onNodeWithTag("parish_calendar").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(future), opened) }
        visible("today_day_today", "main_content").assertIsSelected()
    }

    @Test fun enlargedChurchCalendarListsPublishedDaysAndAppliesOnlyAnExplicitSelection() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                GuideTheme(true) {
                    ChurchScreen(listOf(church.withInternetSchedule(ready, now)), church.id, today,
                        onSelect = { _, _ -> ChurchSelectionResult.FAILED }, onOpenUrl = {}, onBack = {},
                        internetSchedule = ready, now = now, searchQuery = "", onSearchQueryChange = {},
                        onOpenService = { opened += it }, onReadChoice = { _, _, _ -> fail() })
                }
            }
        }
        visible("schedule_calendar", "church_content").performClick()
        compose.onNodeWithTag("calendar_grid").assertDoesNotExist()
        visible("calendar_day_2027-01-01").assertHeightIsAtLeast(48.dp).assertTextContains("1 запись").performClick()
        val service = visible(row(future)).assertTextContains("Литургия").assertHeightIsAtLeast(48.dp)
        assertEquals("Перейти к тексту", service.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        compose.onNodeWithTag(row(future) + "_open", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("calendar_day_2027-01-01").assertDoesNotExist()
        compose.waitForIdle()
        captureReadingScreen("91-calendar-large")
        compose.onNodeWithTag("calendar_close").assertHeightIsAtLeast(48.dp).performClick()
        visible("schedule_today", "church_content").assertIsSelected()
        visible("schedule_calendar", "church_content").performClick()
        visible("calendar_day_2027-01-01").performClick()
        visible("calendar_apply").assertTextEquals("Выбрать 1 января 2027").assertHeightIsAtLeast(48.dp).performClick()
        visible("schedule_calendar", "church_content").assertIsSelected().assertTextContains("1 января 2027")
        visible("church_service_time", "church_content").assertTextEquals("09:30")
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    @Test fun revokedEditionCannotOpenAnOldRowEvenWhenItsCallbackWasAlreadyRead() {
        val state = mutableStateOf(ready)
        compose.setContent { GuideTheme(false) {
            ServiceDays(today, today, "test", { true }, church, state.value, now,
                onOpenService = { opened += it }) { fail() }
        } }
        compose.onNodeWithTag("test_calendar").performClick()
        val tap = requireNotNull(visible(row(morning)).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle { state.value = ready.copy(publicationRejected = true, publication = null) }
        compose.onNodeWithTag("calendar_changed").assertIsDisplayed()
        compose.onNodeWithTag(row(morning)).assertDoesNotExist()
        compose.runOnIdle { tap(); assertTrue(opened.isEmpty()) }
        compose.onNodeWithTag("calendar_reload").performClick()
        visible("calendar_notice").onChild().assertIsDisplayed().assertTextContains("Уточните время в храме", substring = true)
        compose.onNodeWithTag(row(morning)).assertDoesNotExist()
        compose.onNodeWithTag("calendar_close").performClick()
    }

    private fun tapOf(node: SemanticsNodeInteraction) =
        requireNotNull(node.fetchSemanticsNode().config[SemanticsActions.OnClick].action)

    @Test fun closeApplyAndManualPickerRevokeQueuedCalendarActionsInTheSameFrame() {
        val chosen = mutableListOf<LocalDate>()
        compose.setContent { GuideTheme(false) {
            ServiceDays(today, today, "test", { true }, church, ready, now,
                onOpenService = { opened += it }) { chosen += it }
        } }
        fun openCalendar() = compose.onNodeWithTag("test_calendar").performClick()
        openCalendar()
        val tap = tapOf(visible(row(morning)))
        val close = tapOf(compose.onNodeWithTag("calendar_close"))
        compose.runOnIdle {
            close()
            tap()
            assertTrue(opened.isEmpty())
        }
        compose.onNodeWithTag("parish_calendar").assertDoesNotExist()
        openCalendar()
        val nextTap = tapOf(visible(row(morning)))
        val apply = tapOf(visible("calendar_apply"))
        compose.runOnIdle {
            apply()
            nextTap()
            assertEquals(listOf(today), chosen)
            assertTrue(opened.isEmpty())
        }
        compose.onNodeWithTag("parish_calendar").assertDoesNotExist()
        openCalendar()
        val behindDialog = tapOf(visible(row(morning)))
        val pick = tapOf(visible("calendar_day"))
        compose.runOnIdle {
            pick()
            behindDialog()
            assertTrue(opened.isEmpty())
        }
        val confirm = tapOf(compose.onNodeWithTag("calendar_manual_confirm").assertTextEquals("Посмотреть"))
        compose.runOnIdle {
            confirm()
            behindDialog()
            assertEquals(listOf(today), chosen)
            assertTrue(opened.isEmpty())
        }
        visible("calendar_apply").assertTextEquals("Выбрать 29 декабря").performClick()
        compose.runOnIdle { assertEquals(listOf(today, today), chosen) }
        compose.onNodeWithTag("parish_calendar").assertDoesNotExist()
    }

    @Test fun revisitingTheSameDayNeverReactivatesOldReadPreviewOrApplyActions() {
        val chosen = mutableListOf<LocalDate>()
        compose.setContent { GuideTheme(false) {
            ServiceDays(today, today, "test", { true }, church, ready, now,
                onOpenService = { opened += it }) { chosen += it }
        } }
        compose.onNodeWithTag("test_calendar").performClick()
        val oldRead = tapOf(visible(row(morning)))
        val oldApply = tapOf(visible("calendar_apply"))
        visible("calendar_next_day").performClick()
        val oldPreview = tapOf(visible("calendar_nearest"))
        visible("calendar_prev_day").performClick()
        visible(row(morning)).assertExists()
        compose.runOnIdle {
            oldApply()
            oldRead()
            assertTrue(chosen.isEmpty())
            assertTrue(opened.isEmpty())
        }
        visible("calendar_next_day").performClick()
        compose.runOnIdle { oldPreview() }
        visible("calendar_apply").assertTextEquals("Выбрать 30 декабря")
        visible("calendar_nearest").performClick()
        visible(row(future)).performClick()
        compose.runOnIdle {
            assertTrue(chosen.isEmpty())
            assertEquals(listOf(future), opened)
        }
    }

    @Test fun incompletePublicationPreviewsOneKnownDayAndPreservesTheFullSourceLineAtDoubleSize() {
        val long = future.copy(title = "Божественная литургия в нижнем храме в честь Рождества Христова")
        val event = InternetService(long.date, long.time, long.title, long.kind)
        val partial = ready.copy(publication = publication.copy(knownPartial = true, events = listOf(event, event)))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                GuideTheme(true) {
                    ServiceDays(today, today, "test", { true }, church, partial, now,
                        onOpenService = { opened += it }) { fail("Preview must not change the page date") }
                }
            }
        }
        compose.onNodeWithTag("test_calendar").performClick()
        visible("calendar_notice").onChild().assertTextContains("Часть записей не удалось прочитать.")
        visible("calendar_gap").assertTextContains("Это не значит, что служб не будет.", substring = true)
        visible("calendar_apply").assertTextEquals("Выбрать 29 декабря")
        compose.onNodeWithTag("calendar_day_2027-01-01").assertDoesNotExist()
        visible("calendar_nearest").assertTextContains("Посмотреть 1 января 2027")
            .assertTextContains("09:30 · Литургия").performClick()
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        val service = visible(row(long)).assertTextContains(long.title)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(long.title) and hasAnyAncestor(hasTestTag(row(long))), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        assertFalse(layouts.single().hasVisualOverflow)
        assertEquals(2f, layouts.single().layoutInput.density.fontScale, .001f)
        service.performClick()
        compose.runOnIdle { assertEquals(listOf(long), opened) }
    }

    @Test fun noPublishedDaysAllowsChoosingADateWithoutSuggestingAnOccurrence() {
        val chosen = mutableListOf<LocalDate>()
        compose.setContent { GuideTheme(false) {
            ServiceDays(today, today, "test", { true }, church, null, now,
                onOpenService = { fail("There is no service to open") }) { chosen += it }
        } }
        compose.onNodeWithTag("test_calendar").performClick()
        visible("calendar_next_day").performClick()
        visible("calendar_notice").onChild().assertTextContains("Расписание пока не найдено.", substring = true)
        compose.onNodeWithTag("calendar_nearest").assertDoesNotExist()
        compose.onNodeWithTag("calendar_gap").assertDoesNotExist()
        val apply = tapOf(visible("calendar_apply").assertTextEquals("Выбрать 30 декабря"))
        compose.runOnIdle {
            apply()
            apply()
            assertEquals(listOf(today.plusDays(1)), chosen)
        }
    }

    @Test fun closingTheAgendaAlsoRevokesItsSourceAndServiceBeforeDisposal() {
        val urls = mutableListOf<String>()
        compose.setContent { GuideTheme(false) {
            ScheduleAgendaEntry(church, ready, now, onOpenService = { opened += it },
                onOpenUrl = { urls += it }, onInteraction = { true })
        } }
        compose.onNodeWithTag("church_agenda_open").performClick()
        val source = tapOf(visible("schedule_agenda_source", "schedule_agenda_list"))
        val read = tapOf(visible(agendaServiceTag(morning), "schedule_agenda_list"))
        val close = tapOf(compose.onNodeWithTag("schedule_agenda_close"))
        compose.runOnIdle {
            close()
            source()
            read()
            assertTrue(urls.isEmpty())
            assertTrue(opened.isEmpty())
        }
        compose.onNodeWithTag("schedule_agenda").assertDoesNotExist()
        compose.onNodeWithTag("church_agenda_open").performClick()
        visible(agendaServiceTag(morning), "schedule_agenda_list").performClick()
        compose.runOnIdle { assertEquals(listOf(morning), opened) }
    }

    @Test fun manualPickingCanBeCancelledAndReopenedAfterRecreationWithoutCommittingThePreview() {
        val chosen = mutableListOf<LocalDate>()
        val restorer = StateRestorationTester(compose)
        restorer.setContent { GuideTheme(false) {
            ServiceDays(today, today, "sample", { true }, church, ready, now) { chosen += it }
        } }
        compose.onNodeWithTag("sample_calendar").performClick()
        visible("calendar_next_day").performClick()
        restorer.emulateSavedInstanceStateRestore()
        visible("calendar_gap").assertExists()
        visible("calendar_day").performClick()
        compose.onNodeWithTag("calendar_manual_cancel").performClick()
        compose.runOnIdle { assertTrue(chosen.isEmpty()) }
        visible("calendar_day").performClick()
        compose.onNodeWithTag("calendar_manual_confirm").assertTextEquals("Посмотреть").performClick()
        visible("calendar_gap").assertExists()
        compose.runOnIdle { assertTrue(chosen.isEmpty()) }
        visible("calendar_apply").assertTextEquals("Выбрать 30 декабря").performClick()
        compose.runOnIdle { assertEquals(listOf(today.plusDays(1)), chosen) }
        compose.onNodeWithTag("parish_calendar").assertDoesNotExist()
    }
}
