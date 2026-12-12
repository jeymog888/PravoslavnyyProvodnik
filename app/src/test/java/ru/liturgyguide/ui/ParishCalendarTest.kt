package ru.liturgyguide.ui

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.service.schedule.*
import java.time.*

class ParishCalendarTest {
    private val now = Instant.parse("2026-12-31T22:00:00Z")
    private val day = LocalDate.of(2027, 1, 1)
    private val url = "https://parish.example/schedule"
    private val bundled = ParishService("2027-01-02", "09:00", "Литургия", "liturgy")
    private val church = Parish("nikola", "Никольский храм", "Никольский храм", "Москва", "", "",
        "https://parish.example/", "Europe/Moscow", url, "", "2026-12-01", "2027-01-31", listOf(bundled), "", "")
    private val early = InternetService("2027-01-01", "08:00", "Часы. Литургия", "service_block")
    private val evening = InternetService("2027-01-01", "17:00", "Всенощное бдение", "service_block")
    private val future = early.copy(date = "2027-01-03")
    private val publication = SchedulePublication(church.id, church.timezone, church.website, url, now.toString(),
        listOf(evening, early, future, early))
    private val state = InternetScheduleState(church.id, InternetScheduleStatus.READY, sourceUrl = url, publication = publication)

    @Test fun monthsStartOnMondayAndIncludeEachCivilDayExactlyOnce() {
        for (year in listOf(1900, 2000, 2021, 2026, 2027, 2028, 2100, 2199)) {
            for (number in 1..12) {
                val month = YearMonth.of(year, number)
                val weeks = calendarWeeks(month)
                assertTrue(weeks.size in 4..6)
                assertTrue(weeks.all { it.size == 7 })
                assertEquals((1..month.lengthOfMonth()).map(month::atDay), weeks.flatten().filterNotNull())
                weeks.forEach { week -> week.forEachIndexed { column, day ->
                    if (day != null) assertEquals(column + 1, day.dayOfWeek.value)
                } }
            }
        }
        assertEquals(4, calendarWeeks(YearMonth.of(2021, 2)).size)
        assertEquals(6, calendarWeeks(YearMonth.of(2026, 3)).size)
    }

    @Test fun markedDaysAndEntriesComeFromTheSameLocalEditionWithoutFillingTheGap() {
        val calendar = parishCalendar(church, state, now)
        assertEquals(day, calendar.today)
        assertEquals(listOf(day, day.plusDays(2)), calendar.byDate.keys.toList())
        assertEquals(listOf("08:00", "17:00"), calendar.byDate.getValue(day).entries.map { it.time })
        assertNull(calendar.byDate[day.plusDays(1)])
        assertEquals(day.plusDays(2), calendar.nearest(day.plusDays(1))?.date)
        assertEquals(day.plusDays(2), calendar.nearest(day.plusDays(3))?.date)
        assertNull(calendar.note)
        assertEquals(listOf(day.plusDays(2)), parishCalendar(church, state,
            Instant.parse("2027-01-01T21:00:00Z")).byDate.keys.toList())
    }

    @Test fun aDisplayedOccurrenceCannotSilentlyBecomeAnotherEditionOrAnotherDay() {
        val calendar = parishCalendar(church, state, now)
        val displayed = calendar.days.first().entries.last()
        assertTrue(calendar.permits(parishCalendar(church, state, now), day, displayed))
        assertFalse(calendar.permits(calendar, day.plusDays(2), displayed))
        assertFalse(calendar.permits(calendar, day, displayed.copy(kind = "liturgy")))
        assertFalse(calendar.permits(parishCalendar(church.copy(address = "Соседнее здание"), state, now), day, displayed))
        for (changed in listOf(state.copy(publicationRejected = true), state.copy(sourceNeedsVerification = true),
            state.copy(publication = publication.copy(fetchedAt = now.minusSeconds(1).toString())),
            state.copy(publication = publication.copy(knownPartial = true)), state.copy(status = InternetScheduleStatus.UNAVAILABLE),
            state.copy(sourceHasWithdrawals = true), state.copy(publication = publication.copy(events = listOf(early, future))))) {
            assertFalse(calendar.permits(parishCalendar(church, changed, now), day, displayed))
        }
    }

    @Test fun rejectedInvalidAndOldSourcesDoNotResurrectBundledRows() {
        for (bad in listOf(state.copy(parishId = "other"), state.copy(publicationRejected = true, publication = null),
            state.copy(sourceHasWithdrawals = true, publication = null), state.copy(sourceNeedsVerification = true),
            state.copy(siteBinding = ScheduleEntityIdentity.bind(church.copy(address = "Другая улица"),
                church.website, url, church.name, ScheduleBindingMethod.ARTICLE_SCOPE)),
            state.copy(publication = publication.copy(fetchedAt = Instant.MAX.toString())),
            state.copy(publication = publication.copy(parserRevision = 0)),
            state.copy(publication = publication.copy(timezone = "UTC")), state.copy(sourceUrl = "$url/other"),
            state.copy(publication = publication.copy(events = listOf(early.copy(date = "2026-12-31")))))) {
            assertTrue(parishCalendar(church, bad, now).days.isEmpty())
        }
        val flagged = parishCalendar(church, state.copy(publication = publication.copy(yearInferred = true,
            knownPartial = true), status = InternetScheduleStatus.UNAVAILABLE), now)
        assertTrue(requireNotNull(flagged.note).contains("Год не указан"))
        assertTrue(requireNotNull(flagged.note).contains("Часть записей"))
        assertTrue(requireNotNull(flagged.edition).saved)
    }

    @Test fun aBundledDayHonoursDateWindowDuplicatesTimezoneAndExactIdentity() {
        val invalid = bundled.copy(date = "2027-01-01", time = "27:00")
        val local = church.copy(schedule = listOf(bundled, bundled, invalid, bundled.copy(date = "2027-02-01")))
        val calendar = parishCalendar(local, null, now)
        assertEquals(listOf(bundled), calendar.days.single().entries)
        assertTrue(calendar.permits(calendar, day.plusDays(1), bundled))
        assertFalse(calendar.permits(parishCalendar(local.copy(sourceUrl = "$url/new"), null, now), day.plusDays(1), bundled))
        assertTrue(parishCalendar(local.copy(timezone = "bad/zone"), null, now).days.isEmpty())
        assertTrue(parishCalendar(local.copy(scheduleValidUntil = "2026-12-31"), null, now).days.isEmpty())
        val spring = local.copy(timezone = "Europe/Berlin", schedule = listOf(bundled.copy(date = "2027-03-28", time = "02:30")),
            scheduleValidUntil = "2027-03-28")
        assertTrue(parishCalendar(spring, null, now).days.isEmpty())
    }

    @Test fun inputMutationsCannotChangeTheDisplayedEdition() {
        val events = publication.events.toMutableList()
        val mutable = state.copy(publication = publication.copy(events = events))
        val displayed = parishCalendar(church, mutable, now)
        val original = displayed.days.first().entries.first()
        events.clear()
        assertEquals(2, displayed.byDate.getValue(day).entries.size)
        assertFalse(displayed.permits(parishCalendar(church, mutable, now), day, original))
    }
}
