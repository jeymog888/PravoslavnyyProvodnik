package ru.liturgyguide.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.pressKey
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.ParishRepository
import ru.liturgyguide.service.schedule.ScheduleResponse
import ru.liturgyguide.service.schedule.ScheduleTransport
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ParishStoryFlowTest {
    @get:Rule val compose = createComposeRule()
    private val sample = Parish("local", "Церковь Николая Чудотворца", "Никольский храм", "Тверь",
        "ул. Садовая, 7", "+7 (4822) 00-00-11", "", "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val selected = mutableStateOf(sample)
    private val opened = mutableListOf<String>()
    private val calls = AtomicInteger()

    private fun start(largeNight: Boolean = false) {
        val transport = ScheduleTransport { url ->
            calls.incrementAndGet()
            val html = "<h1>Никольский храм</h1><p>Храм открыт ежедневно с 7 до 22 часов</p>"
            ScheduleResponse(url, html.toByteArray(), "text/html; charset=UTF-8")
        }
        compose.setContent {
            val p = selected.value
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (largeNight) 2f else 1f)) {
                GuideTheme(largeNight) {
                    ChurchScreen(listOf(p), p.id, LocalDate.of(2026, 12, 12),
                        { _, _ -> ChurchSelectionResult.FAILED }, { opened += it }, {}, showBack = false,
                        searchQuery = "", onSearchQueryChange = {}, now = Instant.parse("2026-12-12T05:30:00Z"),
                        onReadChoice = { _, _, _ -> fail("A story must not start a service") },
                        onSaveReading = { _, _ -> error("A story must not modify the reading") },
                        onRefreshSchedule = { fail("Unexpected refresh") }, visitTransport = transport)
                }
            }
        }
        enter()
    }

    private fun enter() {
        compose.onNodeWithTag("church_content").performScrollToNode(hasTestTag("church_visit"))
        tap("church_visit")
    }

    private fun tap(tag: String) {
        val node = compose.onNodeWithTag(tag)
        if (tag != "visit_back" && tag != "visit_close") node.performScrollTo()
        node.assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
    }

    @Test fun changingTheBuildingDropsTheOldStoryEvenWithTheSameWebsite() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val directory = assets.open("churches.json").bufferedReader().use { ParishRepository(it.readText()) }
            .directory.churches.associateBy { it.id }
        selected.value = directory.getValue("sretensky_old")
        start()
        tap("visit_story")
        compose.onNodeWithTag("visit_story_title").assertTextEquals("Встреча Владимирской иконы")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertIsDisplayed()
        compose.onNodeWithTag("visit_story_text").assertTextContains("1679", substring = true)
        compose.onNodeWithTag("visit_story_by_name").assertDoesNotExist()
        captureReadingScreen("92-parish-story")
        val link = compose.onNodeWithTag("visit_story_source_0")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("Открыть в другом приложении", link.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        tap("visit_story_source_0")
        compose.runOnIdle {
            assertEquals(listOf("https://monastery.ru/monastyr/khramy-obiteli/"), opened)
            selected.value = directory.getValue("sretensky_new")
        }
        compose.onNodeWithTag("church_visit_sheet").assertDoesNotExist()
        enter()
        tap("visit_story")
        compose.onNodeWithTag("visit_story_text").assertTextContains("2017", substring = true)
        compose.onNodeWithText("1679", substring = true).assertDoesNotExist()
        tap("visit_close")
        compose.onNodeWithTag("visit_story_title").assertDoesNotExist()
        assertEquals(0, calls.get())
    }

    @Test fun nameAloneOffersAnOfflineExplanationAtDoubleTypeAndBackRestoresContacts() {
        start(largeNight = true)
        compose.onNodeWithTag("visit_find").assertDoesNotExist()
        compose.onNodeWithTag("visit_story").assertTextContains("Что означает название")
        tap("visit_story")
        compose.onNodeWithTag("visit_story_title").assertTextEquals("Николай Чудотворец").assertIsDisplayed()
        compose.onNodeWithTag("visit_story_by_name").assertExists()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("visit_story_text", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(2f, layouts.single().layoutInput.density.fontScale, .01f)
        assertFalse(layouts.single().hasVisualOverflow)
        captureReadingScreen("93-parish-name-large")
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        tap("visit_story_source_0")
        tap("visit_back")
        compose.onNodeWithTag("visit_story_title").assertDoesNotExist()
        tap("visit_call")
        tap("visit_close")
        compose.runOnIdle {
            assertEquals(listOf("https://azbyka.ru/days/sv-nikolaj-mirlikijskij", "tel:+74822000011"), opened)
            assertEquals(0, calls.get())
        }
    }

    @Test fun uncertainNameOffersAGeneralClueAndOnlyVisitLookupRequestsTheSite() {
        selected.value = sample.copy(name = "Никольский храм", website = "https://parish.example/")
        start()
        tap("visit_story")
        compose.onNodeWithTag("visit_story_title").assertTextEquals("Кому посвящён храм?")
        compose.onNodeWithTag("visit_story_text").assertTextContains("икону над входом", substring = true)
        compose.onNodeWithText("Николай Чудотворец").assertDoesNotExist()
        onView(isRoot()).inRoot(isDialog()).perform(pressKey(android.view.KeyEvent.KEYCODE_BACK))
        compose.waitForIdle()
        compose.onNodeWithTag("visit_back").assertDoesNotExist()
        assertEquals(0, calls.get())
        tap("visit_find")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("visit_proof_0").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Когда открыт храм").assertExists()
        compose.onNodeWithText("Начало служб смотрите в расписании.").assertExists()
        tap("visit_back")
        tap("visit_story")
        tap("visit_back")
        tap("visit_find")
        compose.onNodeWithTag("visit_proof_0").assertExists()
        tap("visit_close")
        compose.onNodeWithTag("church_service_time").assertDoesNotExist()
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        assertEquals(1, calls.get())
    }
}
