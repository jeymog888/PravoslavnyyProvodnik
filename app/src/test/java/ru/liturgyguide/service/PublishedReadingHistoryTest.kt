package ru.liturgyguide.service

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.LocalDate

class PublishedReadingHistoryTest {
    private val website = "https://example.org/"
    private val page = website + "week/"
    private val church = Parish("one", "Никольский храм", "Никольский храм", "Москва",
        "", "", website, "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val now = Instant.parse("2026-12-12T15:00:00Z")
    private fun event(day: String, time: String = "17:00") = InternetService(day, time, "Вечерня", "service")
    private val publication = SchedulePublication(church.id, church.timezone, website, page, now.toString(),
        listOf("2026-09-10", "2026-11-28", "2026-12-05", "2026-12-12", "2026-12-19").map { event(it) })
    private val online = InternetScheduleState(church.id, InternetScheduleStatus.READY, website, page, publication = publication)
    private fun update(state: InternetScheduleState, old: String? = null, parish: Parish = church) =
        PublishedReadingHistory.update(parish, state, now, old)

    @Test fun pastPublicationsCanSurviveRotatingWeekPagesButDoNotCreateTodaysOccurrence() {
        val data = update(online)
        assertEquals(listOf("2026-11-28", "2026-12-05"), data.previous.map { it.date })
        val next = website + "new/"
        val result = update(online.copy(sourceUrl = next, publication = publication.copy(sourceUrl = next, events = emptyList())), data.encoded)
        assertEquals(data.previous, result.previous)
        assertFalse(requireNotNull(result.encoded).contains("2026-12-12"))
        val day = LocalDate.parse("2026-12-12")
        val suggested = ServiceReadingSuggestions.rank(church, now, day, previousPublications = result.previous).first()
        assertEquals(WorshipKind.VESPERS, suggested.kind)
        assertNull(suggested.observedTime)
        assertTrue(PublishedSchedule.forDate(church, day).isEmpty())
    }

    @Test fun correctionsReplaceADayAndCrossBuildingOrContradictoryEvidenceIsForgotten() {
        val original = update(online).encoded
        val changed = update(online.copy(publication = publication.copy(events = listOf(event("2026-12-05", "16:30")))), original)
        assertEquals(listOf("17:00", "16:30"), changed.previous.map { it.time })
        val offline = online.copy(status = InternetScheduleStatus.UNAVAILABLE, publication = null)
        assertEquals(changed.previous, update(offline, changed.encoded).previous)
        assertTrue(update(offline, changed.encoded, church.copy(address = "Другая улица")).previous.isEmpty())
        assertNull(update(offline.copy(website = "https://different.org/"), original).encoded)
        for (blocked in listOf(online.copy(publicationRejected = true), online.copy(sourceHasWithdrawals = true),
            online.copy(sourceNeedsVerification = true), online.copy(sourceChangeBlock = ScheduleSourceChangeBlock.CONFLICT),
            online.copy(parishId = "two"), online.copy(publication = publication.copy(timezone = "UTC"))))
            assertNull(update(blocked, original).encoded)
    }

    @Test fun malformedOrAmbiguousInputCannotTeachTheRanker() {
        for (invalid in listOf(publication.copy(yearInferred = true), publication.copy(knownPartial = true),
            publication.copy(parserRevision = 0), publication.copy(fetchedAt = now.plusSeconds(1).toString()),
            publication.copy(events = listOf(event("2026-12-05", "29:30"), event("2026-12-32"))))) {
            assertTrue(update(online.copy(publication = invalid), "{").previous.isEmpty())
        }
    }

    @Test fun theParishCivilDayControlsWhenAServiceBecomesHistory() {
        val old = update(online).encoded
        val atMidnight = PublishedReadingHistory.update(church, online.copy(status = InternetScheduleStatus.UNAVAILABLE),
            Instant.parse("2026-12-12T21:00:00Z"), old)
        assertEquals("2026-12-12", atMidnight.previous.last().date)
        assertTrue(PublishedReadingHistory.update(church, online, Instant.parse("2027-03-01T10:00:00Z"), old).previous.isEmpty())
    }
}
