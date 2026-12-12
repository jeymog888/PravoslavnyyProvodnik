package ru.liturgyguide.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.PersonalReading
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ChurchVisitFlowTest {
    @get:Rule val compose = createComposeRule()
    private val date = LocalDate.of(2026, 12, 12)
    private val url = "https://parish.example/"
    private val base = Parish("nikola", "Никольский храм", "Никольский храм", "Тверь",
        "ул. Садовая, 7", "+7 (4822) 00-00-11", url, "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val selected = mutableStateOf(base)
    private val opened = mutableListOf<String>()
    private val calls = AtomicInteger()
    private val saved = AtomicInteger()
    private val favorite = mutableStateOf(false)
    private val hours = "Храм открыт ежедневно с 7 до 22 часов"
    private val site = ScheduleTransport { request ->
        calls.incrementAndGet()
        val text = when (request) {
            url -> """<h1>Никольский храм</h1><a href="/past">История храма</a><a href="/contacts">Контакты</a>"""
            url + "contacts" -> """<p>$hours</p><p>Вход в храм со стороны сада</p>
                <p>Вход в храм оборудован пандусом</p>
                <p>Телефон для уточнения расписания: 8 (4822) 000-011</p>"""
            else -> error("Unexpected navigation")
        }
        ScheduleResponse(request, text.toByteArray(), "text/html; charset=UTF-8")
    }
    private fun start(large: Boolean = false, client: ScheduleTransport = site,
        schedule: InternetScheduleState? = null, plans: List<PersonalReading> = emptyList(),
        onClue: ((LocalDate, WorshipKind, Boolean, ReadingClue) -> Unit)? = null) {
        compose.setContent {
            val p = selected.value
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (large) 2f else 1f)) {
                GuideTheme(large) {
                    Box(if (large) Modifier.widthIn(max = 320.dp) else Modifier) {
                        ChurchScreen(listOf(p), p.id, date, { _, done -> done(); ChurchSelectionResult.SELECTED },
                            { opened += it }, {}, showBack = false, searchQuery = "", onSearchQueryChange = {},
                            internetSchedule = schedule ?: InternetScheduleState(p.id, InternetScheduleStatus.UNSUPPORTED,
                                website = p.website, configuredWebsite = p.website),
                            personalReadings = plans, onReadFromClue = onClue,
                            onToggleFavorite = { favorite.value = !favorite.value },
                            favorites = if (favorite.value) setOf(p.id) else emptySet(),
                            onRefreshSchedule = {}, onSetScheduleSource = {}, onReadChoice = { _,_,_ -> fail() },
                            onReadLiturgy = {}, onReadServiceText = { _,_ -> }, onOpenService = {},
                            onSaveReading = { _,_ -> saved.incrementAndGet(); true },
                            onSaveStart = { saved.incrementAndGet(); true },
                            now = Instant.parse("2026-12-12T05:30:00Z"), visitTransport = client)
                    }
                }
            }
        }
        compose.waitForIdle()
    }
    private fun page(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("church_content").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
    }
    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }
    private fun ready(tag: String) {
        compose.waitUntil(10000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun siteReadIsExplicitAndFactualHoursStayOutsideTheSchedule() {
        start()
        compose.onNodeWithTag("church_schedule_empty").assertIsDisplayed()
        captureReadingScreen("53-visit-day")
        page("church_suggestion_status")
        compose.onNodeWithText("Возможная служба").assertIsDisplayed()
        compose.onNodeWithTag("church_service_time").assertDoesNotExist()
        page("church_visit").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        captureReadingScreen("54-visit")
        compose.onNodeWithTag("visit_favorite")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Не в избранном"))
        tap("visit_favorite")
        compose.onNodeWithTag("visit_favorite")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "В избранном"))
        val dial = compose.onNodeWithTag("visit_call").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("Открыть набор номера", dial.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        compose.runOnIdle { assertTrue(favorite.value); assertTrue(opened.isEmpty()); assertEquals(0, calls.get()) }
        tap("visit_map")
        tap("visit_call")
        tap("visit_find")
        ready("visit_proof_0")
        compose.onNodeWithText(hours).assertIsDisplayed()
        captureReadingScreen("55-visit-site")
        tap("visit_proof_0")
        tap("visit_link_HISTORY")
        compose.onNodeWithTag("visit_back").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        tap("visit_find")
        compose.onNodeWithTag("visit_close").assertIsDisplayed().performClick()
        compose.onNodeWithTag("church_service_time").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(2, calls.get())
            assertEquals(4, opened.size)
            assertTrue(opened.first().startsWith("geo:"))
            assertEquals(listOf("tel:+74822000011", url + "contacts", url + "past"), opened.drop(1))
            assertEquals(0, saved.get())
        }
    }

    @Test fun disputedDayKeepsOneStatusTheExactAttemptAndWaysToCheck() {
        val parish = base.copy(name = "Елисаветинский храм в Опалихе", shortName = "Елисаветинский храм",
            city = "Красногорск, Опалиха", address = "Московская область, Красногорск, мкр. Опалиха, ул. Пушкина, 2")
        selected.value = parish
        start(schedule = InternetScheduleState(parish.id, InternetScheduleStatus.UNSUPPORTED, website = url,
            sourceUrl = url, checkedAt = "2026-12-12T05:10:19Z", publicationRejected = true))
        compose.onNodeWithText(parish.address).assertIsDisplayed()
        compose.onNodeWithTag("church_schedule_empty").assertIsDisplayed().assertTextEquals("Время служб нужно уточнить")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithTag("refresh_schedule").assertIsDisplayed().assertIsEnabled().assertHeightIsAtLeast(48.dp)
            .assertTextEquals("Обновить")
        compose.onNodeWithTag("church_clarify").assertIsDisplayed().assertTextEquals("Где узнать время")
        compose.onNodeWithTag("church_recognize_now").assertIsDisplayed()
        captureReadingScreen("85-church-disputed")
        page("church_schedule_checked").assertTextEquals("Попытка обновления: 12 декабря 2026, 08:10:19")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNode(hasText("Расписание не подтверждено источником", substring = true) and
            hasAnyAncestor(hasTestTag("church_schedule_card"))).assertDoesNotExist()
        compose.onNodeWithTag("church_service_time").assertDoesNotExist()
        page("church_clarify").performClick()
        compose.onNodeWithTag("clarify_source").assertTextContains("Источник расписания")
        compose.onNodeWithTag("clarify_website").assertDoesNotExist()
        tap("clarify_phone")
        tap("clarify_close")
        page("church_recognize_now").performClick()
        compose.onNodeWithTag("reading_help").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf("tel:+74822000011"), opened)
            assertEquals(0, calls.get())
            assertEquals(0, saved.get())
        }
    }

    @Test fun todayOffersCluesTomorrowGoesDirectlyToTimeWithoutWriting() {
        start()
        compose.onNodeWithTag("church_recognize_now").assertIsDisplayed()
        page("church_clarify").performClick()
        compose.onNodeWithTag("clarify_now").assertIsDisplayed()
        captureReadingScreen("56-check-time")
        tap("clarify_phone")
        tap("clarify_close")
        page("schedule_tomorrow").performClick()
        compose.onNodeWithTag("church_recognize_now").assertDoesNotExist()
        page("church_clarify").performClick()
        compose.onNodeWithTag("clarify_now").assertDoesNotExist()
        compose.onNodeWithTag("church_local_schedule_import").assertExists()
        tap("clarify_time")
        compose.onNodeWithTag("reading_help_known_time").assertIsDisplayed()
        compose.onNode(hasText("13 декабря", substring = true) and hasAnyAncestor(hasTestTag("reading_help"))).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf("tel:+74822000011"), opened)
            assertEquals(0, calls.get())
            assertEquals(0, saved.get())
        }
    }

    @Test fun publishedMorningIsReachableOnTheFirstScreen() {
        selected.value = base.copy(scheduleValidFrom = date.toString(), scheduleValidUntil = date.toString(),
            schedule = listOf(ParishService(date.toString(), "08:00", "Часы. Литургия", "service_block"),
                ParishService(date.toString(), "17:00", "Всенощное бдение", "vigil")))
        start()
        compose.onNodeWithTag("church_service_time").assertTextEquals("08:00").assertIsDisplayed()
        compose.onNodeWithTag("church_suggestion_status").assertDoesNotExist()
        compose.onNodeWithTag("church_open_service").assertIsDisplayed()
        captureReadingScreen("57-visit-schedule")
        page("church_recognize_now").performClick()
        compose.onNodeWithTag("reading_help").assertIsDisplayed()
        tap("reading_help_close")
        page("church_clarify").performClick()
        tap("clarify_now")
        compose.onNodeWithTag("reading_help").assertIsDisplayed()
    }

    @Test fun imageAndRussianParishPageHaveSeparateLabelsAndExactDestinations() {
        val website = "https://xn----7sbbgncsdakjgxi3cgfp8d.xn--p1ai/"
        val poster = "https://static.tildacdn.com/abc/1.jpg?key=a%26b"
        val parent = website + "schedule"
        val p = base.copy(name = "Елисаветинский храм в Опалихе", shortName = "Елисаветинский храм",
            city = "Красногорск", address = "Опалиха, ул. Пушкина, 2", website = website, phone = "")
        selected.value = p
        val publication = SchedulePublication(p.id, p.timezone, website, poster, "2026-12-12T05:10:00Z",
            listOf(InternetService(date.toString(), "08:00", "Литургия", "liturgy")),
            documentFormat = "image", linkedFrom = parent)
        start(schedule = InternetScheduleState(p.id, InternetScheduleStatus.READY, website = website,
            configuredWebsite = website, sourceUrl = poster, publication = publication))
        page("church_visit").performClick()
        compose.onNodeWithTag("visit_website").assertTextContains("Сайт прихода")
            .assertTextContains("елисаветинский-храм.рф").performClick()
        compose.onNodeWithTag("visit_close").assertIsDisplayed().performClick()
        page("church_clarify").performClick()
        compose.onNodeWithTag("clarify_source").assertTextContains("Оригинал афиши")
            .assertTextContains("static.tildacdn.com").assertIsDisplayed()
        compose.onNodeWithTag("clarify_page").assertTextContains("Страница расписания")
            .assertTextContains("елисаветинский-храм.рф").assertIsDisplayed()
        captureReadingScreen("59-visit-source")
        tap("clarify_source")
        tap("clarify_page")
        compose.runOnIdle {
            assertEquals(listOf(website, poster, parent), opened)
            assertEquals(0, calls.get())
        }
    }

    @Test fun aLargeTextVisitorCanRecognizeAnObjectWithoutEditingTodaysPlan() {
        val plan = PersonalReading(base.id, date.toString(), WorshipKind.VIGIL, "17:00")
        val clues = mutableListOf<ReadingClue>()
        start(large = true, plans = listOf(plan)) { day, kind, _, clue ->
            assertEquals(date, day)
            assertEquals(WorshipKind.LITURGY, kind)
            clues += clue
        }
        page("church_recognize_now").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("reading_help_time").assertDoesNotExist()
        tap("observe_PROCESSION")
        tap("observe_CARRIED_BOOK")
        tap("observed_LITTLE_ENTRANCE")
        compose.onNodeWithTag("reading_help_remember").assertDoesNotExist()
        tap("reading_help_back")
        tap("observed_LITTLE_ENTRANCE")
        tap("reading_help_open")
        page("personal_start_summary").assertTextContains("17:00", substring = true)
        compose.runOnIdle {
            assertEquals(listOf(ReadingClue.LITTLE_ENTRANCE), clues)
            assertEquals(0, saved.get())
            assertEquals(0, calls.get())
        }
    }

    @Test fun aUsualTimeHasAnOriginalAndDoesNotConfirmTheDay() {
        start(client = ScheduleTransport { request ->
            val page = """<h1>Никольский храм</h1><ul>
                <li>Расписание богослужений (общее кратко):Богослужения в храме совершаются ежедневно.
                Вечернее богослужение начинается в 17:00. Литургия в будни в 7:30, в субботу и воскресенье в 8:00.
                Храм открыт ежедневно с 7:00 до 19:00. Начало исповеди - 7:00.</li></ul>"""
            ScheduleResponse(request, page.toByteArray(), "text/html; charset=UTF-8")
        })
        page("church_visit").performClick()
        tap("visit_find")
        ready("visit_proof_0")
        compose.onNodeWithText("Обычное время литургии").assertIsDisplayed()
        compose.onNodeWithText("В будни в 07:30, в выходные в 08:00").assertIsDisplayed()
        compose.onNodeWithText("Храм открыт ежедневно с 7:00 до 19:00").assertIsDisplayed()
        captureReadingScreen("62-visit-usual")
        tap("visit_proof_0")
        compose.onNodeWithTag("visit_close").assertIsDisplayed().performClick()
        compose.onNodeWithTag("church_service_time").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(url), opened)
            assertEquals(0, saved.get())
        }
    }

    @Test fun retryAndCloseAreReachableInLargeDarkText() {
        val attempts = AtomicInteger()
        start(large = true, client = ScheduleTransport { request ->
            if (attempts.incrementAndGet() == 1) throw java.io.IOException()
            site.fetch(request)
        })
        page("church_visit").performClick()
        tap("visit_find")
        ready("visit_retry")
        tap("visit_retry")
        ready("visit_proof_0")
        compose.onNodeWithText(hours).performScrollTo().assertIsDisplayed()
        captureReadingScreen("58-visit-large")
        compose.onNodeWithTag("visit_close").assertHeightIsAtLeast(48.dp).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(3, attempts.get()) }
    }

    @Test fun changingParishCancelsAnyRequestAndDropsThePreviousContactCard() {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        start(client = ScheduleTransport {
            started.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        })
        page("church_visit").performClick()
        tap("visit_find")
        compose.waitUntil(5000) { started.isCompleted }
        compose.runOnIdle { selected.value = base.copy(id = "new", website = "", phone = "", address = "Аллея, 9") }
        compose.waitUntil(5000) { stopped.isCompleted }
        compose.onNodeWithTag("visit_scroll").assertDoesNotExist()
        page("church_visit").performClick()
        compose.onNodeWithTag("visit_call").assertDoesNotExist()
        compose.onNodeWithTag("visit_find").assertDoesNotExist()
        compose.onNodeWithTag("visit_website").assertDoesNotExist()
    }
}
