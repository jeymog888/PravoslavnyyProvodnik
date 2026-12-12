package ru.liturgyguide.ui

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.BeforeVisit
import ru.liturgyguide.service.ServiceMoments
import ru.liturgyguide.service.schedule.*
import java.time.Instant

class BeforeVisitTest {
    private val now = Instant.parse("2026-12-12T06:00:00Z")
    private val source = "https://church.example/services"
    private val church = Parish("selected", "Храм", "Храм", "Москва", "", "", "https://church.example/",
        "Europe/Moscow", source, "", "2026-12-01", "2026-12-30", emptyList(), "", "")
    private val current = InternetService("2026-12-12", "09:00", "Литургия", "liturgy")
    private val evening = current.copy(time = "17:00", title = "Всенощное бдение", kind = "service_block")
    private val tomorrow = current.copy(date = "2026-12-13")
    private val publication = SchedulePublication(church.id, church.timezone, church.website, source, now.toString(),
        listOf(tomorrow, current, evening))
    private val state = InternetScheduleState(church.id, InternetScheduleStatus.READY, sourceUrl = source, publication = publication)

    @Test fun theNextStartIsStrictlyFutureAndUsesTheChurchClock() {
        val today = requireNotNull(nextVisit(church, state, now))
        assertEquals(WorshipKind.VIGIL, today.kind)
        assertEquals(Instant.parse("2026-12-12T14:00:00Z"), today.startsAt)
        val later = now.plusSeconds(8 * 3600)
        val refreshed = state.copy(publication = publication.copy(fetchedAt = later.toString()))
        assertEquals("2026-12-13", nextVisit(church, refreshed, later)?.service?.date)
        assertNull(nextVisit(church, state, now.plusSeconds(86400)))
    }

    @Test fun anExplicitFutureDayIsIndependentOfAnEarlierEvening() {
        val date = java.time.LocalDate.parse(tomorrow.date)
        val chosen = requireNotNull(nextVisit(church, state, now, date))
        assertEquals(tomorrow.date, chosen.service.date)
        assertEquals(WorshipKind.LITURGY, chosen.kind)
        assertEquals(WorshipKind.VIGIL, nextVisit(church, state, now)?.kind)
        assertNull(nextVisit(church, state, now, date.plusDays(1)))
        val simultaneous = publication.copy(events = listOf(evening, tomorrow, tomorrow.copy(title = "Утреня")))
        assertNull(nextVisit(church, state.copy(publication = simultaneous), now, date))
        assertNull(nextVisit(church, state.copy(sourceHasWithdrawals = true), now, date))
    }

    @Test fun aQuestionableDateNeverBecomesAnInvitation() {
        val suspicious = listOf(state.copy(loading = true), state.copy(publicationRejected = true),
            state.copy(sourceHasWithdrawals = true), state.copy(sourceNeedsVerification = true),
            state.copy(parishId = "other"), state.copy(status = InternetScheduleStatus.UNAVAILABLE),
            state.copy(publication = publication.copy(knownPartial = true)),
            state.copy(publication = publication.copy(yearInferred = true)),
            state.copy(publication = publication.copy(fetchedAt = now.plusSeconds(2).toString())),
            state.copy(publication = publication.copy(fetchedAt = now.minusSeconds(172800).toString())))
        suspicious.forEach { assertNull(it.toString(), nextVisit(church, it, now)) }
        assertNull(nextVisit(null, state, now))
        assertNull(nextVisit(church, null, now))
    }

    @Test fun simultaneousOrCombinedServicesAreNotAssignedToOneBookOrSilentlySkipped() {
        for (future in listOf(listOf(evening, evening.copy(title = "Вечерня")),
            listOf(evening.copy(title = "Вечерня. Утреня")), listOf(evening.copy(title = "Молебен")),
            listOf(evening.copy(title = "Часы. Литургия")), listOf(evening.copy(title = "Вечернее богослужение")))) {
            val result = nextVisit(church, state.copy(publication = publication.copy(events = future + tomorrow)), now)
            assertNull(future.toString(), result)
        }
    }

    @Test fun onlyExplicitMorningOrdersNarrowTheManualTextList() {
        fun sequence(title: String, time: String = "09:00") =
            morningTexts(ru.liturgyguide.model.ParishService("2026-11-07", time, title, "service_block"))
        assertTrue(requireNotNull(sequence("Утреня. Часы. Литургия. Панихида")).hasHours)
        assertFalse(requireNotNull(sequence("Утреня. Литургия")).hasHours)
        assertNull(sequence("Утреня. Часы. Литургия", "17:00"))
        for (text in listOf("Утреня. Часы. Литургия отменена", "После утрени. Часы. Литургия",
            "Исповедь. Утреня. Литургия", "Утреня. Царские часы. Литургия", "Утреня. Два храма. Литургия",
            "Утреня. Литургия не совершается", "Часы. Исповедь. Божественная литургия"))
            assertNull(text, sequence(text))
    }

    @Test fun theChaliceOnTheMapOpensTheInvitationInsteadOfThePrecedingPrayer() {
        val kind = WorshipKind.LITURGY
        val chalice = guideStops(kind).single { it.sign == GuideSign.CUP }
        assertEquals(ru.liturgyguide.service.ReadingClue.COMMUNION, ServiceMoments.forService(kind)[chalice.start].clue)
    }

    @Test fun eachStopPointsAtARealPartAndEveryPreviewCueCanBeReached() {
        for (kind in WorshipKind.entries) {
            val parts = ServiceMoments.forService(kind)
            val stops = guideStops(kind)
            assertTrue(stops.size in 2..3)
            assertEquals(0, stops.first().start)
            assertTrue(stops.zipWithNext().all { (first, next) -> first.start < next.start })
            assertTrue(stops.all { it.label.isNotBlank() && it.start in parts.indices })
            val reading = BeforeVisit.reading(kind)
            assertTrue(listOf(reading.purpose, reading.invitation, reading.question, reading.meaning).all { it.isNotBlank() })
            reading.cue?.let { cue -> assertEquals(1, parts.count { it.clue == cue }) }
        }
    }
}
