package ru.liturgyguide.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import org.jsoup.Jsoup
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.di.AppContainer
import ru.liturgyguide.model.ServiceBook
import ru.liturgyguide.model.ServiceBookKey
import ru.liturgyguide.service.book.*
import ru.liturgyguide.service.schedule.OfflineInternetSchedules
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Production routes, isolated preferences and one archived public text. No external actions or network. */
@RunWith(AndroidJUnit4::class)
class SecondaryDesignFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val prefix = "secondary-design-${UUID.randomUUID()}"
    private val files = ConcurrentHashMap.newKeySet<String>()
    private val isolated = object : ContextWrapper(context) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val owned = "$prefix-$name"
            files.add(owned)
            return super.getSharedPreferences(owned, mode)
        }
    }
    private val guide = isolated.getSharedPreferences("guide_preferences", 0)
    private val reading = isolated.getSharedPreferences("service_book_reading", 0)
    private val mounted = mutableStateOf(true)
    private val response = CompletableDeferred<Unit>()
    private val requests = CopyOnWriteArrayList<Pair<ServiceBookKey, Boolean>>()
    private val date = LocalDate.of(2026, 11, 13)
    private val zone = ZoneId.systemDefault()
    private val clock = Clock.fixed(date.atTime(10, 0).atZone(zone).toInstant(), zone)
    private val key = ServiceBookKey(date.toString())
    private val archive by lazy {
        instrumentation.context.assets.open("russian-weekday-antiphons/liturgy-2026-11-13.html")
            .bufferedReader().use { ServiceBookParser().parse(Jsoup.parse(it.readText()), key, clock.millis()) }
    }
    private val books = object : ServiceBooks {
        override fun cached(key: ServiceBookKey): ServiceBook? =
            if (requests.size >= 2 && key == this@SecondaryDesignFlowTest.key) archive else null

        override suspend fun load(key: ServiceBookKey, force: Boolean, onProgress: (BookLoadProgress) -> Unit): BookLoadResult {
            requests.add(key to force)
            if (!force) {
                response.await()
                return BookLoadResult.Failed(BookFailure.NETWORK, "Нет связи. Проверьте подключение к интернету.")
            }
            return BookLoadResult.Ready(archive, fromCache = false)
        }
    }

    @After fun close() {
        compose.runOnIdle { mounted.value = false }
        compose.waitForIdle()
        files.forEach { context.deleteSharedPreferences(it) }
    }

    private fun launch() {
        assertTrue(guide.edit().putBoolean("dark", false).commit())
        val app = AppContainer(isolated, scheduleOverride = OfflineInternetSchedules, booksOverride = books)
        compose.setContent {
            CompositionLocalProvider(LocalContext provides isolated, LocalActivityResultRegistryOwner provides compose.activity) {
                if (mounted.value) AppNavigation(app, clock)
            }
        }
        await("main_content")
    }

    private fun await(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun reveal(list: String, tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag(list).performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
    }

    @Test fun settingsAndAboutAreReachableWithoutLaunchingPhoneSettings() {
        launch()
        compose.onNodeWithTag("open_settings").performClick()
        compose.onNodeWithTag("dark_switch").assertIsOff().assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        compose.onNodeWithTag("text_size_0").assertIsSelected()
        captureReadingScreen("65-settings")
        reveal("settings_content", "sound_settings").assertHeightIsAtLeast(48.dp)
            .assertTextContains("Звук на телефоне").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        reveal("settings_content", "settings_version")
            .assertTextEquals("Феория · ${info.versionName} · сборка ${PackageInfoCompat.getLongVersionCode(info)}")
        reveal("settings_content", "open_sources").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("sources_offline").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("sources_offline_answer").assertDoesNotExist()
        captureReadingScreen("67-about")
        reveal("sources_content", "sources_offline").performClick()
        compose.onNodeWithTag("sources_offline_answer").assertIsDisplayed()
        compose.onNodeWithText("откройте «Путеводитель»", substring = true)
            .assertTextContains("«Как проходит служба»", substring = true)
        reveal("sources_content", "sources_offline").performClick()
        compose.onNodeWithTag("sources_offline_answer").assertDoesNotExist()
        reveal("sources_content", "sources_map").performClick()
        compose.onNodeWithText("Точный доступ", substring = true)
            .assertTextContains("Я в храме · добавить геометку", substring = true)
            .assertTextContains("примерного местоположения", substring = true)
        compose.onNodeWithContentDescription("Назад").performClick()
        reveal("settings_content", "text_size_2").performClick()
        reveal("settings_content", "text_size_2").assertIsSelected()
        reveal("settings_content", "settings_reading_sample").assertTextEquals("Господи, помилуй.")
        assertEquals(2, guide.getInt("text_size", -1))
        assertTrue(requests.isEmpty())
    }

    @Test fun largeNightAnswersRetainExpansionAndNeverOpenALinkByThemselves() {
        val link = "https://azbyka.ru/"
        val opened = mutableListOf<String>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                if (mounted.value) GuideTheme(true) {
                    Box(Modifier.size(320.dp, 600.dp)) { SourcesScreen(link, "архив", { opened.add(it) }, {}) }
                }
            }
        }
        val sound = "sources_sound"
        val label = "Что слышит микрофон?"
        reveal("sources_content", sound).assertHeightIsAtLeast(48.dp).assertTextEquals(label)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Свернуто")).performClick()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            assertTrue(it(layouts))
        }
        assertTextFitsLayout(layouts.single(), label)
        assertEquals(2f, layouts.single().layoutInput.density.fontScale, .001f)
        restoration.emulateSavedInstanceStateRestore()
        reveal("sources_content", sound).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Развернуто"))
        compose.onNodeWithText("Запись не сохраняется.", substring = true).assertExists()
        reveal("sources_content", "sources_text").performClick()
        val source = reveal("sources_content", "sources_legacy_link").assertHeightIsAtLeast(48.dp)
        assertTrue(opened.isEmpty())
        source.performClick()
        assertEquals(listOf(link), opened)
    }

    @Test fun offlineHelpDoesNotRetryOrWriteAPlaceAndTheDayClosesToTheSamePrayer() {
        launch()
        reveal("main_content", "today_choose_without_church").performClick()
        reveal("service_book_chooser", "service_book_choose_liturgy").performClick()
        await("book_loading")
        compose.onNodeWithTag("book_loading").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithTag("book_load_date").assertTextEquals("Текст на 13 ноября 2026")
        response.complete(Unit)
        await("book_load_error")
        compose.onNodeWithTag("book_load_error").assertTextContains("Нет связи", substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithTag("moment_explain").assertTextEquals("Кратко о ходе службы")
        compose.onNodeWithTag("book_common_note")
            .assertTextEquals("Для чтения есть основные молитвы. Тексты на выбранный день могут отличаться.")
        compose.onNodeWithTag("book_open_common").assertTextEquals("Открыть общий порядок литургии")
            .assertHeightIsAtLeast(48.dp).assertHasClickAction()
        captureReadingScreen("76-book-error")
        compose.onNodeWithTag("moment_explain").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("moment_close").performScrollTo().performClick()
        compose.onNodeWithTag("book_load_error").assertIsDisplayed()
        assertEquals(listOf(key to false), requests)
        val store = BookReadingStore(reading)
        assertNull(store.last(null))
        compose.onNodeWithTag("book_load_retry").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        await("book_content")
        compose.waitUntil(10_000) { store.last(null)?.contentHash == archive.contentHash }
        assertEquals(listOf(key to false, key to true), requests)
        reveal("book_content", "book_open_calendar").performClick()
        await("book_calendar")
        val position = requireNotNull(store.last(null))
        compose.onNodeWithTag("book_calendar_date").assertIsDisplayed().assertTextEquals("13 ноября 2026")
        compose.onNodeWithTag("book_calendar_service_title").assertIsDisplayed().assertTextEquals(archive.title)
        val entries = requireNotNull(archive.selectedEventTitle).split(" · ")
        assertEquals(2, entries.size)
        compose.onNodeWithTag("book_calendar_selected_event").assertTextEquals(*entries.toTypedArray())
        val first = compose.onNodeWithTag("book_calendar_entry_0", useUnmergedTree = true)
            .assertTextEquals(entries[0]).getUnclippedBoundsInRoot()
        val second = compose.onNodeWithTag("book_calendar_entry_1", useUnmergedTree = true)
            .assertTextEquals(entries[1]).getUnclippedBoundsInRoot()
        assertTrue(second.top > first.bottom)
        compose.onNodeWithTag("book_calendar_terms").assertTextEquals("апп. — апостолы\nмч. — мученик")
        await("book_offline_complete")
        compose.onNodeWithTag("book_offline_state")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Доступен без сети"))
        compose.onNodeWithTag("book_offline_part_LITURGY").assertExists()
        compose.onNodeWithTag("book_offline_complete").assertTextEquals("Текст доступен без сети")
        captureReadingScreen("72-day")
        compose.onNodeWithTag("book_calendar_close").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("book_calendar").assertDoesNotExist()
        compose.onNodeWithTag("book_play").assertContentDescriptionEquals("Прокручивать текст")
        val returned = requireNotNull(store.last(null))
        assertEquals(position.key, returned.key)
        assertEquals(position.contentHash, returned.contentHash)
        assertEquals(position.blockId, returned.blockId)
        assertEquals(position.fraction, returned.fraction, .001f)
        assertEquals(listOf(key to false, key to true), requests)
    }

    @Test fun noCalendarExpansionIsInventedForUnfamiliarOrEmbeddedAbbreviations() {
        val title = "Неизв. имя, примч. (II)"
        val book = archive.copy(selectedEventTitle = title)
        compose.setContent {
            if (mounted.value) GuideTheme(false) { BookCalendarContent(book, onOpenUrl = {}) }
        }
        compose.onNodeWithTag("book_calendar_selected_event").assertTextEquals(title)
        compose.onNodeWithTag("book_calendar_terms").assertDoesNotExist()
        assertTrue(requests.isEmpty())
    }
}
