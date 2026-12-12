package ru.liturgyguide.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.schedule.ImageScheduleFixture
import ru.liturgyguide.service.schedule.ScheduleDocument
import ru.liturgyguide.service.schedule.ScheduleDocumentLine
import ru.liturgyguide.service.schedule.ScheduleDocumentPage
import java.time.LocalDate

class LocalPosterReaderTest {
    private val church = Parish("nicholas", "Никольский храм", "Никольский храм", "Москва", "Адрес", "", "",
        "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val today = LocalDate.of(2026, 11, 10)
    private fun page(vararg lines: String) = ScheduleDocumentPage(lines.map { ScheduleDocumentLine(it) })
    private fun poster(vararg pages: ScheduleDocumentPage) = ScheduleDocument("local:poster", "pdf", pages.toList())

    @Test fun singleServiceHasOneOriginalPageAndKeepsLocalTime() {
        val pages = poster(page("Ноябрь 2026", "14 Сб. 18.00 Всенощное бдение"),
            page("Ноябрь 2026", "15 Вс. 9.30 Литургия"))
        val choices = personalPosterChoices(pages, church, today)
        assertEquals(listOf(0, 1), choices.map { it.page })
        assertEquals(listOf("18:00", "09:30"), choices.map { it.reading.time })
        assertEquals(listOf(WorshipKind.VIGIL, WorshipKind.LITURGY), choices.map { it.reading.kind })
        assertEquals(listOf("2026-11-14", "2026-11-15"), choices.map { it.reading.date })
    }

    @Test fun noChoicesForForeignBuildingTruncationOrDuplicatePhysicalPage() {
        val own = page("Ноябрь 2026", "15 Вс. 9.30 Литургия")
        listOf(poster(own, own), poster(own.copy(sourceTruncated = true)), poster(page("Казанский храм"), own)).forEach {
            assertTrue(personalPosterChoices(it, church, today).isEmpty())
        }
    }

    @Test fun noChoiceForInferredYearOldStyleExplicitZoneCompoundOrCancelledRow() {
        listOf(page("Ноябрь", "15 Вс. 9.30 Литургия"),
            page("Ноябрь 2026, по старому стилю", "15 Вс. 9.30 Литургия"),
            page("Ноябрь 2026 (МСК)", "15 Вс. 9.30 Литургия"),
            page("Ноябрь 2026", "15 Вс. 9.30 Часы. Литургия"),
            page("Ноябрь 2026", "15 Вс. 9.30 Литургия отменена")).forEach {
            assertTrue(personalPosterChoices(poster(it), church, today).isEmpty())
        }
    }

    @Test fun actualPhotographedParishTableHasItsOwnRowsButNotTheDetachedContinuation() {
        val fixture = ImageScheduleFixture
        fun choices(page: Int) = personalPosterChoices(fixture.document(page).copy(sourceUrl = "local:poster"),
            fixture.parish, fixture.today)
        assertTrue(choices(1).any { it.reading.date == "2026-11-12" &&
            it.reading.time == "08:00" && it.reading.kind == WorshipKind.LITURGY })
        assertTrue(choices(2).isEmpty())
        assertTrue(choices(3).isEmpty())
    }

    @Test fun repeatedCivilTimeRequiresManualEntry() {
        val fold = poster(page("Октябрь 2026", "25 Вс. 02.30 Литургия"))
        val berlin = church.copy(timezone = "Europe/Berlin")
        assertTrue(personalPosterChoices(fold, berlin, LocalDate.of(2026, 10, 23)).isEmpty())
    }
}
