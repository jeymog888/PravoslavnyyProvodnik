package ru.liturgyguide.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.di.AppContainer
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ServiceBookKey
import ru.liturgyguide.service.*
import ru.liturgyguide.service.book.BookReadingPosition
import ru.liturgyguide.service.book.BookReadingStore
import ru.liturgyguide.service.book.BookText
import ru.liturgyguide.service.schedule.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DisplayAndOverviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val testFile = "display_test_" + UUID.randomUUID()
    private val preferences by lazy { context.getSharedPreferences(testFile, Context.MODE_PRIVATE) }
    private val date = LocalDate.of(2026, 11, 8)
    private val fetched = Instant.parse("2026-11-08T00:00:00Z")
    private val parish = Parish("test", "Храм", "Храм", "", "", "", "https://parish.example/", "Europe/Moscow",
        "", "", "", "", emptyList(), "", "")

    @After fun removeTestPreferences() {
        context.deleteSharedPreferences(testFile)
        context.deleteSharedPreferences(testFile + "_book")
    }

    @Test fun guestStartupIgnoresWrongLastBookTypeWithoutRewritingBookmarks() =
        checkDamagedLastBook(selectParish = false)

    @Test fun parishStartupIgnoresWrongLastBookTypeWithoutRewritingBookmarks() =
        checkDamagedLastBook(selectParish = true)

    private fun checkDamagedLastBook(selectParish: Boolean) {
        val books = context.getSharedPreferences(testFile + "_book", Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(compose.activity) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "service_book_reading") books else preferences
        }
        val container = AppContainer(isolated, scheduleOverride = OfflineInternetSchedules)
        val parishId = container.parishes.getOrThrow().directory.defaultChurchId
        val owner = if (selectParish) parishId else null
        if (selectParish) check(preferences.edit().putString("church_id", parishId).commit())
        val store = BookReadingStore(books)
        val position = BookReadingPosition(ServiceBookKey(date.toString()), "a".repeat(64), owner, "text", "chapter")
        val neighbor = position.copy(parishId = if (selectParish) null else parishId, fraction = .4f)
        check(store.save(position))
        check(store.save(neighbor))
        check(books.edit().putInt("last:" + BookText.sha256(owner.orEmpty()), 42).commit())
        val before = books.all
        compose.setContent {
            CompositionLocalProvider(LocalContext provides isolated) {
                AppNavigation(container, Clock.fixed(fetched, ZoneOffset.UTC))
            }
        }
        compose.onNodeWithTag("open_settings").assertIsDisplayed()
        assertNull(store.last(owner))
        assertEquals(position, store.positionFor(position.key, owner))
        assertEquals(neighbor, store.last(neighbor.parishId))
        assertEquals(before, books.all)
    }

    @Test fun preparationOpensTheSameParishOnTomorrowsDateOnlyOnce() {
        val isolated = object : ContextWrapper(compose.activity) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
        }
        val container = AppContainer(isolated, scheduleOverride = OfflineInternetSchedules)
        val parishId = container.parishes.getOrThrow().directory.defaultChurchId
        check(preferences.edit().putString("church_id", parishId).commit())
        compose.setContent {
            CompositionLocalProvider(LocalContext provides isolated) {
                AppNavigation(container, Clock.fixed(Instant.parse("2026-12-12T06:00:00Z"), ZoneOffset.UTC))
            }
        }
        fun tapHome(tag: String) {
            compose.onNodeWithTag("main_content").performScrollToNode(hasTestTag(tag))
            compose.onNodeWithTag(tag).performClick()
        }
        tapHome("today_day_tomorrow")
        tapHome("visit_preview")
        compose.onNodeWithTag("visit_prepare").performScrollTo().performClick()
        compose.onNodeWithTag("visit_church").performScrollTo().performClick()
        compose.onNodeWithTag("visit_sheet").assertDoesNotExist()
        compose.onNodeWithTag("schedule_tomorrow").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("schedule_today").performClick().assertIsSelected()
        compose.onNodeWithTag("schedule_tomorrow").assertIsNotSelected()
        assertEquals(parishId, preferences.getString("church_id", null))
    }

    @Test fun startupReadsOneHundredPersonalStartsOnlyOnce() {
        val rows = List(100) { UserServiceStart(parish.id, date.plusDays(it.toLong()).toString(), "09:30") }
        check(preferences.edit().putString(UserServiceStartStore.RECORDS_KEY, UserServiceStartCodec.encode(rows)).commit())
        val before = preferences.all
        var reads = 0
        val counted = object : SharedPreferences by preferences {
            override fun getString(key: String?, defValue: String?): String? {
                if (key == UserServiceStartStore.RECORDS_KEY) reads++
                return preferences.getString(key, defValue)
            }
        }
        val isolated = object : ContextWrapper(compose.activity) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = counted
        }
        val container = AppContainer(isolated, scheduleOverride = OfflineInternetSchedules)
        compose.setContent {
            CompositionLocalProvider(LocalContext provides isolated) {
                AppNavigation(container, Clock.fixed(fetched, ZoneOffset.UTC))
            }
        }
        compose.onNodeWithTag("open_settings").assertIsDisplayed()
        assertEquals(1, reads)
        assertEquals(before, preferences.all)
    }

    @Test fun wrongTypesFallBackIndependentlyAndNeverRepairStorageOnRead() {
        fun checkSettings(expected: DisplayPreferences, systemDark: Boolean = false) {
            val before = preferences.all
            assertEquals(expected, DisplayPreferences.read(preferences, systemDark))
            assertEquals(before, preferences.all)
        }
        checkSettings(DisplayPreferences(false, true, 0), systemDark = true)
        check(preferences.edit().putString("lyric_original", "true").putBoolean("dark", true)
            .putInt("text_size", 2).putString("unrelated", "keep").commit())
        checkSettings(DisplayPreferences(false, true, 2))
        check(preferences.edit().putBoolean("lyric_original", true).putInt("dark", 1).commit())
        checkSettings(DisplayPreferences(true, false, 2))
        checkSettings(DisplayPreferences(true, true, 2), systemDark = true)
        check(preferences.edit().putBoolean("dark", true).putLong("text_size", 2L).commit())
        checkSettings(DisplayPreferences(true, true, 0))
        check(preferences.edit().putInt("text_size", Int.MAX_VALUE).commit())
        checkSettings(DisplayPreferences(true, true, 2))
        check(preferences.edit().putInt("text_size", -1).commit())
        checkSettings(DisplayPreferences(true, true, 0))
    }

    @Test fun startupWithThreeInvalidSettingsOnlyWritesTheExplicitChoice() {
        // Isolate every preference read in this navigation tree from the installed app's files.
        val isolated = object : ContextWrapper(compose.activity) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
        }
        val container = AppContainer(isolated, scheduleOverride = OfflineInternetSchedules)
        check(preferences.edit().putString("lyric_original", "false").putInt("dark", 1)
            .putBoolean("text_size", true).putString("unrelated", "keep").commit())
        val before = preferences.all
        val clock = Clock.fixed(fetched, ZoneOffset.UTC)
        var launch by mutableIntStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalContext provides isolated) {
                key(launch) { AppNavigation(container, clock) }
            }
        }
        fun checkSize(size: Int) {
            compose.onNodeWithTag("open_settings").performClick()
            compose.onNodeWithTag("settings_content").performScrollToNode(hasTestTag("text_size_$size"))
            compose.onNodeWithTag("text_size_$size").assertIsSelected()
        }
        checkSize(0)
        assertEquals(before, preferences.all)
        compose.onNodeWithTag("settings_content").performScrollToNode(hasTestTag("text_size_2"))
        compose.onNodeWithTag("text_size_2").performClick()
        compose.runOnIdle { launch++ }
        checkSize(2)
        assertEquals(before + ("text_size" to 2), preferences.all)
    }

    private fun source(rows: List<InternetService>): InternetScheduleState {
        val page = parish.website + "schedule/"
        return InternetScheduleState(parish.id, InternetScheduleStatus.READY, parish.website, page,
            publication = SchedulePublication(parish.id, parish.timezone, parish.website, page, fetched.toString(), rows))
    }

    /** Count the actual filter and overview scans without adding diagnostics to production code. */
    private class Counted<T>(private val rows: List<T>) : List<T> by rows {
        var scans = 0
        override fun iterator(): Iterator<T> {
            scans++
            return rows.iterator()
        }
    }

    @Test fun fortyPlayerTicksReuseTwoHundredPublishedRowsAtFixedWallTime() {
        val rows = List(200) { index ->
            InternetService(date.plusDays(index / 10L).toString(), LocalTime.of(8 + index % 10, 0).toString(),
                "Литургия", "liturgy")
        }
        val before = Counted(rows)
        val after = Counted(rows)
        val original = source(before)
        val current = source(after)
        val starts = Counted(listOf(UserServiceStart(parish.id, date.plusDays(5).toString(), "07:30")))
        val now = fetched.plusSeconds(7 * 3600L)
        val stages = AppContainer(context, scheduleOverride = OfflineInternetSchedules).getStageMatcher().getAllStages()
        val overview = ContextSuggestionEngine(stages, Clock.fixed(now, ZoneOffset.UTC))
        val plan = ServicePlaybackPlan.build(stages, date, null)
        var elapsed = 0L
        val player = ServicePlayerState(ActiveServicePlayback(plan, requireNotNull(ReadingContextFactory.manualOnDate(parish, date)),
            ServicePlaybackEngine(plan).start("beginning")), { elapsed }, ServicePlaybackWriter { _, _, _ -> true })
        check(player.play())
        var lastTick: Long? = null
        compose.setContent {
            val tick = player.reading?.state?.anchorMonotonicMillis
            // Repeat the two previous AppNavigation calls and the actual new path in the same composition.
            val baseline = parish.withInternetSchedule(original, now)
            val oldOverview = overview.overview(baseline, now, starts)
            val displayed = rememberParishWithSchedule(parish, current, now)
            SideEffect {
                assertEquals(baseline, displayed)
                assertNotNull(oldOverview.currentHypothesis)
                lastTick = tick
            }
        }
        compose.waitForIdle()
        val initialScans = before.scans
        val initialOverviews = starts.scans
        repeat(40) {
            compose.runOnIdle {
                elapsed += 250
                player.tick(player.generation)
            }
            compose.waitForIdle()
            assertEquals(elapsed, lastTick)
        }
        assertEquals(40, before.scans - initialScans)
        assertEquals(40, starts.scans - initialOverviews)
        assertEquals("Only initial projection needs to read the publication", 1, after.scans)
    }

    @Test fun clockRefreshWithdrawalAndParishChangeInvalidateTheDisplayedRows() {
        fun row(day: LocalDate, time: String) = InternetService(day.toString(), time, "Литургия", "liturgy")
        val tomorrow = date.plusDays(1)
        var base by mutableStateOf(parish)
        var state by mutableStateOf(source(listOf(row(date, "08:00"), row(tomorrow, "09:00"))))
        var now by mutableStateOf(Instant.parse("2026-11-08T20:59:59Z"))
        var displayed: Parish? = null
        compose.setContent {
            val result = rememberParishWithSchedule(base, state, now)
            SideEffect { displayed = result }
        }
        fun expect(vararg times: String) = compose.runOnIdle {
            assertEquals(base.id, displayed?.id)
            assertEquals(times.toList(), displayed?.schedule?.map { it.time })
        }
        expect("08:00", "09:00")
        compose.runOnIdle { now = now.plusSeconds(1) } // Local midnight, still the same UTC date.
        expect("09:00")
        compose.runOnIdle { state = source(listOf(row(tomorrow, "10:30"))) }
        expect("10:30")
        compose.runOnIdle { state = state.copy(publicationRejected = true) }
        expect()
        compose.runOnIdle { state = state.copy(publicationRejected = false) }
        expect("10:30")
        compose.runOnIdle { base = parish.copy(id = "other") }
        expect()
        compose.runOnIdle { base = parish; now = fetched.plusSeconds(86_400L) }
        expect("10:30")
        compose.runOnIdle { now = now.plusNanos(1) }
        expect()
    }
}
