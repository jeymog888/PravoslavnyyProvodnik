package ru.liturgyguide.ui

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.LocalDate

class ChurchSourceSummaryTest {
    @get:Rule val compose = createComposeRule()
    private val church = Parish("osm:way:42", "Храм святителя Николая", "Николая", "Москва",
        "Осенняя улица, 32 с1", "", "", "Europe/Moscow", "", "", "", "", emptyList(), "", "",
        55.76964415, 37.4061332)
    private fun row(provider: String = "public_index") = ScheduleSourceCandidate(
        selectedIdentity = ScheduleEntityIdentity.fingerprint(church), provider = provider,
        providerLabel = if (provider == "public_index") "Первый справочник" else "Второй справочник",
        providerObjectId = "42", name = church.name, address = church.address,
        sourceUrl = "https://parish.example/schedule/", evidenceUrl = "https://index.example/church/42",
        evidenceSha256 = "a".repeat(64), checkedAt = "2026-11-13T06:00:00Z",
        latitude = church.latitude!!, longitude = church.longitude!!, outcome = ScheduleIdentityOutcome.INSUFFICIENT,
        reason = "Проверьте название и адрес")
    private fun state(vararg rows: ScheduleSourceCandidate) = InternetScheduleState(church.id,
        InternetScheduleStatus.NO_WEBSITE, checkedAt = "2026-11-13T06:01:00Z",
        sourceCandidates = rows.toList(), candidateSearchIdentity = ScheduleEntityIdentity.fingerprint(church))

    private val first = row()
    private val second = row("second_index").copy(sourceUrl = "https://second.example/calendar")
    private val suggestions = state(first, second)
    private var schedule by mutableStateOf(suggestions)
    private val opened = mutableListOf<String>()
    private val confirmed = mutableListOf<String>()
    private var refreshes = 0

    private fun start(dark: Boolean = false) {
        compose.setContent {
            GuideTheme(dark) {
                ChurchScreen(listOf(church), church.id, LocalDate.of(2026, 11, 13),
                    onSelect = { _, done -> done(); ChurchSelectionResult.SELECTED },
                    onOpenUrl = { opened += it }, onBack = {}, showBack = false, searchQuery = "",
                    onSearchQueryChange = {}, internetSchedule = schedule, sourceReviewParish = church,
                    onRefreshSchedule = { refreshes++ }, onConfirmScheduleCandidate = { confirmed += it },
                    now = Instant.parse("2026-11-13T06:02:00Z"),
                    onOpenService = { fail() }, onReadChoice = { _, _, _ -> fail() },
                    onReadFromClue = { _, _, _, _ -> fail() }, onSaveReading = { _, _ -> fail(); false })
            }
        }
        compose.waitForIdle()
    }

    private fun reach(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("church_content").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
    }

    @Test fun anUncertainMatchDoesNotForceTheVisitorToChooseASite() {
        start()
        compose.onNodeWithTag("schedule_candidate_choices").assertDoesNotExist()
        compose.onNodeWithTag("church_service_time").assertDoesNotExist()
        reach("review_schedule_sources").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("church_schedule_empty").assertTextEquals("Время служб пока неизвестно")
        compose.onNodeWithTag("church_schedule_checked").assertTextEquals("Попытка обновления: 13 ноября 2026, 09:01:00")
        captureReadingScreen("94-visit-summary")
        reach("church_recognize_now").performClick()
        compose.onNodeWithTag("reading_help").assertIsDisplayed()
        compose.onNodeWithTag("reading_help_close").performClick()
        reach("refresh_schedule").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, refreshes)
            assertTrue(opened.isEmpty() && confirmed.isEmpty())
        }
    }

    @Test fun reviewingOpeningAndConfirmingAreThreeDifferentActions() {
        start()
        reach("review_schedule_sources").performClick()
        reach("open_candidate_${first.id}").performClick()
        compose.runOnIdle {
            assertEquals(listOf(first.sourceUrl), opened)
            assertTrue(confirmed.isEmpty())
        }
        reach("confirm_candidate_${first.id}").assertHeightIsAtLeast(56.dp)
        val source = compose.onNodeWithTag("schedule_candidate_url_${first.id}").assertTextEquals(first.sourceUrl)
        assertTrue(source.getUnclippedBoundsInRoot().bottom <=
            compose.onNodeWithTag("confirm_candidate_${first.id}").getUnclippedBoundsInRoot().top)
        captureReadingScreen("95-visit-review")
        reach("confirm_candidate_${first.id}").performClick()
        reach("hide_schedule_sources").performClick()
        reach("review_schedule_sources").assertIsEnabled()
        compose.onNodeWithTag("schedule_candidate_choices").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(first.id), confirmed); assertEquals(0, refreshes) }
    }

    @Test fun loadingDoesNotBlockHelpOrTakeThePersonAwayWhenItEnds() {
        schedule = InternetScheduleState(church.id, loading = true)
        start(dark = true)
        reach("refresh_schedule").assertIsNotEnabled()
        reach("schedule_loading_summary").assertTextEquals("Обновляем расписание")
        compose.onNodeWithText("Ищем расписание").assertDoesNotExist()
        captureReadingScreen("96-visit-checking")
        reach("church_recognize_now").performClick()
        compose.onNodeWithTag("reading_help").assertIsDisplayed()
        compose.runOnIdle { schedule = suggestions }
        compose.onNodeWithTag("reading_help").assertIsDisplayed()
        compose.onNodeWithTag("reading_help_close").performClick()
        reach("refresh_schedule").assertIsEnabled()
        reach("review_schedule_sources")
        compose.runOnIdle { assertEquals(0, refreshes); assertTrue(confirmed.isEmpty() && opened.isEmpty()) }
    }
}

/** Follow the real disclosure when coming from the tab. A direct review has already opened it. */
internal fun androidx.compose.ui.test.junit4.ComposeTestRule.openSourceReviewIfFolded() {
    val disclosure = hasTestTag("review_schedule_sources")
    onNodeWithTag("church_content").performScrollToNode(disclosure or hasTestTag("schedule_candidate_choices"))
    if (onAllNodes(disclosure).fetchSemanticsNodes().isNotEmpty()) {
        onNode(disclosure).performScrollTo().assertIsEnabled().performClick()
        waitForIdle()
    }
}
