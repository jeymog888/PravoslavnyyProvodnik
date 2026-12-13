package ru.liturgyguide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class TodayArrivalPriorityTest {
    @get:Rule val compose = createComposeRule()
    private val now = Instant.parse("2026-11-13T06:00:00Z")
    private val church = Parish("osm:way:42", "Храм святителя Николая", "Никольский храм", "Москва",
        "Осенняя улица, 32 с1", "", "", "Europe/Moscow", "", "", "", "", emptyList(), "", "",
        55.76964415, 37.4061332)
    private val source = "https://parish.example/schedule/"
    private val alternative = ScheduleSourceCandidate(selectedIdentity = ScheduleEntityIdentity.fingerprint(church),
        provider = "public_index", providerLabel = "Справочник", providerObjectId = "42",
        name = church.name, address = church.address, sourceUrl = "https://another.example/",
        evidenceUrl = "https://index.example/church/42", evidenceSha256 = "a".repeat(64), checkedAt = now.toString(),
        latitude = church.latitude!!, longitude = church.longitude!!, outcome = ScheduleIdentityOutcome.INSUFFICIENT,
        reason = "Проверьте название и адрес")
    private val failed = InternetScheduleState(church.id, InternetScheduleStatus.UNAVAILABLE,
        website = source, sourceUrl = source, customSource = source, checkedAt = now.toString(),
        sourceCandidates = listOf(alternative), candidateSearchIdentity = alternative.selectedIdentity)
    private val state = mutableStateOf(failed)
    private val opened = mutableListOf<Triple<LocalDate, WorshipKind, ReadingClue>>()
    private var sources = 0
    private var reviews = 0
    private var retries = 0

    private fun launch(large: Boolean = false) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (large) 2f else 1f)) {
                GuideTheme(large) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.TopCenter) {
                        Box(if (large) Modifier.widthIn(max = 320.dp) else Modifier) {
                            TodayScreen(church, now, state.value, ScheduleImportProgress(church.id, ScheduleImportPhase.FINDING_SITE),
                                lastBook = null, onFindChurch = {}, onChurchDetails = { fail("Unexpected navigation") },
                                onOpenBook = { _, _, _ -> fail("An observation must carry its clue") }, onResumeBook = {},
                                onRefresh = { retries++ }, onResumeLegacy = null,
                                bottomBar = { GuideBottomBar("home", {}, {}, {}) }, onToggleDark = {},
                                onOpenScheduleSource = { sources++ }, onReviewScheduleSources = { reviews++ },
                                onSetScheduleSource = { fail("No automatic site approval") },
                                onReadFromClue = { day, kind, _, clue -> opened += Triple(day, kind, clue) })
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun show(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
    }

    private fun publishAtNine() {
        val publication = SchedulePublication(church.id, church.timezone, "https://parish.example/", source, now.toString(),
            listOf(InternetService("2026-11-13", "09:00", "Литургия", "liturgy")))
        compose.runOnIdle {
            state.value = InternetScheduleState(church.id, InternetScheduleStatus.READY, website = "https://parish.example/",
                sourceUrl = source, checkedAt = now.toString(), publication = publication)
        }
        compose.waitForIdle()
    }

    @Test fun firstTouchCanFinishWhenTheScheduleAppearsBeforeLift() {
        state.value = InternetScheduleState(church.id, loading = true)
        launch()
        val ask = compose.onNodeWithTag("today_correct_service").assertIsDisplayed()
        val initial = ask.getUnclippedBoundsInRoot()
        val identity = ask.fetchSemanticsNode().id
        ask.performTouchInput { down(center) }
        publishAtNine()
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        compose.onNodeWithTag("reading_help_close").assertIsDisplayed().performClick()
        ask.assertIsDisplayed()
        assertEquals(identity, ask.fetchSemanticsNode().id)
        assertEquals(initial, ask.getUnclippedBoundsInRoot())
        captureReadingScreen("100-first-touch")
        show("today_service_time").assertTextEquals("09:00")
        compose.onNodeWithTag("main_content").performScrollToIndex(0)
        show("today_day_tomorrow").performClick()
        compose.onNodeWithTag("today_late_schedule").assertDoesNotExist()
        assertTrue(opened.isEmpty())
    }

    @Test fun arrivalWithoutInteractionPrioritisesThePublishedService() {
        state.value = InternetScheduleState(church.id, loading = true)
        launch()
        compose.onNodeWithTag("today_correct_service").assertIsDisplayed()
        publishAtNine()
        compose.onNodeWithText("Узнать службу").assertDoesNotExist()
        compose.onNodeWithTag("open_service_book").assertIsDisplayed()
        compose.onNodeWithTag("today_late_schedule").assertDoesNotExist()
        compose.onNodeWithTag("today_service_time").assertIsDisplayed().assertTextEquals("09:00")
        compose.onNodeWithText("Сохранённое расписание").assertIsDisplayed()
        compose.onNodeWithTag("today_service_relation").assertTextEquals("Время могло измениться. Сверьтесь с храмом.")
        captureReadingScreen("101-no-touch")
    }

    @Test fun datedServiceKeepsTheObservationButtonButReplacesTheWeeklyHours() {
        val regular = RegularScheduleSnapshot(ScheduleEntityIdentity.fingerprint(church), church.timezone,
            "https://parish.example/", source, now.toString(), listOf("Ежедневно — 17:00 Вечернее богослужение."))
        state.value = InternetScheduleState(church.id, regularSchedule = regular, loading = true)
        launch()
        val ask = compose.onNodeWithTag("today_correct_service").assertIsDisplayed().assertTextEquals("Узнать службу")
        compose.onNodeWithTag("today_regular").assertIsDisplayed()
        val initial = ask.getUnclippedBoundsInRoot()
        val identity = ask.fetchSemanticsNode().id
        ask.performTouchInput { down(center) }
        publishAtNine()
        compose.onRoot().performTouchInput { up() }
        compose.onNodeWithTag("reading_help_close").assertIsDisplayed().performClick()
        ask.assertIsDisplayed()
        assertEquals(identity, ask.fetchSemanticsNode().id)
        assertEquals(initial, ask.getUnclippedBoundsInRoot())
        compose.onNodeWithTag("today_regular").assertDoesNotExist()
        compose.onNodeWithText("17:00", substring = true).assertDoesNotExist()
        show("today_service_time").assertTextEquals("09:00")
        assertTrue(opened.isEmpty())
    }

    @Test fun anObservationBeatsTheMorningGuessAndSurvivesAFailedLookup() {
        state.value = InternetScheduleState(church.id, loading = true)
        launch()
        val progress = compose.onNodeWithTag("today_schedule_loading").assertIsDisplayed()
            .assertTextEquals("Ищем сайт храма")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        val ask = compose.onNodeWithTag("today_correct_service").assertIsDisplayed().assertIsEnabled()
            .assertTextEquals("Узнать службу").assertHeightIsAtLeast(56.dp)
        assertTrue(progress.getUnclippedBoundsInRoot().bottom <= ask.getUnclippedBoundsInRoot().top)
        val guess = compose.onNodeWithTag("today_reading_suggestion").assertTextEquals("Литургия")
        assertTrue(ask.getUnclippedBoundsInRoot().bottom <= guess.getUnclippedBoundsInRoot().top)
        compose.onAllNodesWithTag("today_correct_service").assertCountEquals(1)
        captureReadingScreen("97-assist-loading")
        ask.performClick()
        compose.onNodeWithTag("observe_SONG").performScrollTo().performClick()
        compose.runOnIdle { state.value = failed }
        compose.onNodeWithTag("observed_QUIET_LIGHT").performScrollTo().performClick()
        compose.onNodeWithTag("reading_help_result").assertTextEquals("Вечерня")
        compose.onNodeWithTag("reading_help_open").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple(LocalDate.of(2026, 11, 13), WorshipKind.VESPERS, ReadingClue.QUIET_LIGHT)), opened)
            assertEquals(0, sources + reviews + retries)
        }
        show("today_schedule_status").assertTextEquals("Не удалось обновить расписание")
        compose.onNodeWithTag("today_schedule_loading").assertDoesNotExist()
        show("today_day_calendar").performClick()
        compose.onNodeWithTag("calendar_close").assertIsDisplayed().performClick()
        show("today_day_today").assertIsSelected()
    }

    @Test fun anAlternativeDoesNotHideTheFailedSourceOrBecomeItsRetry() {
        launch()
        show("today_schedule_empty").assertTextEquals("Расписание пока не найдено")
        val host = show("today_source_host").assertTextEquals("parish.example")
        show("today_schedule_checked").assertTextEquals("Обновление не удалось\nПопытка обновления: 13 ноября 2026, 09:00:00")
        val refresh = compose.onNodeWithTag("today_refresh_schedule")
        val site = compose.onNodeWithTag("today_schedule_source")
        val review = show("today_review_schedule_sources").assertHeightIsAtLeast(48.dp)
            .assertTextEquals("Посмотреть другие сайты")
        assertTrue(host.getUnclippedBoundsInRoot().bottom <= refresh.getUnclippedBoundsInRoot().top)
        assertTrue(site.getUnclippedBoundsInRoot().bottom <= review.getUnclippedBoundsInRoot().top)
        captureReadingScreen("98-assist-source")
        val oldReview = requireNotNull(review.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        show("today_schedule_source").performClick()
        compose.runOnIdle {
            assertEquals(1, sources)
            assertEquals(0, retries + reviews)
        }
        show("today_refresh_schedule").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(0, reviews)
        }
        show("today_review_schedule_sources").performClick()
        compose.runOnIdle {
            assertEquals(1, reviews)
            state.value = failed.copy(parishId = "another")
        }
        show("today_schedule_empty")
        compose.onNodeWithTag("today_review_schedule_sources").assertDoesNotExist()
        compose.runOnIdle {
            oldReview()
            assertEquals(1, reviews)
        }
    }

    @Test fun aBlockedChangeDoesNotOfferAConfirmationShortcutAtDoubleType() {
        state.value = failed.copy(sourceChangeBlock = ScheduleSourceChangeBlock.CONFLICT,
            sourceNeedsVerification = true)
        launch(large = true)
        show("today_correct_service").assertIsEnabled().assertHeightIsAtLeast(56.dp).performClick()
        compose.onNodeWithTag("reading_help_close").performScrollTo().performClick()
        val notice = show("schedule_source_change_blocked").assertTextContains("Этот сайт не подходит", substring = true)
        compose.onNodeWithTag("today_schedule_source_choice").assertDoesNotExist()
        compose.onNodeWithTag("today_schedule_empty").assertTextEquals("Нужно уточнить расписание")
        assertTrue(notice.getUnclippedBoundsInRoot().bottom <
            compose.onNodeWithTag("today_review_schedule_sources").getUnclippedBoundsInRoot().top)
        assertTrue(compose.onNodeWithTag("today_review_schedule_sources").getUnclippedBoundsInRoot().bottom <=
            compose.onNodeWithTag("today_schedule_empty").getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Можно проверить на сайте", substring = true).assertDoesNotExist()
        captureReadingScreen("99-assist-conflict")
        show("today_review_schedule_sources").assertIsEnabled()
        compose.runOnIdle {
            assertTrue(opened.isEmpty())
            assertEquals(0, reviews + retries + sources)
        }
    }
}
