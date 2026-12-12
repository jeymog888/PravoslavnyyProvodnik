package ru.liturgyguide.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.SavedChurchRecord
import ru.liturgyguide.service.discovery.*
import ru.liturgyguide.service.schedule.InternetService
import ru.liturgyguide.service.schedule.SchedulePublication
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ChurchSearchUxTest {
    @get:Rule val compose = createComposeRule()

    @Test fun findsAChurchWithoutKnowingItsFullName() {
        fun parish(name: String, address: String) =
            SavedChurchRecord.create(name, "Казань", address, "Europe/Moscow").asParish()
        val favorite = parish("Никольский храм", "улица Баумана, 5")
        val saved = parish("Храм святой Екатерины", "улица Пушкина, 8")
        val catalog = parish("Храм Живоначальной Троицы", "улица Мира, 12").copy(id = "bundled_example")
        val hit = DiscoveredChurch("osm:way:42", favorite.name, GeoPoint(55.797, 49.107), favorite.address,
            "Казань", null, false, "https://www.openstreetmap.org/way/42")
        val requests = mutableListOf<String>()
        val discovery = object : PlaceDiscovery {
            override suspend fun searchPlaces(query: String): DiscoveryResult<DiscoveredChurch> {
                requests += query
                return DiscoveryResult.Success(listOf(hit), 1_794_096_000_000L,
                    DiscoveryCacheStatus.LOCAL_SNAPSHOT, DiscoveryProvider.LOCAL_CATALOG)
            }
            override suspend fun searchCities(query: String): DiscoveryResult<DiscoveryCity> = error("Unexpected city lookup")
            override suspend fun findChurches(center: GeoPoint, radiusMeters: Int): DiscoveryResult<DiscoveredChurch> =
                error("Unexpected nearby lookup")
        }
        val query = mutableStateOf("")
        val selected = mutableListOf<String>()
        compose.setContent {
            GuideTheme(false) {
                ChurchDiscoveryScreen(discovery, onBack = {}, onSave = { _, _ -> error("Unexpected save") },
                    onOpenUrl = {}, query = query.value, onQueryChange = { query.value = it },
                    mode = ChurchSearchMode.NAME, onModeChange = {}, savedChurches = listOf(saved, catalog, favorite),
                    favorites = setOf(favorite.id), onToggleFavorite = {},
                    onSelectSaved = { id, done -> selected += id; done(); ChurchSelectionResult.SELECTED })
            }
        }
        val content = compose.onNodeWithTag("discovery_content")
        fun reveal(tag: String): SemanticsNodeInteraction {
            content.performScrollToNode(hasTestTag(tag))
            return compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("discovery_nearby").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("discovery_mode_name").assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        compose.onNodeWithTag("discovery_mode_city").assertIsNotSelected()
        compose.onNodeWithTag("discovery_group_FAVORITES").assertIsDisplayed()
        val choose = compose.onNodeWithTag("discovery_saved_${favorite.id}").assertHasClickAction().getBoundsInRoot()
        val star = compose.onNodeWithTag("favorite_${favorite.id}").assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "В избранном"))
        assertTrue("Separate favorite and selection", star.getBoundsInRoot().left - choose.right >= 12.dp)
        star.performClick()
        compose.runOnIdle { assertTrue(selected.isEmpty()); assertTrue(requests.isEmpty()) }
        captureReadingScreen("52-church-search")
        reveal("discovery_group_SAVED").assertTextEquals("Сохранённые храмы")
        reveal("discovery_group_CATALOG").assertTextEquals("В каталоге на телефоне")
        reveal("discovery_saved_${catalog.id}").assertTextContains(catalog.name)
        content.performScrollToIndex(0)
        compose.onNodeWithTag("discovery_query").performTextReplacement("Б")
        compose.onNodeWithText("Введите ещё один символ", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("discovery_submit").assertIsNotEnabled()
        compose.onNodeWithTag("discovery_query").performTextReplacement("Баум")
        compose.onNodeWithText("Введите ещё один символ", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("discovery_saved_empty").assertDoesNotExist()
        compose.runOnIdle { assertTrue(requests.isEmpty()); assertTrue(selected.isEmpty()) }
        compose.onNodeWithTag("discovery_query").performImeAction()
        reveal("discovery_result_title").assertTextEquals("По запросу «Баум»")
        reveal("discovery_church_${hit.id}").assertTextContains(favorite.address, substring = true)
        compose.runOnIdle { assertEquals(listOf("Баум"), requests) }
        reveal("discovery_query").performTextReplacement("Мира")
        // The soft keyboard can still be resizing the window after text replacement.
        // Require a stationary hit area and one real tap. Do not retry the selection.
        val target = reveal("discovery_saved_${catalog.id}")
        var bounds = target.getBoundsInRoot()
        var stable = android.os.SystemClock.uptimeMillis()
        compose.waitUntil(5_000) {
            val current = target.getBoundsInRoot()
            if (current != bounds || (current.bottom - current.top) < 48.dp) {
                bounds = current
                stable = android.os.SystemClock.uptimeMillis()
            }
            android.os.SystemClock.uptimeMillis() - stable >= 250
        }
        target.assertIsDisplayed().performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(listOf(catalog.id), selected)
            assertEquals(listOf("Баум"), requests)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun saveBringsTheMissingFieldAndItsExplanationTogetherThenAcceptsTheCorrection() {
        val saved = mutableListOf<SavedChurchRecord>()
        compose.setContent {
            GuideTheme(false) {
                GuideModalSheet({ fail() }) {
                    SavedChurchForm(onCancel = { fail() }, onSave = { record ->
                        saved += record
                        ChurchSelectionResult.SELECTED
                    })
                }
            }
        }
        fun save() {
            compose.onNodeWithTag("save_new_church").performScrollTo().performClick()
            compose.waitForIdle()
        }
        fun checkField(tag: String, message: String) {
            val field = compose.onNodeWithTag(tag).assertIsFocused().assertIsDisplayed()
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
            val explanation = compose.onNodeWithTag("new_church_error").assertTextEquals(message).assertIsDisplayed()
            val gap = explanation.getUnclippedBoundsInRoot().top - field.getUnclippedBoundsInRoot().bottom
            assertTrue("Error must be adjacent to its field", gap >= 0.dp && gap <= 8.dp)
            compose.runOnIdle { assertTrue(saved.isEmpty()) }
        }
        save()
        checkField("new_church_name", "Введите название храма")
        captureReadingScreen("73-church-form-error")
        compose.onNodeWithTag("new_church_name").performTextReplacement("Никольский храм")
        compose.onNodeWithTag("new_church_error").assertDoesNotExist()
        save()
        checkField("new_church_city", "Укажите город или населенный пункт")
        compose.onNodeWithTag("new_church_city").performTextReplacement("Тверь")
        save()
        compose.runOnIdle {
            assertEquals("Никольский храм", saved.single().name)
            assertEquals("Тверь", saved.single().city)
        }
    }

    @Test fun sourceEditorKeepsAnInvalidLinkLocalUntilItIsFixedAndSubmittedOnce() {
        val submitted = mutableListOf<String>()
        compose.setContent {
            GuideTheme(false) {
                ScheduleSourceSheet("nikola", "Никольский храм", "", false, onDismiss = { fail() },
                    onSubmit = { submitted += it })
            }
        }
        fun show(tag: String): SemanticsNodeInteraction {
            compose.onNodeWithTag("schedule_source_content").performScrollToNode(hasTestTag(tag))
            return compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
        show("schedule_website_input").performTextReplacement("приход")
        show("save_schedule_website").performClick()
        compose.onNodeWithTag("schedule_website_input").assertIsDisplayed().assertTextContains("приход")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        captureReadingScreen("74-church-source-error")
        show("save_schedule_website").assertIsNotEnabled()
        compose.runOnIdle { assertTrue(submitted.isEmpty()) }
        val url = "https://parish.example/schedule/"
        show("schedule_website_input").performTextReplacement(url)
        show("save_schedule_website").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(url), submitted) }
    }

    @Test fun changedAgendaKeepsItsWarningVisibleAndDisablesOldDates() {
        val day = LocalDate.of(2026, 12, 12)
        val service = ParishService(day.toString(), "08:00", "Часы. Литургия", "service_block")
        val publication = SchedulePublication("nikola", "Europe/Moscow", "https://parish.example/",
            "https://parish.example/schedule/", "2026-12-11T05:10:00Z",
            listOf(InternetService(service.date, service.time, service.title, service.kind)), knownPartial = true)
        val agenda = ScheduleAgenda("nikola", publication, publication.sourceUrl, day, true,
            listOf(AgendaDay(day, listOf(service))))
        val valid = mutableStateOf(true)
        val opened = mutableListOf<ParishService>()
        compose.setContent {
            GuideTheme(true) {
                ScheduleAgendaSheet("Никольский храм", agenda, valid.value, onDismiss = { fail() },
                    onOpenService = { opened += it }, onOpenSource = { fail() })
            }
        }
        val list = compose.onNodeWithTag("schedule_agenda_list")
        val entry = agendaServiceTag(service)
        compose.onNodeWithText("Не все записи удалось прочитать").assertIsDisplayed()
        list.performScrollToNode(hasTestTag(entry))
        compose.onNodeWithTag(entry).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(service), opened) }
        captureReadingScreen("75-church-agenda")
        compose.runOnIdle { valid.value = false }
        compose.onNodeWithText("Расписание изменилось").assertIsDisplayed()
        list.performScrollToNode(hasTestTag(entry))
        compose.onNodeWithTag(entry).assertIsNotEnabled()
        list.performScrollToNode(hasTestTag("schedule_agenda_source"))
        compose.onNodeWithTag("schedule_agenda_source").assertIsNotEnabled()
    }
}
