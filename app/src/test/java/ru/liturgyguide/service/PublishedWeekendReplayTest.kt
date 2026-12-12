package ru.liturgyguide.service

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind

/**
 * Frozen weekend rows, not a crawl or a measurement of a live service. The parish titles
 * identify the opening text of the group, not the exact part 15 minutes after the start.
 * In particular "Часы" does not name a numbered hour. Report this proxy separately.
 */
class PublishedWeekendReplayTest {
    private data class Event(val building: String, val date: LocalDate, val service: ParishService,
        val expected: WorshipKind?, val zone: ZoneId, val source: String)
    private data class Result(val row: Event, val byClock: List<WorshipKind>, val byHistory: List<WorshipKind>)

    private fun events(file: String): List<Event> =
        requireNotNull(javaClass.getResourceAsStream("/$file.tsv")).bufferedReader().useLines { lines ->
            lines.drop(1).map { line ->
                val fields = line.split('\t')
                require(fields.size == 8)
                Event(fields[0], LocalDate.parse(fields[1]), ParishService(fields[1], fields[2], fields[5], fields[3]),
                    fields[4].takeUnless { it == "-" }?.let(WorshipKind::valueOf), ZoneId.of(fields[7]), fields[6])
            }.toList()
        }

    private fun replay(file: String, sites: Int): List<Result> {
        val rows = events(file)
        println("$file observations=${rows.size}")
        assertEquals(sites, rows.map { it.source }.distinct().size)
        assertEquals(sites, rows.groupBy { it.building }.size)
        for (site in rows.groupBy { it.building }.values) {
            assertEquals(1, site.map { it.source }.distinct().size)
            assertEquals(8, site.map { it.date }.distinct().size)
            assertTrue(site.all { it.date.dayOfWeek.value >= 6 && it.source.startsWith("https://") })
        }
        val checked = rows.filter { it.expected != null }.map { row ->
            val past = rows.filter { it.building == row.building && it.date < row.date }.map { it.service }
            val church = Parish(row.building, "Храм", "Храм", "", "", "", "", row.zone.id, "", "",
                row.date.minusWeeks(8).toString(), row.date.minusDays(1).toString(), emptyList(), "", "")
            val now = row.date.atTime(LocalTime.parse(row.service.time)).atZone(row.zone).plusMinutes(15).toInstant()
            fun rank(history: List<ParishService>): List<WorshipKind> {
                val options = ServiceReadingSuggestions.rank(church, now, row.date, previousPublications = history)
                assertTrue(options.all { it.observedTime == null && it.key.isValid() })
                assertTrue(options.size <= 3)
                return options.filter { it.hasBasis }.map { it.kind }
            }
            Result(row, rank(emptyList()), rank(past))
        }
        fun score(name: String, sample: List<Result>) {
            val clock = sample.count { it.byClock.firstOrNull() == it.row.expected }
            val local = sample.count { it.byHistory.firstOrNull() == it.row.expected }
            val short = sample.count { it.row.expected in it.byHistory }
            val alternatives = sample.count { it.row.expected in it.byClock }
            println("weekends $name n=${sample.size} first=$clock/$local top3=$alternatives/$short")
        }
        val byProxy = checked.partition { it.row.expected == WorshipKind.HOUR3 }
        score("all", checked)
        score("hours-proxy", byProxy.first)
        score("explicit", byProxy.second)
        checked.groupBy { it.row.building }.forEach { (name, sample) -> score(name, sample) }
        return checked
    }

    /** Additional sites measured blind in the first round and used for regression after
     * identifying the missing matins-hours sequence. No longer a fresh holdout. */
    @Test fun separateSitesUseTheirOwnLocalZoneWithoutTodaysRows() {
        val known = events("reading-field-check").map { it.source }.toSet()
        val rows = events("reading-holdout")
        assertEquals(32, rows.size)
        assertTrue(rows.none { it.source in known })
        assertEquals(2, rows.map { it.zone }.distinct().size)
        val checked = replay("reading-holdout", 2)
        assertEquals(17, checked.size)
        assertEquals(4, checked.count { it.row.expected == WorshipKind.HOUR3 })
    }

    @Test fun previousWeekendsOnlyAndNoInventedStarts() {
        val checked = replay("reading-field-check", 4)
        val byProxy = checked.partition { it.row.expected == WorshipKind.HOUR3 }
        assertEquals(24, byProxy.first.size)
        assertEquals(28, byProxy.second.size)
        assertTrue(checked.count { it.byHistory.firstOrNull() == it.row.expected } >= 37)
        assertTrue(byProxy.second.none {
            it.byClock.firstOrNull() == it.row.expected && it.byHistory.firstOrNull() != it.row.expected
        })
    }
}
