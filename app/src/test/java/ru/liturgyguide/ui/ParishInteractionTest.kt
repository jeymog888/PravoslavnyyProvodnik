package ru.liturgyguide.ui

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.PersonalReading
import ru.liturgyguide.service.discovery.DiscoveredChurch
import ru.liturgyguide.service.discovery.GeoPoint
import java.time.LocalDate

class ParishInteractionTest {
    @Test fun distanceLabelsRespectAccuracyAndNeverRoundCloseChurchesToZero() {
        assertEquals("Рядом", nearbyDistanceLabel(5.0, 40f))
        assertEquals("Рядом", nearbyDistanceLabel(310.0, 400f))
        assertEquals("около 400 м", nearbyDistanceLabel(375.0, 30f))
        assertEquals("", nearbyDistanceLabel(1200.0, 2000f))
        assertEquals("", nearbyDistanceLabel(Double.NaN, 20f))
    }

    @Test fun resultFilterMatchesIndependentWordsAndDoesNotGuessANeighbouringTown() {
        val one = DiscoveredChurch("osm:way:9", "Никольский храм", GeoPoint(55.0, 37.0),
            "Берёзовая улица, 9", "Коломна", null, false, "https://www.openstreetmap.org/way/9")
        val two = one.copy(id = "osm:way:10", city = "Казань")
        val items = listOf(one, two)
        assertEquals(listOf(one), filterChurchResults(items, "БЕРЕЗ, николь Коломна"))
        assertEquals(listOf(two), filterChurchResults(items, "  Казань — улица 9"))
        assertTrue(filterChurchResults(items, "Москва Никольский").isEmpty())
        assertSame(items, filterChurchResults(items, " "))
    }

    @Test fun activeDayComesFirstWithoutMutatingRowsOrShiftingEveningMatins() {
        val date = LocalDate.of(2026, 12, 12)
        fun choice(day: LocalDate, time: String, kind: WorshipKind) =
            PosterChoice(PersonalReading("a", day.toString(), kind, time, kind == WorshipKind.MATINS), kind.title, 1)
        val earlier = choice(date.minusDays(1), "09:00", WorshipKind.LITURGY)
        val evening = choice(date, "18:00", WorshipKind.MATINS)
        val morning = choice(date, "09:00", WorshipKind.LITURGY)
        val input = listOf(earlier, evening, morning)
        assertEquals(listOf(morning, evening, earlier), posterRowsForDay(input, date))
        assertEquals(listOf(earlier, morning, evening), posterRowsForDay(input, date.plusDays(2)))
        assertSame(earlier, input.first())
    }
}
