package ru.liturgyguide.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.SavedChurchRecord
import ru.liturgyguide.service.discovery.*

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
        compose.onNodeWithTag("discovery_group_FAVORITES").assertIsDisplayed()
        captureReadingScreen("52-church-search")
        reveal("discovery_group_SAVED").assertTextEquals("Сохранённые храмы")
        reveal("discovery_group_CATALOG").assertTextEquals("В каталоге на телефоне")
        reveal("discovery_saved_${catalog.id}").assertTextContains(catalog.name)
        content.performScrollToIndex(0)
        compose.onNodeWithTag("discovery_query").performTextReplacement("Баум")
        compose.onNodeWithTag("discovery_saved_empty").assertDoesNotExist()
        compose.runOnIdle { assertTrue(requests.isEmpty()); assertTrue(selected.isEmpty()) }
        compose.onNodeWithTag("discovery_query").performImeAction()
        reveal("discovery_result_title").assertTextEquals("По запросу «Баум»")
        reveal("discovery_church_${hit.id}").assertTextContains(favorite.address, substring = true)
        compose.runOnIdle { assertEquals(listOf("Баум"), requests) }
        reveal("discovery_query").performTextReplacement("Мира")
        reveal("discovery_saved_${catalog.id}").performClick()
        compose.runOnIdle {
            assertEquals(listOf(catalog.id), selected)
            assertEquals(listOf("Баум"), requests)
        }
    }
}
