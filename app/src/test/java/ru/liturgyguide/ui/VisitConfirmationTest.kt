package ru.liturgyguide.ui

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.LocalDate

class VisitConfirmationTest {
    private val now = Instant.parse("2026-12-12T05:59:58Z")
    private val today = LocalDate.parse("2026-12-12")
    private val church = Parish("selected", "Храм святителя Николая", "Никольский храм", "Москва",
        "ул. Садовая, 12", "", "https://parish.example/", "Europe/Moscow",
        "https://parish.example/services", "", "2026-12-01", "2026-12-31", emptyList(), "", "")
    private val first = InternetService(today.toString(), "09:00", "Литургия", "liturgy")
    private val later = first.copy(time = "10:00")
    private val tomorrow = first.copy(date = today.plusDays(1).toString())
    private val publication = SchedulePublication(church.id, church.timezone, church.website, church.sourceUrl,
        now.toString(), listOf(first, later, tomorrow))
    private val ready = InternetScheduleState(church.id, InternetScheduleStatus.READY,
        sourceUrl = church.sourceUrl, publication = publication)

    @Test fun onlyTheSameOccurrenceAtTheSameChurchAndSourceCanOpen() {
        val shown = requireNotNull(nextVisit(church, ready, now))
        fun permits(owner: Parish = church, state: InternetScheduleState = ready) =
            shown.confirmedAt(owner, state, now, today, today)
        assertTrue(permits())
        assertFalse(permits(church.copy(address = "ул. Лесная, 8")))
        assertFalse(permits(church.copy(id = "other")))
        val moved = "https://parish.example/another"
        assertFalse(permits(state = ready.copy(sourceUrl = moved, publication = publication.copy(sourceUrl = moved))))
        assertFalse(permits(state = ready.copy(sourceHasWithdrawals = true)))
        assertFalse(permits(state = ready.copy(publication = publication.copy(events = listOf(later, tomorrow)))))
        assertFalse(permits(state = ready.copy(publication = publication.copy(knownPartial = true))))
        assertFalse(permits(state = ready.copy(publication = publication.copy(yearInferred = true))))
        assertFalse(shown.confirmedAt(church, ready, now, today.plusDays(1), today))
    }

    @Test fun startExpiryAndParishMidnightAreCheckedAtTheTap() {
        val shown = requireNotNull(nextVisit(church, ready, now))
        assertTrue(shown.confirmedAt(church, ready, shown.startsAt.minusMillis(1), today, today))
        assertFalse(shown.confirmedAt(church, ready, shown.startsAt, today, today))
        val expiring = ready.copy(publication = publication.copy(fetchedAt = now.minusSeconds(86400).toString()))
        assertTrue(shown.confirmedAt(church, expiring, now, today, today))
        assertFalse(shown.confirmedAt(church, expiring, now.plusMillis(1), today, today))
        val day = today.plusDays(1)
        val next = requireNotNull(nextVisit(church, ready, now, day))
        val midnight = Instant.parse("2026-12-12T21:00:00Z")
        assertTrue(next.confirmedAt(church, ready, midnight.minusMillis(1), day, today))
        assertFalse(next.confirmedAt(church, ready, midnight, day, today))
    }
}
