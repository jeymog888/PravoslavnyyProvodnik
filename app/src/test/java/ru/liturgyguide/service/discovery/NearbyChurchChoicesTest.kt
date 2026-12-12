package ru.liturgyguide.service.discovery

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.service.ParishRepository
import ru.liturgyguide.service.SavedChurchRecord
import ru.liturgyguide.ui.filterNearbyResults
import ru.liturgyguide.ui.nearbyResultDetail
import java.time.Instant

class NearbyChurchChoicesTest {
    private val point = GeoPoint(55.77, 37.63)
    private fun place(n: Int, latitude: Double) = DiscoveredChurch("osm:way:$n", "Собор", GeoPoint(latitude, point.longitude),
        "Садовая, $n", "Москва", null, false, "https://www.openstreetmap.org/way/$n")

    @Test fun allSavedPinsAndUnsortedMapRowsShareOneOrderWithNoFuzzyMerging() {
        val retained = SavedChurchRecord.create("Собор", "Москва", "Садовая, 1", "Europe/Moscow",
            55.771, point.longitude).asParish()
        val saved = (1..8).map { retained.copy(id = "custom:$it", latitude = 55.77 + it * 0.001) }
        val places = listOf(place(1, 55.78), place(2, 55.771), place(3, 55.77), place(4, 56.0))
        val rows = nearbyChurchChoices(point, 3000, places, saved + retained.copy(latitude = null))
        assertEquals(11, rows.size)
        assertEquals(places[2], rows.first().place)
        assertEquals(saved.map { it.id }, rows.mapNotNull { it.saved?.id })
        assertTrue(rows.zipWithNext().all { (left, right) -> left.distanceMeters <= right.distanceMeters })
        assertEquals(2, rows.count { it.distanceMeters in 110.0..112.0 })
        assertTrue(nearbyChurchChoices(point.copy(latitude = Double.NaN), 3000, places, saved).isEmpty())
    }

    @Test fun anExistingMapKeyKeepsItsOwnIdentityAndBothSearchNames() {
        val church = place(5, 55.771)
        val saved = SavedChurchRecord.create("Никольский храм", "Москва", "Лесная, 1", "Europe/Moscow",
            55.771, point.longitude).asParish().copy(id = church.id)
        val rows = nearbyChurchChoices(point, 3000, listOf(church, church), listOf(saved))
        assertSame(saved, rows.single().saved)
        assertSame(church, rows.single().place)
        assertEquals(rows, filterNearbyResults(rows, "Собор"))
        assertEquals(rows, filterNearbyResults(rows, "Никольский Лесная"))
        assertTrue(filterNearbyResults(rows, "Часовня").isEmpty())
    }

    @Test fun visibleAddressAndSavedFieldsExplainOnlyOtherwiseInvisibleMatches() {
        val church = place(5, 55.771)
        val saved = SavedChurchRecord.create("Храм святого Фёдора", "Москва", "Лесная, 1", "Europe/Moscow",
            55.771, point.longitude).asParish().copy(id = church.id, shortName = "Фёдоровская церковь")
        val row = nearbyChurchChoices(point, 3000, listOf(church), listOf(saved)).single()
        val address = "Москва · Садовая, 5"
        fun detail(query: String, distance: String = "около 100 м") =
            nearbyResultDetail(row, query, address, distance, setOf(saved.id))
        for (query in listOf("", "собор", "садовая Москва", "5")) {
            assertEquals("около 100 м · В избранном\n$address", detail(query))
        }
        assertEquals("$address\nВ избранном — Фёдоровская церковь", detail("ФЕДОРОВСКАЯ", ""))
        assertEquals("около 100 м · $address\nВ избранном — Храм святого Фёдора", detail("святого Собор"))
        assertEquals("$address\nВ избранном — Москва · Лесная, 1", detail("Лесная", ""))
        assertEquals("$address\nВ избранном — Фёдоровская церковь · Москва · Лесная, 1",
            detail("Лесная Фёдоровская", ""))
        assertEquals("В избранном · $address", detail("", ""))
    }

    @Test fun hundredMetresFromTheNewCathedralRestoresFirstPlaceAfterASyntheticShift() {
        fun asset(path: String) = requireNotNull(javaClass.classLoader?.getResourceAsStream(path)).bufferedReader()
        val catalog = asset("discovery/churches-ru.json").use {
            LocalChurchCatalog.decode(it, Instant.parse("2026-11-12T06:00:00Z"))
        }
        val saved = asset("churches.json").use { ParishRepository(it.readText()) }.directory.churches
        val target = GeoPoint(55.7659801, 37.62943655)
        fun choices(offsetNorth: Double): List<NearbyChurchChoice> {
            val phone = target.copy(latitude = target.latitude + Math.toDegrees(offsetNorth / 6_371_000.0))
            return nearbyChurchChoices(phone, 3000, catalog.nearby(phone, 3000) {}.reversed(), saved)
        }
        val shifted = choices(-1200.0)
        val precise = choices(100.0)
        assertEquals(185, shifted.size)
        assertEquals(69, 1 + shifted.indexOfFirst { it.id == "osm:way:484755695" })
        assertEquals(158, precise.size)
        assertEquals("osm:way:484755695", precise.first().id)
        assertEquals("sretensky_new", precise.first().saved?.id)
        assertEquals(100.0, precise.first().distanceMeters, 0.1)
        assertEquals("sretensky_old", precise.single { it.id == "osm:way:51259798" }.saved?.id)
        assertNull(precise.single { it.id == "osm:relation:3325777" }.saved)
    }
}
