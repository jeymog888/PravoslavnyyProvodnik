package ru.liturgyguide.ui

import androidx.compose.runtime.*
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.pressKey
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.SavedChurchRecord
import ru.liturgyguide.service.schedule.ScheduleResponse
import ru.liturgyguide.service.schedule.ScheduleTransport
import ru.liturgyguide.service.schedule.visitSource
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ChurchInputBoundaryTest {
    @get:Rule val compose = createComposeRule()
    private val record = SavedChurchRecord.create("Никольский храм", "Тверь", "", "Europe/Moscow")
        .copy(website = "https://parish.example/")
    private val exact = "https://another.example/".padEnd(2048, 'a')
    // Both take(2048) and take(2049).trim() would incorrectly yield an acceptable URL.
    private val oversized = exact + " " + "b".repeat(4096)

    private fun pasteTooMuch(field: SemanticsNodeInteraction) {
        field.performScrollTo().performClick().performTextReplacement(oversized)
        field.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        val draft = field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals(2049, draft.length)
        assertNotEquals(record.website, draft)
        compose.onNodeWithText("Ссылка длиннее 2048 символов", substring = true, useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assertIsDisplayed()
    }

    @Test fun scheduleEditorDoesNotSubmitAPrefixEvenWithImeAndAcceptsAnExactLimitUrl() {
        val submitted = mutableListOf<String>()
        compose.setContent {
            GuideTheme(false) {
                ScheduleSourceSheet(record.id, record.name, record.website, false,
                    onDismiss = { fail() }, onSubmit = { submitted += it })
            }
        }
        val field = compose.onNodeWithTag("schedule_website_input")
        pasteTooMuch(field)
        field.performImeAction()
        compose.onNodeWithTag("schedule_source_content").performScrollToNode(hasTestTag("save_schedule_website"))
        compose.onNodeWithTag("save_schedule_website").assertIsNotEnabled()
        compose.runOnIdle { assertTrue(submitted.isEmpty()) }
        compose.onNodeWithTag("schedule_source_content").performScrollToNode(hasTestTag("schedule_website_input"))
        compose.onNodeWithContentDescription("Очистить ссылку").assertHeightIsAtLeast(48.dp).performClick()
        field.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        assertEquals("", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        field.performTextReplacement(exact)
        field.performImeAction()
        compose.runOnIdle { assertEquals(listOf(exact), submitted) }
    }

    @Test fun savedChurchNeverKeepsAnOldWebsiteWhenTheReplacementIsTooLong() {
        val saved = mutableListOf<SavedChurchRecord>()
        compose.setContent {
            GuideTheme(false) {
                GuideModalSheet({ fail() }) {
                    SavedChurchForm(onCancel = { fail() }, initialRecord = record, onSave = {
                        saved += it
                        ChurchSelectionResult.SELECTED
                    })
                }
            }
        }
        val field = compose.onNodeWithTag("new_church_site")
        pasteTooMuch(field)
        val save = compose.onNodeWithTag("save_new_church")
        save.performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { assertTrue(saved.isEmpty()) }
        val replacement = "https://another.example/schedule/"
        field.performScrollTo().performTextReplacement(replacement)
        field.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        compose.onNodeWithTag("new_church_error").assertDoesNotExist()
        save.performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(record.copy(website = replacement), saved.single()) }
    }

    private val requests = AtomicInteger()
    private fun startVisit() {
        val church = record.asParish()
        val source = requireNotNull(visitSource(church, null, listOf(church)))
        val transport = ScheduleTransport { request ->
            requests.incrementAndGet()
            val text = "<h1>Никольский храм</h1><p>Храм открыт ежедневно с 7 до 22 часов</p>"
            ScheduleResponse(request, text.toByteArray(), "text/html; charset=UTF-8")
        }
        compose.setContent {
            GuideTheme(false) {
                var open by remember { mutableStateOf(false) }
                ChurchVisitCard(church, onChange = { fail() }, onVisit = { open = true })
                if (open) VisitSheet(church, "", null, false, {}, source, transport, { fail() }, { open = false })
            }
        }
        compose.onNodeWithTag("church_visit").performClick()
        readSite()
    }

    private fun readSite() {
        compose.onNodeWithTag("visit_close").assertIsDisplayed()
        compose.onNodeWithTag("visit_find").performScrollTo().assertIsDisplayed().performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("visit_proof_0").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("visit_back").assertIsDisplayed()
        assertEquals(1, requests.get())
    }

    private fun reopenCard() {
        compose.onNodeWithTag("church_visit_sheet").assertDoesNotExist()
        compose.onNodeWithTag("church_visit").performClick()
        compose.onNodeWithTag("visit_close").assertIsDisplayed()
        compose.onNodeWithTag("visit_find").performScrollTo().assertIsDisplayed()
        assertEquals(1, requests.get())
    }

    @Test fun swipingDownFromTheSiteLeavesAVisibleParentAndTheCardCanReopen() {
        startVisit()
        compose.onNodeWithTag("church_visit_sheet").performTouchInput {
            swipeDown(startY = 8f, endY = height * .9f, durationMillis = 180)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("visit_back").assertDoesNotExist()
        readSite()
        compose.onNodeWithTag("visit_close").performClick()
        reopenCard()
    }

    private fun backInSheet() {
        // A fresh modal owns focus after returning from the site. Espresso's
        // default root can still point at the unfocused Activity at this point.
        compose.onNodeWithTag("church_visit_sheet").assertIsDisplayed()
        onView(isRoot()).inRoot(isDialog()).perform(pressKey(android.view.KeyEvent.KEYCODE_BACK))
        compose.waitForIdle()
    }

    @Test fun titleArrowAndSystemBackReturnOneLevelWithoutRepeatingTheSiteRequest() {
        startVisit()
        compose.onNodeWithTag("visit_back").performClick()
        readSite()
        backInSheet()
        compose.onNodeWithTag("visit_back").assertDoesNotExist()
        compose.onNodeWithTag("visit_close").assertIsDisplayed()
        compose.onNodeWithTag("visit_find").performScrollTo().assertIsDisplayed()
        backInSheet()
        reopenCard()
    }
}
