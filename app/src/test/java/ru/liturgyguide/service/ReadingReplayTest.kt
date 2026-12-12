package ru.liturgyguide.service

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Regression on six archived timetables. Labels describe an opening book, never the live stage.
 * This is a development sample, not a population estimate or a test of website availability. */
class ReadingReplayTest {
    private data class Entry(val building: String, val date: LocalDate, val service: ParishService, val opening: WorshipKind?)

    @Test fun previousDaysHelpSelectTheOpeningWithoutCreatingATime() {
        val lines = requireNotNull(javaClass.getResourceAsStream("/schedule/reading-replay-2026.tsv"))
            .bufferedReader().use { it.readLines() }
        val entries = lines.drop(1).map { line ->
            val cells = line.split('\t')
            require(cells.size == 6)
            Entry(cells[0], LocalDate.parse(cells[1]), ParishService(cells[1], cells[2], cells[5], cells[3]),
                cells[4].takeUnless { it == "-" }?.let(WorshipKind::valueOf))
        }
        assertEquals(6, entries.map { it.building }.distinct().size)
        assertEquals(93, entries.size)
        val eligible = entries.filter { it.opening != null }
        assertEquals(85, eligible.size)
        val zone = ZoneId.of("Europe/Moscow")
        fun score(withHistory: Boolean): Pair<Int, Int> {
            var first = 0
            var shortlist = 0
            for (target in eligible) {
                val past = if (!withHistory) emptyList() else entries.filter {
                    it.building == target.building && it.date < target.date
                }.map { it.service }
                val church = Parish(target.building, "Храм", "Храм", "", "", "", "", zone.id,
                    "", "", "2026-11-01", target.date.minusDays(1).toString(), emptyList(), "", "")
                // Simulate arrival. Only the local clock is passed, not today's published start.
                val now = target.date.atTime(LocalTime.parse(target.service.time)).atZone(zone).plusMinutes(15).toInstant()
                val options = ServiceReadingSuggestions.rank(church, now, target.date, previousPublications = past)
                assertTrue(options.none { it.observedTime != null })
                val suggestions = options.filter { it.hasBasis }.map { it.kind }
                assertTrue(suggestions.size <= 3)
                if (suggestions.firstOrNull() == target.opening) first++
                if (target.opening in suggestions) shortlist++
            }
            return first to shortlist
        }
        val calendar = score(false)
        val local = score(true)
        assertTrue("calendar=$calendar local=$local", local.first >= calendar.first && local.first >= 57)
        assertTrue("calendar=$calendar local=$local", local.second >= calendar.second && local.second >= 81)
    }
}
