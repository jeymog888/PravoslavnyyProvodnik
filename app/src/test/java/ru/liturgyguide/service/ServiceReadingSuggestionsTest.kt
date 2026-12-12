package ru.liturgyguide.service

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.model.WorshipKind.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ServiceReadingSuggestionsTest {
    private val parish = Parish("selected", "Церковь Николая Чудотворца", "Никольский храм", "Казань",
        "", "", "", "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val date = LocalDate.of(2026, 12, 12)
    private val now = date.atTime(19, 30).atZone(ZoneId.of(parish.timezone)).toInstant()

    private fun rank(day: LocalDate = date, hour: Int? = null, clue: ReadingClue? = null,
                     history: List<ReadingObservation> = emptyList(), church: Parish = parish) =
        ServiceReadingSuggestions.rank(church, now, day, history, clue, time = hour?.let { LocalTime.of(it, 0) })

    @Test fun saturdayEveningAndSundayMorningChooseDifferentBooksInTheSameParish() {
        val saturday = rank().first()
        val sunday = rank(day = date.plusDays(1), hour = 9).first()
        assertEquals(VIGIL, saturday.kind)
        assertEquals("2026-12-13", saturday.key.date)
        assertEquals(LITURGY, sunday.kind)
        assertEquals(saturday.key.date, sunday.key.date)
        assertEquals("34", sunday.key.churchType)
        assertNull(saturday.observedTime)
        assertNull(saturday.timeNote)
        assertTrue(parish.schedule.isEmpty())
    }

    @Test fun usesSelectedBuildingTimeZoneAndNeverBorrowsCurrentClockForTomorrow() {
        val fixed = Instant.parse("2026-12-12T08:30:00Z")
        val moscow = ServiceReadingSuggestions.rank(parish, fixed, date)
        val vladivostok = ServiceReadingSuggestions.rank(parish.copy(timezone = "Asia/Vladivostok"), fixed, date)
        assertEquals(LITURGY, moscow.first().kind)
        assertEquals(VIGIL, vladivostok.first().kind)
        assertEquals(LITURGY, ServiceReadingSuggestions.rank(parish, now, date.plusDays(1)).first().kind)
        assertEquals(LITURGY, ServiceReadingSuggestions.rank(parish.copy(timezone = "invalid"), now, date.plusDays(1)).first().kind)
    }

    @Test fun guestOnlyNeedsAClueAndDeviceTime() {
        val early = ServiceReadingSuggestions.recognize(ReadingClue.SIX_PSALMS, date, LocalTime.of(6, 0)).single()
        val late = ServiceReadingSuggestions.recognize(ReadingClue.SIX_PSALMS, date, LocalTime.of(18, 0)).single()
        assertEquals(MATINS, early.kind)
        assertEquals(date.toString(), early.key.date)
        assertEquals(date.plusDays(1).toString(), late.key.date)
        assertNull(late.observedTime)
        assertEquals(LITURGY, ServiceReadingSuggestions.recognize(ReadingClue.CHERUBIC, date, LocalTime.NOON).single().kind)
    }

    @Test fun explicitCluesLeadToActualBooksAheadOfHabitOrCalendar() {
        val old = listOf(1L, 2L).map { ReadingObservation(parish.id,date.minusWeeks(it),HOUR9,LocalTime.of(18,0)) }
        assertEquals(listOf(LITURGY), rank(clue = ReadingClue.COMMUNION, history = old).map { it.kind })
        assertEquals(listOf(LITURGY), rank(clue = ReadingClue.CHERUBIC, history = old).map { it.kind })
        assertEquals(listOf(HOUR3, HOUR6), rank(clue = ReadingClue.BEFORE_LITURGY, history = old).map { it.kind })
        assertEquals(listOf(MATINS), rank(clue = ReadingClue.SIX_PSALMS, history = old).map { it.kind })
        assertEquals(listOf(HOUR3,HOUR6), rank(clue = ReadingClue.BEFORE_LITURGY).take(2).map { it.kind })
        assertEquals(MATINS, rank(clue = ReadingClue.SIX_PSALMS).first().kind)
        val evening = rank(clue = ReadingClue.EVENING_PRAYER)
        assertEquals(listOf(VESPERS,MATINS),evening.take(2).map { it.kind })
        assertTrue(evening.take(2).all { it.key.date == date.plusDays(1).toString() })
        assertTrue(evening.all { it.key.isValid() && it.observedTime == null })
    }

    @Test fun matinsWithoutAPeriodOffersBothDatesEvenOnYearBoundary() {
        val day = LocalDate.of(2026,12,31)
        val guesses = rank(day, clue = ReadingClue.SIX_PSALMS)
        val matins = guesses.filter { it.kind == MATINS }
        assertEquals(listOf("2026-12-31","2027-01-01"),matins.map { it.key.date })
        assertNotEquals(matins[0].reason,matins[1].reason)
        assertEquals("2026-12-31",rank(day, hour = 8, clue = ReadingClue.SIX_PSALMS).first().key.date)
    }

    @Test fun greatFeastAndItsEveUseTheRussianCivilCalendarInTheTargetYear() {
        val nativity = LocalDate.of(2027,1,7)
        assertTrue(ServiceReadingSuggestions.isGreatFeast(nativity))
        assertTrue(ServiceReadingSuggestions.isGreatFeast(LocalDate.of(2027,5,2)))
        assertFalse(ServiceReadingSuggestions.isGreatFeast(nativity.minusDays(1)))
        val feast = rank(nativity, hour = 9).first()
        assertEquals(LITURGY,feast.kind)
        assertTrue(feast.reason.contains("Рождество"))
        assertEquals(VIGIL,rank(nativity.minusDays(1),hour = 18).first().kind)
        // From March 2100 the Julian and Gregorian calendars are fourteen days apart.
        assertTrue(rank(LocalDate.of(2101,1,8),hour = 9).first().reason.contains("Рождество"))
        assertFalse(rank(LocalDate.of(2101,1,7),hour = 9).first().reason.contains("Рождество"))
    }

    @Test fun paschalDatesAndLentDoNotAnnounceAParishEvent() {
        val midweek = rank(LocalDate.of(2027,3,17),hour = 9).first()
        assertEquals(HOUR3,midweek.kind)
        assertTrue(midweek.reason.contains("поста"))
        val easter = rank(LocalDate.of(2027,5,2),hour = 9).first()
        assertTrue(easter.reason.contains("Пасха"))
        assertNull(easter.observedTime)
        assertNotEquals(VIGIL,rank(LocalDate.of(2027,5,1),hour = 18).first().kind)
        assertTrue(rank(LocalDate.of(2027,6,10),hour = 9).first().reason.contains("Вознесение"))
        val extra = LocalDate.of(2027,7,13)
        val extraFeast = ServiceReadingSuggestions.rank(parish, now, extra.minusDays(1),feastDates = setOf(extra),
            time = LocalTime.of(19,0))
        assertEquals(VIGIL,extraFeast.first().kind)
    }

    @Test fun fromSameBuildingDifferentWeeksHistoryCanGuideButCannotSpecifyTodaysStart() {
        val observations = listOf(1L,2L,3L).map { ReadingObservation(parish.id,date.minusWeeks(it),HOUR9,LocalTime.of(18,15)) }
        val pick = rank(history=observations).first()
        assertEquals(HOUR9,pick.kind)
        assertNull(pick.observedTime)
        assertTrue(pick.reason.contains("вы указывали"))
        assertTrue(pick.timeNote.orEmpty().contains("Вы указывали 18:15"))
        assertTrue(pick.timeNote.orEmpty().contains("05.12.2026"))
        assertTrue(pick.timeNote.orEmpty().contains("неизвестно"))
        val differentTime = observations + ReadingObservation(parish.id,date.minusWeeks(4),HOUR9,LocalTime.of(18,30))
        assertNull(rank(history=differentTime).first().timeNote)
    }

    @Test fun noHistoryTransferAcrossBuildingsWeekdaysPeriodsDuplicateDatesOrOldSeasons() {
        val first = ReadingObservation(parish.id,date.minusWeeks(1),HOUR9,LocalTime.of(18,15))
        val weak = listOf(first,first,first.copy(parishId="different",date=date.minusWeeks(2)),
            first.copy(date=date.minusWeeks(3).minusDays(1)),first.copy(date=date.minusWeeks(9)),
            first.copy(date=date.minusWeeks(3),time=LocalTime.of(8,0)))
        assertFalse(rank(history=weak).any { it.kind == HOUR9 })
        assertFalse(rank(day=date.plusWeeks(3),hour=18,history=listOf(1L,2L).map { first.copy(date=date.plusWeeks(it)) }).any { it.kind == HOUR9 })
    }

    @Test fun personalStartsBelongToTheirDateAndMultipleStartsStayVisibleAsAlternatives() {
        val starts = listOf(17,18).map { ReadingObservation(parish.id,date,VIGIL,LocalTime.of(it,0)) }
        val one = rank(history=starts.take(1)).first()
        assertEquals(LocalTime.of(17,0),one.observedTime)
        assertTrue(one.timeNote.orEmpty().contains("12.12.2026"))
        val two = rank(history=starts).first()
        assertNull(two.observedTime)
        assertTrue(two.timeNote.orEmpty().contains("17:00, 18:00"))
        assertFalse(rank(day=date.plusDays(1),history=starts).any { it.observedTime != null })
    }

    @Test fun morningPersonalMatinsDoesNotBecomeTheStartOfAnEveningBook() {
        val morning = ReadingObservation(parish.id,date,MATINS,LocalTime.of(7,15))
        val evening = rank(clue=ReadingClue.EVENING_PRAYER,history=listOf(morning)).single { it.kind == MATINS }
        assertEquals(date.plusDays(1).toString(),evening.key.date)
        assertNull(evening.observedTime)
        assertNull(evening.timeNote)
    }

    @Test fun historicalPublicationCanIdentifyAnHourButDoesNotTurnItsOldTimeIntoTodaysTime() {
        fun old(i:Long,title:String) = ParishService(date.minusWeeks(i).toString(),"18:15",title,"service_block")
        val saved = parish.copy(scheduleValidFrom="2026-11-01",scheduleValidUntil="2026-12-09",
            schedule=listOf(old(1,"Девятый час"),old(2,"Девятый час")))
        val historical = rank(church=saved).first()
        assertEquals(HOUR9,historical.kind)
        assertNull(historical.observedTime)
        assertTrue(historical.timeNote.orEmpty().contains("18:15"))
        val composite = saved.copy(schedule=listOf(old(1,"Часы. Литургия"),old(2,"Часы. Литургия")))
        val grouped = rank(church=composite)
        assertTrue(grouped.any { it.kind == HOUR3 })
        assertTrue(grouped.all { it.observedTime == null && it.timeNote == null })
    }

    @Test fun previousOrdinaryWeeksDoNotEstablishLentenOrHolidayHours() {
        val firstWednesday = LocalDate.of(2027,3,17)
        val records = listOf(1L,2L,3L).map { ReadingObservation(parish.id, firstWednesday.minusWeeks(it), LITURGY, LocalTime.of(9,0)) }
        val onDay = Instant.parse("2027-03-17T06:00:00Z")
        val lent = ServiceReadingSuggestions.rank(parish,onDay,firstWednesday,records)
        assertEquals(HOUR3,lent.first().kind)
        assertTrue(lent.none { it.timeNote != null })
        val beforeHoliday = listOf(1L,2L).map { ReadingObservation(parish.id,date.minusWeeks(it),HOUR9,LocalTime.of(18,30)) }
        val holiday = ServiceReadingSuggestions.rank(parish,now,date,beforeHoliday,feastDates=setOf(date))
        assertTrue(holiday.none { it.kind == HOUR9 })
        assertTrue(rank(day=LocalDate.of(2027,4,30),hour=9).none { it.kind in setOf(HOUR3,HOUR6) })
    }

    @Test fun personalStartsInOneMorningAreOrderedByTheRequestedTime() {
        val day = listOf(ReadingObservation(parish.id,date,LITURGY,LocalTime.of(7,15)),
            ReadingObservation(parish.id,date,HOUR6,LocalTime.of(10,55)))
        assertEquals(HOUR6,rank(hour=11,history=day).first().kind)
    }

    @Test fun buildingProfileIsAWeakClueAndChapelDoesNotAcquireASaturdayService() {
        val monastery = parish.copy(name="Никольский монастырь")
        assertEquals(MATINS,rank(hour=5,church=monastery).first().kind)
        assertEquals(LITURGY,rank(hour=5,church=monastery,clue=ReadingClue.COMMUNION).first().kind)
        val chapel = parish.copy(name="Часовня святителя Николая")
        assertFalse(rank(church=chapel).first().reason.contains("В субботу"))
    }

    @Test fun ungroundedManualChoicesCanBeHiddenUntilThePersonChoosesAClue() {
        val chapel = parish.copy(name = "Часовня")
        for (manual in listOf(rank(hour = 2),rank(day = date.plusDays(2), hour = 14),
            rank(church = chapel),rank(day = LocalDate.of(2027,4,30), hour = 9))) {
            assertTrue(manual.isNotEmpty())
            assertTrue(manual.none { it.hasBasis })
        }
        assertTrue(rank(church=chapel,clue=ReadingClue.CHERUBIC).single().hasBasis)
        val morning = rank(hour = 8)
        assertTrue(morning.any { it.kind == MATINS && it.hasBasis && it.key.date == date.toString() })
        assertFalse(morning.any { it.kind == VESPERS })
    }

    @Test fun invalidBookYearAndAmbiguousPersonalWallTimeAreExcluded() {
        assertTrue(rank(day=LocalDate.of(2201,1,1)).isEmpty())
        val day = LocalDate.of(2026,10,25)
        val church = parish.copy(timezone="Europe/Berlin")
        val repeatedHour = ReadingObservation(church.id,day,LITURGY,LocalTime.of(2,30))
        assertTrue(rank(day=day,hour=2,church=church,history=listOf(repeatedHour)).all { it.observedTime == null })
    }
}
