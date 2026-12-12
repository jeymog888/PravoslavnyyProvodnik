package ru.liturgyguide.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.PersonalReading
import java.time.Instant
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ReadingDraftFlowTest {
    @get:Rule val compose = createComposeRule()
    private val church = Parish("one", "Никольский храм", "Никольский храм", "Москва",
        "", "", "", "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val day = LocalDate.of(2026, 12, 12)
    private val now = Instant.parse("2026-12-12T15:00:00Z")
    private val original = PersonalReading(church.id, day.toString(), WorshipKind.LITURGY, "09:30")
    private val writes = mutableListOf<PersonalReading?>()

    private fun start(existing: PersonalReading? = null, saveSucceeds: Boolean = true) {
        val guidance = readingGuidance(church, day, now, null, listOfNotNull(existing), false, previousPublications = emptyList())
        compose.setContent {
            GuideTheme(false) {
                ReadingHelpSheet(church, day, now, guidance, onDismiss = {},
                    onRead = { _, _ -> fail("Must not open a book during correction") },
                    onReadFromClue = null, onSave = { date, value ->
                        assertEquals(day, date)
                        writes.add(value)
                        saveSucceeds
                    })
            }
        }
    }

    private fun tap(vararg tags: String) {
        for (tag in tags) compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun input(tag: String, text: String) = compose.onNodeWithTag(tag).performScrollTo().performTextReplacement(text)

    @Test fun changingTheSuggestedServiceRetainsTheEnteredTimeAndItsCorrection() {
        start()
        tap("reading_help_by_time")
        input("reading_help_known_time", "930")
        tap("at_time_LITURGY", "reading_help_kind", "choose_HOUR3")
        compose.onNodeWithTag("reading_help_time").assertTextContains("09:30")
        input("reading_help_time", "0845")
        tap("reading_help_kind", "choose_HOUR6")
        compose.runOnIdle { assertTrue(writes.isEmpty()) }
        tap("reading_help_save")
        compose.runOnIdle { assertEquals(listOf(original.copy(kind = WorshipKind.HOUR6, time = "08:45")), writes) }
    }

    @Test fun lookingAtSightsKeepsTheTimeQuerySeparateFromAnUnrelatedObservationAndThePersonalDraft() {
        start(original)
        tap("reading_help_kind", "choose_VESPERS")
        input("reading_help_time", "1800")
        tap("reading_help_retry", "reading_help_by_time")
        input("reading_help_known_time", "815")
        tap("reading_help_time_sights", "observed_MATINS_GOSPEL", "reading_help_remember")
        compose.onNodeWithTag("reading_help_time").assertTextContains("")
        tap("reading_help_back", "reading_help_retry", "reading_help_return_time")
        compose.onNodeWithTag("reading_help_known_time").assertTextContains("815")
        tap("reading_help_back", "reading_help_back")
        compose.onNodeWithTag("reading_help_time").assertTextContains("1800")
        compose.runOnIdle { assertTrue(writes.isEmpty()) }
        tap("reading_help_save")
        compose.runOnIdle { assertEquals(listOf(original.copy(kind = WorshipKind.VESPERS, time = "18:00")), writes) }
    }

    @Test fun returningFromVisualHintsRestoresTheEarlierComparisonEvenWhenTheTimeHadNoMatch() {
        start()
        tap("observe_CUP", "reading_help_unsure", "reading_help_clock", "reading_help_by_time")
        input("reading_help_known_time", "0015")
        compose.onNodeWithText("По времени сложно определить службу.").assertExists()
        tap("reading_help_time_sights")
        compose.onNodeWithTag("compare_COMMUNION").assertDoesNotExist()
        tap("observe_READER", "reading_help_back", "reading_help_back")
        compose.onNodeWithTag("reading_help_known_time").assertTextContains("0015")
        tap("reading_help_back", "reading_help_back")
        compose.onNodeWithTag("compare_COMMUNION").assertExists()
        compose.runOnIdle { assertTrue(writes.isEmpty()) }
    }

    @Test fun correctingAnOldEntryDoesNotAdoptItsSavedTime() {
        start(original)
        tap("reading_help_kind")
        compose.onNodeWithTag("choose_LITURGY").assertIsSelected()
        compose.onNodeWithTag("choose_VESPERS").assertIsNotSelected()
        tap("choose_VESPERS", "reading_help_save")
        compose.runOnIdle { assertEquals(listOf(original.copy(kind = WorshipKind.VESPERS, time = null)), writes) }
    }

    @Test fun storageFailureDoesNotMarkAValidTimeAsInvalidOrPreventRetry() {
        start(original, saveSucceeds = false)
        input("reading_help_time", "815")
        compose.onNodeWithTag("reading_help_time").performImeAction()
        compose.runOnIdle { assertTrue(writes.isEmpty()) }
        tap("reading_help_save")
        compose.onNodeWithTag("reading_help_error").assertTextContains("Не удалось сохранить", substring = true)
        compose.onNodeWithTag("reading_help_time").assertTextContains("08:15")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        compose.onNodeWithTag("reading_help_save").assertIsEnabled()
        tap("reading_help_save")
        compose.runOnIdle { assertEquals(List(2) { original.copy(time = "08:15") }, writes) }
        input("reading_help_time", "820")
        compose.onNodeWithTag("reading_help_error").assertDoesNotExist()
    }

    @Test fun inspectingAndRejectingAnotherAnswerRestoresTheUnsavedDraft() {
        start(original)
        tap("reading_help_kind", "choose_VESPERS")
        input("reading_help_time", "1800")
        tap("reading_help_retry", "observe_CUP", "observed_GREAT_ENTRANCE", "reading_help_remember",
            "reading_help_back", "reading_help_retry", "reading_help_back")
        compose.onNodeWithTag("reading_help_time").assertTextContains("1800")
        compose.runOnIdle { assertTrue(writes.isEmpty()) }
        tap("reading_help_save")
        compose.runOnIdle { assertEquals(listOf(original.copy(kind = WorshipKind.VESPERS, time = "18:00")), writes) }
    }

    @Test fun aSecondVisitToHintsKeepsTheChosenMatinsPeriod() {
        start(original)
        tap("reading_help_kind", "choose_MATINS", "matins_morning",
            "reading_help_retry", "reading_help_back",
            "reading_help_retry", "reading_help_more", "observe_PRAYER", "reading_help_back", "reading_help_back")
        compose.runOnIdle { assertTrue(writes.isEmpty()) }
        tap("reading_help_save")
        compose.runOnIdle {
            assertEquals(listOf(original.copy(kind = WorshipKind.MATINS, time = null, eveningMatins = false)), writes)
        }
    }
}
