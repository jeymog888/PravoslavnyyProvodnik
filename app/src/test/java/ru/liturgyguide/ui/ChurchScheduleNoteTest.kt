package ru.liturgyguide.ui

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.schedule.InternetScheduleState
import ru.liturgyguide.service.schedule.InternetScheduleStatus
import ru.liturgyguide.service.schedule.ScheduleSourceChangeBlock

class ChurchScheduleNoteTest {
    private val church = Parish("selected", "Храм", "Храм", "Москва", "", "", "https://parish.example/",
        "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val status = InternetScheduleState(church.id, InternetScheduleStatus.UNSUPPORTED, website = church.website)

    private fun note(state: InternetScheduleState, canImport: Boolean = true, partial: Boolean = false) =
        churchScheduleNote(church, state, hasSource = true, knownPartial = partial, canClarify = true, canImport = canImport)

    @Test fun rejectionKeepsTheReasonAndDoesNotAssumeAllServicesWereCancelled() {
        val rejected = status.copy(publicationRejected = true)
        assertEquals("Прежнее расписание больше не подтверждено. Перед поездкой свяжитесь с храмом.", note(rejected))
        val withdrawal = rejected.copy(sourceHasWithdrawals = true)
        assertTrue(requireNotNull(note(withdrawal)).contains("отмены или изменения"))
        val unknown = rejected.copy(sourceNeedsVerification = true)
        assertTrue(requireNotNull(note(unknown)).contains("относится к этому храму"))
        assertEquals(scheduleEmptyDescription(rejected), note(unknown.copy(sourceChangeBlock = ScheduleSourceChangeBlock.CONFLICT)))
    }

    @Test fun aSeparateHistoryWarningIsNotRepeatedAndNeverHidesAnotherReason() {
        val withdrawal = status.copy(sourceHasWithdrawals = true)
        assertTrue(requireNotNull(note(withdrawal)).contains("отмены или изменения"))
        val withNotice = withdrawal.copy(sourceChangeBlock = ScheduleSourceChangeBlock.HISTORY)
        assertNull(note(withNotice))
        assertTrue(requireNotNull(note(withNotice.copy(publicationRejected = true))).contains("больше не подтверждено"))
        assertTrue(requireNotNull(note(withNotice.copy(loading = true))).contains("Проверяем"))
    }

    @Test fun anImportSuggestionNeedsAnAvailableActionAndNeverSupersedesAPartialScheduleWarning() {
        assertTrue(requireNotNull(note(status)).contains("фото расписания"))
        assertFalse(requireNotNull(note(status, canImport = false)).contains("фото"))
        assertEquals(scheduleEmptyDescription(status, knownPartial = true), note(status, partial = true))
    }
}
