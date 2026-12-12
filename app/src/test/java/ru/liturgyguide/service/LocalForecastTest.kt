package ru.liturgyguide.service

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind.*
import ru.liturgyguide.service.schedule.RegularScheduleOccurrence
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class LocalForecastTest {
    private val church = Parish("selected", "Храм", "Храм", "Казань", "", "", "", "Europe/Moscow",
        "", "", "2026-12-01", "2026-12-20", emptyList(), "", "")
    private val saturday = LocalDate.of(2026, 12, 12)
    private val now = Instant.parse("2026-12-12T15:00:00Z")
    private val morning = LocalTime.of(9, 0)
    private val evening = LocalTime.of(18, 0)
    private fun row(day: LocalDate, time: LocalTime, title: String) =
        ParishService(day.toString(), time.toString(), title, "service_block")
    private fun rule(day: LocalDate, time: LocalTime, title: String) =
        RegularScheduleOccurrence(day, time, title, "По субботам в $time $title", "https://example.org/")

    @Test fun visitorGetsTheLocalBookWithoutAnAccountOrAnInventedStart() {
        val today = ServiceReadingSuggestions.forVisitor(saturday, evening)
        val tomorrow = ServiceReadingSuggestions.forVisitor(saturday.plusDays(1), morning)
        assertEquals(VIGIL, today.first().kind)
        assertEquals(LITURGY, tomorrow.first().kind)
        assertEquals(tomorrow.first().key.date, today.first().key.date)
        assertTrue((today + tomorrow).all { it.observedTime == null && it.timeNote == null })
        assertFalse(ServiceReadingSuggestions.forVisitor(saturday, LocalTime.of(2, 0)).any { it.hasBasis })
        assertTrue(ServiceReadingSuggestions.forVisitor(LocalDate.of(1899, 1, 1), evening).isEmpty())
    }

    @Test fun allCluesStayAvailableEvenWhenTheMostLikelyOneIsWrong() {
        val morningClues = ServiceReadingSuggestions.cluesFor(ServiceReadingSuggestions.forVisitor(saturday, morning))
        val eveningClues = ServiceReadingSuggestions.cluesFor(ServiceReadingSuggestions.forVisitor(saturday, evening))
        assertEquals(ReadingClue.COMMUNION, morningClues.first())
        assertEquals(ReadingClue.QUIET_LIGHT, eveningClues.first())
        for (answers in listOf(morningClues, eveningClues, ServiceReadingSuggestions.cluesFor(emptyList()))) {
            assertEquals(ReadingClue.entries.size, answers.size)
            assertEquals(ReadingClue.entries.toSet(), answers.toSet())
        }
        val contrary = ServiceReadingSuggestions.recognize(ReadingClue.CREED, saturday, evening).single()
        assertEquals(LITURGY, contrary.kind)
        assertEquals(saturday.toString(), contrary.key.date)
        val sunset = ServiceReadingSuggestions.recognize(ReadingClue.QUIET_LIGHT, saturday, morning).single()
        assertEquals(VESPERS, sunset.kind)
        assertEquals(saturday.plusDays(1).toString(), sunset.key.date)
    }

    @Test fun directAnswersHavePriorityAndNeverCarryAnUnrelatedStartOrHistoryNote() {
        val appointments = (0L..3L).map { ReadingObservation(church.id, saturday.minusWeeks(it), LITURGY, morning) }
        val result = ServiceReadingSuggestions.rank(church, now, saturday, appointments, ReadingClue.CREED,
            time = evening, regular = listOf(rule(saturday, evening, "Вечерня"))).single()
        assertEquals(LITURGY, result.kind)
        assertNull(result.observedTime)
        assertNull(result.timeNote)
    }

    @Test fun knownStartPrefersDatedEntryThenUsualRuleOverCalendarWithoutBecomingAPersonalStart() {
        val schedule = listOf(row(saturday, morning, "Утреня"))
        val rules = listOf(rule(saturday, morning, "Третий час"))
        val local = ServiceReadingSuggestions.rank(church.copy(schedule = schedule), now, saturday, time = morning, regular = rules)
        assertEquals(MATINS, local.single().kind)
        assertTrue(local.single().reason.contains("расписании храма"))
        val weekly = ServiceReadingSuggestions.rank(church, now, saturday, time = morning, regular = rules)
        assertEquals(HOUR3, weekly.single().kind)
        assertTrue(weekly.single().reason.contains("не подтверждено"))
        assertTrue((local + weekly).none { it.observedTime != null || it.timeNote != null })
    }

    @Test fun weeklyRulesNeverLeakAcrossDatesOrOverrideFeastAndDatedInformation() {
        val christmas = LocalDate.of(2027, 1, 7)
        val ordinary = rule(saturday, morning, "Утреня")
        assertEquals(LITURGY, ServiceReadingSuggestions.rank(church, now, christmas, time = morning,
            regular = listOf(ordinary.copy(date = christmas))).first().kind)
        assertEquals(LITURGY, ServiceReadingSuggestions.rank(church, now, saturday, time = morning,
            regular = listOf(ordinary.copy(date = saturday.minusWeeks(1)))).first().kind)
        assertEquals(LITURGY, ServiceReadingSuggestions.rank(church.copy(schedule = listOf(
            row(saturday, evening, "Всенощное бдение"))), now, saturday, time = morning,
            regular = listOf(ordinary)).first().kind)
    }

    @Test fun aGroupOrConfessionStartCannotBeRecastAsALiturgyStart() {
        for (name in listOf("Часы. Литургия", "Исповедь", "Вечерня. Утреня", "Вечернее богослужение")) {
            val parish = church.copy(schedule = listOf(row(saturday, morning, name)))
            assertTrue(name, ServiceReadingSuggestions.rank(parish, now, saturday, time = morning).none { it.hasBasis })
            assertTrue(name, ServiceReadingSuggestions.rank(church, now, saturday, time = morning,
                regular = listOf(rule(saturday, morning, name))).none { it.hasBasis })
        }
    }

    @Test fun aRecentEntryGuidesUnsureReadersWithoutClaimingAServiceIsInProgress() {
        val parish = church.copy(schedule = listOf(row(saturday, LocalTime.of(17, 0), "Вечерня"),
            row(saturday, LocalTime.of(17, 55), "Утреня"), row(saturday, LocalTime.of(18, 30), "Первый час")))
        val recent = ServiceReadingSuggestions.rank(parish, now, saturday).single()
        assertEquals(MATINS, recent.kind)
        assertEquals(saturday.plusDays(1).toString(), recent.key.date)
        assertTrue(recent.reason.contains("17:55"))
        assertNull(recent.observedTime)
        val weekly = ServiceReadingSuggestions.rank(church, now, saturday, regular = listOf(
            rule(saturday, LocalTime.of(17, 0), "Вечерня"))).single()
        assertEquals(VESPERS, weekly.kind)
        assertNull(weekly.observedTime)
        assertEquals(VIGIL, ServiceReadingSuggestions.rank(church, now, saturday, regular = listOf(
            rule(saturday, morning, "Утреня"))).first().kind)
    }

    @Test fun anExplicitTimeDoesNotUseAnEntireMorningAsEvidence() {
        val old = (1L..4L).map { ReadingObservation(church.id, saturday.minusWeeks(it), MATINS, LocalTime.of(7, 0)) }
        val early = ServiceReadingSuggestions.rank(church, now, saturday, old, time = LocalTime.of(7, 10))
        val late = ServiceReadingSuggestions.rank(church, now, saturday, old, time = LocalTime.of(11, 0))
        assertEquals(MATINS, early.first().kind)
        assertEquals(LITURGY, late.first().kind)
        assertTrue(late.none { it.timeNote != null })
    }

    @Test fun twoIndependentPublishedDatesCountOnceEachAndNeverPopulateAnAgendaOrTimer() {
        val first = row(saturday.minusWeeks(1), evening, "Девятый час")
        val unrelated = listOf(first, first, row(saturday, evening, "Девятый час"),
            row(saturday.plusWeeks(1), evening, "Девятый час"), row(saturday.minusWeeks(9), evening, "Девятый час"),
            row(saturday.minusDays(8), evening, "Девятый час"), row(saturday.minusWeeks(3), morning, "Девятый час"))
        assertEquals(VIGIL, ServiceReadingSuggestions.rank(church, now, saturday, previousPublications = unrelated).first().kind)
        val both = unrelated + row(saturday.minusWeeks(2), evening, "Девятый час")
        val match = ServiceReadingSuggestions.rank(church, now, saturday, previousPublications = both).first()
        assertEquals(HOUR9, match.kind)
        assertTrue(match.reason.contains("расписании храма"))
        assertTrue(match.timeNote.orEmpty().contains("18:00"))
        assertNull(match.observedTime)
        assertTrue(church.schedule.isEmpty())
    }

    @Test fun aCorrectedDayDoesNotBringBackTheRemovedSecondServiceFromTheBundle() {
        val previous = saturday.minusWeeks(1)
        val retained = row(previous, morning, "Литургия")
        val bundled = church.copy(scheduleValidFrom = "2026-11-01", schedule = listOf(
            retained, row(previous, evening, "Девятый час"), row(saturday.minusWeeks(2), evening, "Девятый час")))
        assertEquals(HOUR9, ServiceReadingSuggestions.rank(bundled, now, saturday).first().kind)
        val corrected = ServiceReadingSuggestions.rank(bundled, now, saturday, previousPublications = listOf(retained))
        assertEquals(VIGIL, corrected.first().kind)
        assertFalse(corrected.any { it.kind == HOUR9 })
        assertTrue(corrected.all { it.observedTime == null && it.timeNote == null })
    }

    @Test fun aPartialBundleCanDescribeTodayButCannotEstablishAPattern() {
        val past = (1L..2L).map { row(saturday.minusWeeks(it), evening, "Девятый час") }
        val partial = church.copy(scheduleValidFrom = "2026-11-01", schedule = past, scheduleKnownPartial = true)
        assertEquals(VIGIL, ServiceReadingSuggestions.rank(partial, now, saturday).first().kind)
        val dated = partial.copy(schedule = past + row(saturday, evening, "Вечерня"))
        assertEquals(VESPERS, ServiceReadingSuggestions.rank(dated, now, saturday).single().kind)
        assertEquals(HOUR9, ServiceReadingSuggestions.rank(partial, now, saturday, previousPublications = past).first().kind)
    }

    @Test fun aRepeatedNearbyStartBeatsMoreNumerousDistantStartsEvenAcrossTheSevenOclockBoundary() {
        val early = (1L..2L).map { ReadingObservation(church.id, saturday.minusWeeks(it), MATINS, LocalTime.of(6, 55)) }
        val habits = (3L..6L).map { ReadingObservation(church.id, saturday.minusWeeks(it), LITURGY, LocalTime.of(10, 0)) }
        fun pick(clock: String) = ServiceReadingSuggestions.rank(church, now, saturday, early + habits, time = LocalTime.parse(clock)).first()
        assertEquals(MATINS, pick("07:05").kind)
        assertEquals(LITURGY, pick("09:55").kind)
        assertNull(pick("07:05").observedTime)
    }

    @Test fun anUntimedPersonalChoiceRetainsTheChosenBookDateAndDoesNotContaminateTheOtherPeriod() {
        val future = saturday.plusDays(2)
        val eveningChoice = PersonalReading(church.id, future.toString(), MATINS, eveningMatins = true).observation()
        val picked = ServiceReadingSuggestions.rank(church, now, future, listOf(eveningChoice)).first()
        assertEquals(MATINS, picked.kind)
        assertEquals(future.plusDays(1).toString(), picked.key.date)
        val previous = (1L..2L).map { eveningChoice.copy(date = saturday.minusWeeks(it)) }
        assertEquals(MATINS, ServiceReadingSuggestions.rank(church, now, saturday, previous).first().kind)
        assertEquals(LITURGY, ServiceReadingSuggestions.rank(church, now.minusSeconds(9 * 3600), saturday, previous).first().kind)
    }

    @Test fun matinsOnDifferentBookDatesCannotManufactureAWeeklyPattern() {
        val future = saturday.plusWeeks(1)
        fun entry(weeks: Long, time: LocalTime) = ReadingObservation(church.id, saturday.minusWeeks(weeks), MATINS, time)
        fun guess(history: List<ReadingObservation>) =
            ServiceReadingSuggestions.rank(church, now, future, history).first()
        val mixed = listOf(entry(1, morning), entry(2, evening))
        val repeated = mixed + entry(3, evening)
        assertEquals(VIGIL, guess(emptyList()).kind)
        assertEquals(VIGIL, guess(mixed + entry(2, evening)).kind)
        assertEquals(MATINS, guess(repeated).kind)
        assertEquals(future.plusDays(1).toString(), guess(repeated).key.date)
        assertNull(guess(repeated).observedTime)
        val both = repeated + entry(4, morning)
        assertEquals(VIGIL, guess(both).kind)
        for (start in listOf(morning, evening)) {
            val result = ServiceReadingSuggestions.rank(church, now, future, both, time = start).first()
            assertEquals(MATINS, result.kind)
            assertEquals((if (start == morning) future else future.plusDays(1)).toString(), result.key.date)
        }
    }

    @Test fun exceptionalOrdersAndFeastEvesDoNotInheritAnOrdinaryTimetable() {
        for (day in listOf("2027-01-06","2027-01-07","2027-03-10","2027-03-12","2027-03-17",
            "2027-04-30","2027-05-01","2027-05-02","2027-05-03","2027-05-08","2029-01-05")) {
            assertFalse(day, ServiceReadingSuggestions.mayUseWeeklySchedule(LocalDate.parse(day)))
        }
        assertTrue(ServiceReadingSuggestions.mayUseWeeklySchedule(saturday))
        for (day in listOf("2027-03-10", "2027-03-12", "2027-04-30", "2027-05-01")) {
            assertTrue(day, ServiceReadingSuggestions.forVisitor(LocalDate.parse(day), morning).none { it.hasBasis })
        }
        val brightWeek = ServiceReadingSuggestions.forVisitor(LocalDate.of(2027, 5, 3), morning)
        assertEquals(LITURGY, brightWeek.single().kind)
        assertFalse(brightWeek.any { it.kind == HOUR3 || it.kind == HOUR6 })
    }

    private fun group(week: Long, name: String) = row(saturday.minusWeeks(week), morning, name)

    private fun withGroups(previous: List<ParishService>, minutes: Long = 15) =
        ServiceReadingSuggestions.rank(church, now.minusSeconds(9 * 3600).plusSeconds(60 * minutes), saturday,
            previousPublications = previous)

    @Test fun recurringOpeningUsesDistinctDaysAcrossTheBundleAndTheRecentPublication() {
        val first = group(1, "Часы. Литургия")
        val second = group(2, first.title)
        val clock = now.minusSeconds(9 * 3600).plusSeconds(15 * 60)
        fun options(bundled: List<ParishService>, refreshed: List<ParishService>) = ServiceReadingSuggestions.rank(
            church.copy(scheduleValidFrom = "2026-11-01", schedule = bundled), clock, saturday,
            previousPublications = refreshed)
        assertEquals(HOUR3, options(listOf(second), listOf(first)).first().kind)
        assertEquals(HOUR3, options(listOf(first, second), emptyList()).first().kind)
        assertEquals(LITURGY, options(listOf(first), listOf(first)).first().kind)
        assertEquals(LITURGY, options(listOf(first, second), listOf(first.copy(title = "Исповедь"))).first().kind)
    }

    @Test fun matchingSeriesAreRecognizedByWhatUsuallyComesFirst() {
        for ((name, kind) in listOf("Часы.Литургия.Панихида" to HOUR3,
            "Часы. Исповедь. Божественная литургия" to HOUR3,
            "Утреня. Часы. Литургия. Панихида" to MATINS,
            "Утреня.Литургия.Молебен.Заупокойная лития" to MATINS,
            "Полиелейная утреня(помазание).Литургия" to MATINS)) {
            val series = (1L..2L).map { group(it, name) }
            val choices = withGroups(series)
            assertEquals(name, kind, choices.first().kind)
            assertTrue(choices.first().reason.contains("Порядок мог измениться"))
            assertTrue(choices.all { it.observedTime == null && it.timeNote == null })
            assertEquals(saturday.toString(), choices.first().key.date)
            assertFalse(withGroups(series, 65).any { it.reason.contains("Порядок мог измениться") })
            assertFalse(ServiceReadingSuggestions.rank(church, now, saturday, time = morning,
                previousPublications = series).any { it.reason.contains("Порядок мог измениться") })
        }
    }

    @Test fun aSingleAmbiguousOrChangedSeriesNeverEstablishesAnOpening() {
        val one = group(1, "Часы. Литургия")
        val two = group(2, one.title)
        for (samples in listOf(listOf(one, one), listOf(one, group(2, "Утреня. Литургия")),
            listOf(one, two, group(1, "Исповедь")), listOf(two, group(1, "Часы. Литургия отменена")),
            listOf(one, group(9, one.title)), listOf(one, two.copy(date = saturday.minusDays(8).toString())),
            listOf(one, two.copy(date = saturday.plusWeeks(1).toString())),
            listOf(one, two.copy(time = "07:00")), listOf(one, two.copy(title = "Царские часы. Литургия")))) {
            assertFalse(samples.toString(), withGroups(samples).any { it.reason.contains("Порядок мог измениться") })
        }
    }

    @Test fun confessionDoesNotByItselfIdentifyAnHourOrLiturgy() {
        for (name in listOf("Часы. Исповедь", "Исповедь. Часы. Литургия", "Часы. Исповедь. Литургия отменена",
            "Царские часы. Исповедь. Божественная литургия", "Часы. Исповедь. Шестой час. Литургия")) {
            val series = (1L..2L).map { group(it, name) }
            assertFalse(name, withGroups(series).any { it.reason.contains("Порядок мог измениться") })
        }
        val date = church.copy(schedule = listOf(group(0, "Часы. Исповедь. Божественная литургия")))
        assertTrue(ServiceReadingSuggestions.rank(date, now, saturday, time = morning).none { it.hasBasis })
    }

    @Test fun observedPrayerOrCurrentPublicationTrumpsTheUsualOpening() {
        val past = (1L..2L).map { group(it, "Часы. Литургия") }
        val clock = now.minusSeconds(9 * 3600)
        val current = church.copy(schedule = listOf(row(saturday, morning, "Утреня")))
        assertEquals(MATINS, ServiceReadingSuggestions.rank(current, clock, saturday, previousPublications = past).single().kind)
        assertEquals(LITURGY, ServiceReadingSuggestions.rank(church, clock, saturday, clue = ReadingClue.CREED,
            previousPublications = past).single().kind)
        assertEquals(LITURGY, ServiceReadingSuggestions.rank(church, clock, saturday, feastDates = setOf(saturday),
            previousPublications = past).first().kind)
    }
}
