package ru.liturgyguide.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.service.*
import ru.liturgyguide.service.discovery.*
import ru.liturgyguide.model.Parish

/** Real Compose/lifecycle/permission-contract path; all positions below are declared synthetic points. */
@RunWith(AndroidJUnit4::class)
class NearbyLocationFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val gateway = Gateway()
    private val source = ForegroundLocationRequest(gateway)
    private val mounted = mutableStateOf(true)
    private val searches = mutableListOf<Pair<GeoPoint, Int>>()
    private var permissionAnswer = emptyMap<String, Boolean>()
    private var permissionRequests = 0
    private var permissionInput = emptyList<String>()
    private var places = emptyList<DiscoveredChurch>()
    private var failSearch = false
    private var provider = DiscoveryProvider.PHOTON
    private val picked = mutableListOf<String>()
    private val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            permissionInput = when (contract) {
                is ActivityResultContracts.RequestPermission -> {
                    check(input == Manifest.permission.ACCESS_COARSE_LOCATION)
                    listOf(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                is ActivityResultContracts.RequestMultiplePermissions -> (input as Array<*>).map { it as String }
                else -> error("Unexpected permission contract")
            }
            permissionRequests++
            Handler(Looper.getMainLooper()).post {
                gateway.coarse = permissionAnswer[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                gateway.fine = permissionAnswer[Manifest.permission.ACCESS_FINE_LOCATION] == true
                dispatchResult(requestCode, Activity.RESULT_OK, Intent()
                    .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS, permissionInput.toTypedArray())
                    .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS,
                        permissionInput.map { if (permissionAnswer[it] == true) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED }.toIntArray()))
            }
        }
    }
    private val discovery = object : PlaceDiscovery {
        override suspend fun searchCities(query: String): DiscoveryResult<DiscoveryCity> = error("No city search expected")
        override suspend fun searchPlaces(query: String): DiscoveryResult<DiscoveredChurch> = error("No name search expected")
        override suspend fun findChurches(center: GeoPoint, radiusMeters: Int): DiscoveryResult<DiscoveredChurch> {
            searches += center to radiusMeters
            if (failSearch) return DiscoveryResult.Failure(DiscoveryFailure.UNAVAILABLE)
            return DiscoveryResult.Success(places.ifEmpty { listOf(DiscoveredChurch("osm:way:42", "Тестовый храм", center,
                "Тестовый адрес", "Москва", null, false, "https://www.openstreetmap.org/way/42")) },
                1_794_096_000_000L, DiscoveryCacheStatus.FRESH_NETWORK, provider, center.searchAreaCenter(), radiusMeters)
        }
    }

    @After fun clean() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.runOnIdle { mounted.value = false; source.stop() }
        compose.waitForIdle()
    }

    @Test fun approximatePermissionKeepsWaitingAfterBadFirstFixThenFindsNearbyWithoutSettings() {
        permissionAnswer = mapOf(Manifest.permission.ACCESS_COARSE_LOCATION to true)
        launch()
        node("discovery_nearby").performClick()
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(listOf(Manifest.permission.ACCESS_COARSE_LOCATION), permissionInput)
            assertEquals(1, permissionRequests)
            assertEquals(listOf("gps"), gateway.listeners.map { it.provider })
            gateway.emit(gateway.fix(6_000f))
            assertTrue(searches.isEmpty())
        }
        node("discovery_loading").assertTextEquals("Определяем местоположение")
        compose.onNodeWithTag("discovery_location_settings").assertDoesNotExist()
        compose.runOnIdle { gateway.emit(gateway.fix(2_000f)) }
        node("discovery_church_osm:way:42").assertIsDisplayed()
        node("discovery_nearby_notice").assertTextContains("список может быть неполным", substring = true)
        compose.runOnIdle {
            assertEquals(listOf(GeoPoint(55.77, 37.63) to 3_000), searches)
            gateway.assertStopped()
        }
    }

    @Test fun previouslyGrantedLocationDoesNotAskForMoreAccess() {
        gateway.fine = true
        launch()
        node("discovery_nearby").performClick()
        compose.runOnIdle { gateway.emit(gateway.fix(15f)) }
        node("discovery_church_osm:way:42").assertIsDisplayed()
        node("discovery_nearby").performClick()
        compose.runOnIdle { gateway.emit(gateway.fix(15f)) }
        node("discovery_church_osm:way:42").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, permissionRequests); assertEquals(2, searches.size); gateway.assertStopped() }
    }

    @Test fun refusingPermissionAllowsTypingImmediatelyWithoutStartingAnotherLookup() {
        launch()
        node("discovery_nearby").performClick()
        node("discovery_without_location").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("discovery_query").assertIsFocused().performTextInput("Никольский")
        compose.runOnIdle { assertEquals(1, permissionRequests); assertTrue(searches.isEmpty()); gateway.assertStopped() }
    }

    @Test fun deniedPermissionHasLocalRetryAndRetryCanAcceptApproximatePermission() {
        launch()
        node("discovery_nearby").performClick()
        node("discovery_message").assertTextContains("без геолокации", substring = true)
        compose.onNodeWithTag("discovery_location_settings").assertDoesNotExist()
        compose.runOnIdle { assertTrue(gateway.listeners.isEmpty()); assertTrue(searches.isEmpty())
            permissionAnswer = mapOf(Manifest.permission.ACCESS_COARSE_LOCATION to true) }
        node("discovery_retry").performClick()
        compose.runOnIdle { gateway.emit(gateway.fix(1_000f)) }
        node("discovery_church_osm:way:42").assertIsDisplayed()
        compose.runOnIdle { assertEquals(2, permissionRequests); gateway.assertStopped() }
    }

    @Test fun disabledLocationOffersSettingsButProviderFailureDoesNotPretendLocationIsOff() {
        gateway.coarse = true; gateway.enabled = false
        launch()
        node("discovery_nearby").performClick()
        node("discovery_location_settings").assertIsDisplayed()
        node("discovery_retry").assertIsDisplayed()
        compose.runOnIdle { assertTrue(gateway.listeners.isEmpty()); gateway.enabled = true; gateway.available = emptyList() }
        node("discovery_retry").performClick()
        node("discovery_message").assertTextContains("Не удалось обратиться", substring = true)
        compose.onNodeWithTag("discovery_location_settings").assertDoesNotExist()
        compose.runOnIdle { assertTrue(searches.isEmpty()) }
    }

    @Test fun timeoutCanRetryAndOldCallbacksCannotSearchAfterCancelOrLeavingTheScreen() {
        gateway.coarse = true
        launch()
        node("discovery_nearby").performClick()
        compose.runOnIdle { requireNotNull(gateway.timeout).action() }
        node("discovery_message").assertTextContains("Не удалось определить", substring = true)
        node("discovery_retry").performClick()
        node("discovery_cancel").performClick()
        compose.runOnIdle { gateway.emit(gateway.fix()); assertTrue(searches.isEmpty()); gateway.assertStopped() }
        node("discovery_nearby").performClick()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.runOnIdle { gateway.emit(gateway.fix()); assertTrue(searches.isEmpty()); gateway.assertStopped() }
        node("discovery_nearby").performClick()
        compose.runOnIdle { mounted.value = false }
        compose.waitForIdle()
        compose.runOnIdle { gateway.emit(gateway.fix()); assertTrue(searches.isEmpty()); gateway.assertStopped() }
    }

    @Test fun explicitRefinementRanksSavedAndMapBuildingsTogetherAndFiltersBothNames() {
        gateway.coarse = true
        val saved = SavedChurchRecord.create("Никольский храм", "Москва", "Садовая, 7", "Europe/Moscow",
            55.77096, 37.63).asParish()
        val other = saved.copy(id = "osm:way:90", name = "Никольская церковь", shortName = "Никольская церковь",
            address = "Лесная, 2", latitude = 55.7755)
        val names = listOf("Церковь Николая Чудотворца", "Троицкий храм", "Успенский собор",
            "Покровская церковь", "Храм Святого Георгия")
        val latitudes = listOf(55.7755, 55.7673, 55.777, 55.781, 55.783)
        places = names.mapIndexed { i, name ->
            DiscoveredChurch("osm:way:${90 + i}", name, GeoPoint(latitudes[i], 37.63),
                if (i == 0) other.address else "Полевая, $i", "Москва", null, false, "https://www.openstreetmap.org/way/${90 + i}")
        }
        launch(listOf(saved, other), setOf(other.id))
        node("discovery_nearby").performClick()
        compose.runOnIdle { gateway.emit(gateway.fix(1500f).copy(latitude = 55.76)) }
        compose.waitForIdle()
        compose.onNodeWithTag("discovery_order").assertTextContains("примерно", substring = true)
        compose.onNodeWithTag("discovery_nearby_notice")
            .assertTextContains("православный ли это храм", substring = true)
        compose.onNodeWithTag("discovery_name_filter").assertTextContains("Найти в этом списке")
        compose.onNodeWithTag("discovery_church_osm:way:91").assertIsDisplayed()
        compose.onNode(hasTestTag("discovery_church_osm:way:91") and hasText("около", substring = true)).assertDoesNotExist()
        captureReadingScreen("86-nearby-approximate")
        permissionAnswer = mapOf(Manifest.permission.ACCESS_COARSE_LOCATION to true, Manifest.permission.ACCESS_FINE_LOCATION to true)
        compose.onNodeWithTag("discovery_refine_location").performClick()
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), permissionInput)
            gateway.emit(gateway.fix(1500f).copy(latitude = 55.76))
            assertEquals(1, searches.size)
            gateway.emit(gateway.fix(12f))
        }
        compose.waitForIdle()
        val pin = compose.onNodeWithTag("discovery_saved_${saved.id}").assertIsDisplayed()
            .assertTextContains("около 100 м", substring = true).assertTextContains("Сохранён", substring = true)
            .assertTextContains("около 100 м · Сохранён\nМосква · Садовая, 7")
        compose.onNodeWithText(other.shortName, substring = true).assertDoesNotExist()
        val second = compose.onNodeWithTag("discovery_church_osm:way:91").assertIsDisplayed()
            .assertTextContains("около 300 м", substring = true)
        assertTrue(pin.getUnclippedBoundsInRoot().top < second.getUnclippedBoundsInRoot().top)
        compose.onNodeWithTag("discovery_saved_${other.id}").assertDoesNotExist()
        compose.onNodeWithTag("discovery_refine_location").assertDoesNotExist()
        captureReadingScreen("87-nearby-precise")
        val filter = compose.onNodeWithTag("discovery_name_filter")
        filter.performClick()
        filter.performTextReplacement("Никольск")
        filter.performImeAction()
        compose.waitForIdle()
        pin.assertIsDisplayed()
        second.assertDoesNotExist()
        val matched = compose.onNodeWithTag("discovery_church_${other.id}").assertIsDisplayed()
            .assertTextContains(names.first()).assertTextContains("В избранном", substring = true)
            .assertTextContains("В избранном — ${other.shortName}", substring = true)
            .assertTextContains(other.address, substring = true)
        captureReadingScreen("88-nearby-filter")
        matched.performClick()
        compose.runOnIdle {
            assertEquals(listOf(other.id), picked)
            assertEquals(listOf(GeoPoint(55.76, 37.63) to 3000, GeoPoint(55.77, 37.63) to 3000), searches)
            assertEquals(1, permissionRequests)
            gateway.assertStopped()
        }
    }

    @Test fun tooCoarseForAnyListStillOffersOptInAndAFreshAttempt() {
        gateway.coarse = true
        permissionAnswer = mapOf(Manifest.permission.ACCESS_COARSE_LOCATION to true, Manifest.permission.ACCESS_FINE_LOCATION to true)
        launch()
        node("discovery_nearby").performClick()
        compose.runOnIdle {
            gateway.emit(gateway.fix(6200f))
            requireNotNull(gateway.timeout).action()
            assertTrue(searches.isEmpty())
        }
        node("discovery_without_location").assertIsEnabled()
        node("discovery_refine_location").performClick()
        compose.waitForIdle()
        compose.runOnIdle { gateway.emit(gateway.fix(10f)) }
        node("discovery_church_osm:way:42").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, searches.size); gateway.assertStopped() }
    }

    @Test fun decliningFineLocationKeepsThePreviousListAndItsLocalFilter() {
        gateway.coarse = true
        permissionAnswer = mapOf(Manifest.permission.ACCESS_COARSE_LOCATION to true)
        places = (1..6).map { DiscoveredChurch("osm:way:$it", "Храм $it", GeoPoint(55.77, 37.63),
            "Полевая, $it", "Москва", null, false, "https://www.openstreetmap.org/way/$it") }
        launch()
        node("discovery_nearby").performClick()
        compose.runOnIdle { gateway.emit(gateway.fix(2000f)) }
        node("discovery_name_filter").performClick()
        node("discovery_name_filter").performTextReplacement("Храм 6")
        node("discovery_name_filter").performImeAction()
        node("discovery_refine_location").performClick()
        node("discovery_message").assertTextContains("прежнего списка", substring = true)
        node("discovery_name_filter").assertTextContains("Храм 6")
        node("discovery_church_osm:way:6").assertIsDisplayed()
        compose.onNodeWithTag("discovery_church_osm:way:1").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, searches.size); assertTrue(picked.isEmpty()); gateway.assertStopped() }
    }

    @Test fun failedMapRefinementPrefersFreshPinsAndHidesDistancesWhenOnlyPreviousResultsRemain() {
        gateway.coarse = true
        provider = DiscoveryProvider.VK_MAPS
        permissionAnswer = mapOf(Manifest.permission.ACCESS_COARSE_LOCATION to true, Manifest.permission.ACCESS_FINE_LOCATION to true)
        val pin = SavedChurchRecord.create("Ильинский храм", "Москва", "Садовая, 1", "Europe/Moscow",
            55.771, 37.63).asParish()
        val first = gateway.fix(1500f).copy(latitude = 55.74)
        val refined = gateway.fix(12f)
        val tag = "discovery_saved_${pin.id}"
        launch(listOf(pin))
        node("discovery_nearby").performClick()
        compose.runOnIdle { gateway.emit(first) }
        node("discovery_area").assertTextContains("могут быть не все храмы", substring = true)
        node("discovery_church_osm:way:42").assertIsDisplayed()
        compose.onNodeWithTag(tag).assertDoesNotExist()

        failSearch = true
        node("discovery_refine_location").performClick()
        compose.waitForIdle()
        compose.runOnIdle { gateway.emit(refined) }
        node("discovery_message").assertTextContains("Список может быть неполным", substring = true)
        node("discovery_order").assertTextContains("Только храмы с телефона", substring = true)
        node(tag).assertIsDisplayed().assertTextContains("около 100 м", substring = true)
        compose.onNodeWithTag("discovery_church_osm:way:42").assertDoesNotExist()

        node("discovery_retry").performClick()
        compose.runOnIdle { gateway.emit(first.copy(accuracyMeters = 12f)) }
        node("discovery_result_title").assertTextEquals("Прежние результаты")
        node("discovery_order").assertTextContains("предыдущего местоположения", substring = true)
        node(tag).assertIsDisplayed()
        compose.onNode(hasTestTag(tag) and hasText("около", substring = true)).assertDoesNotExist()
        node(tag).performClick()
        compose.runOnIdle {
            assertEquals(listOf(pin.id), picked)
            assertEquals(listOf(55.74, 55.77, 55.74), searches.map { it.first.latitude })
            assertEquals(1, permissionRequests)
            gateway.assertStopped()
        }
    }

    @Test fun retryAfterAMapFailureUsesANewFixAndKeepsLocalPinsAvailable() {
        gateway.fine = true
        failSearch = true
        val pin = SavedChurchRecord.create("Ильинский храм", "Москва", "Садовая, 1", "Europe/Moscow",
            55.771, 37.63).asParish()
        launch(listOf(pin))
        node("discovery_nearby").performClick()
        compose.runOnIdle { gateway.emit(gateway.fix(10f)) }
        node("discovery_saved_${pin.id}").assertIsDisplayed()
        failSearch = false
        node("discovery_retry").performClick()
        compose.runOnIdle {
            assertEquals(1, searches.size)
            gateway.emit(gateway.fix(10f).copy(latitude = 55.772))
        }
        node("discovery_church_osm:way:42").assertIsDisplayed()
        node("discovery_saved_${pin.id}").performClick()
        compose.runOnIdle {
            assertEquals(listOf(pin.id), picked)
            assertEquals(2, searches.size)
            assertEquals(GeoPoint(55.772, 37.63), searches.last().first)
            gateway.assertStopped()
        }
    }

    private fun launch(saved: List<Parish> = emptyList(), favorites: Set<String> = emptySet()) {
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }) {
                GuideTheme(false) {
                    var query by remember { mutableStateOf("") }
                    var mode by remember { mutableStateOf(ChurchSearchMode.NAME) }
                    if (mounted.value) ChurchDiscoveryScreen(discovery, onBack = {}, onSave = { _, _ -> ChurchSelectionResult.FAILED },
                        onOpenUrl = {}, query = query, onQueryChange = { query = it }, mode = mode, onModeChange = { mode = it },
                        savedChurches = saved, favorites = favorites,
                        onSelectSaved = { id, done -> picked += id; done(); ChurchSelectionResult.SELECTED },
                        locationSource = source)
                }
            }
        }
    }
    private fun node(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("discovery_content").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }

    private class Gateway : ForegroundLocationGateway {
        var coarse = false; var fine = false; var enabled = true
        var available = listOf("gps")
        class Listener(val provider: String, val callback: (ForegroundLocationFix) -> Unit) { var cancelled = false }
        class Timer(val action: () -> Unit) { var cancelled = false }
        val listeners = mutableListOf<Listener>()
        var timeout: Timer? = null
        var refinement: Timer? = null
        override fun hasPermission() = coarse || fine
        override fun hasFinePermission() = fine
        override fun isLocationEnabled() = enabled
        override fun providers() = available
        override fun isProviderEnabled(provider: String) = enabled
        override fun lastKnown(provider: String): ForegroundLocationFix? = null
        override fun subscribe(provider: String, onFix: (ForegroundLocationFix) -> Unit): LocationCancellation {
            val listener = Listener(provider, onFix).also { listeners += it }
            return LocationCancellation { listener.cancelled = true }
        }
        override fun elapsedRealtimeNanos() = 300_000_000_000L
        override fun after(delayMillis: Long, action: () -> Unit): LocationCancellation {
            if (delayMillis == ForegroundLocationRequest.REFINE_MILLIS) {
                val timer = Timer(action).also { refinement = it }
                return LocationCancellation { timer.cancelled = true }
            }
            assertEquals(20_000L, delayMillis)
            val timer = Timer(action).also { timeout = it }
            return LocationCancellation { timer.cancelled = true }
        }
        fun fix(accuracy: Float = 20f) = ForegroundLocationFix(55.77, 37.63, accuracy, elapsedRealtimeNanos())
        fun emit(fix: ForegroundLocationFix) = listeners.last().callback(fix)
        fun assertStopped() {
            assertTrue(listeners.all { it.cancelled }); assertTrue(timeout == null || timeout!!.cancelled)
            assertTrue(refinement == null || refinement!!.cancelled)
        }
    }
}
