package ru.liturgyguide.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.liturgyguide.model.Parish

class ChurchAddressLabelTest {
    private fun assertLabel(expected: String, city: String, address: String) {
        val church = Parish("selected", "Храм", "Храм", city, address, "", "", "Europe/Moscow",
            "", "", "", "", emptyList(), "", "")
        assertEquals("Search", expected, churchAddressLabel(city, address))
        assertEquals("Selected church", expected, churchAddressLine(church))
    }

    @Test fun theCatalogLocalityAndDistrictAppearOnceWithTheOriginalAddressSpelling() {
        val city = "Красногорск, Опалиха"
        for (address in listOf(
            "Московская область, Красногорск, мкр. Опалиха, ул. Пушкина, 2",
            "г. Красногорск, микрорайон Опалиха, ул. Пушкина, 2",
            "город КРАСНОГОРСК, МКР Опалиха, ул. Пушкина, 2",
            "Красногорск, Опалиха, ул. Пушкина, 2"
        )) assertLabel(address, city, address)
    }

    @Test fun aPartialNameOrDifferentLevelNeverHidesTheLocality() {
        for ((city, address) in listOf(
            "Красногорск, Опалиха" to "Красногорск, ул. Опалиха, 2",
            "Красногорск, Опалиха" to "Красногорск, мкр. Опалиха-2, ул. Пушкина",
            "Красногорск, Опалиха" to "Опалиха, Красногорск, ул. Пушкина, 2",
            "Красногорск, Опалиха" to "Опалиха",
            "Опалиха" to "Красногорск, мкр. Опалиха, ул. Пушкина, 2",
            "Москва" to "Новая Москва, ул. Мира",
            "Оба" to "Слобода, ул. Озёрная",
            "Бор" to "Боровск, ул. Мира"
        )) assertLabel("$city · $address", city, address)
    }

    @Test fun aMissingPartNeverLeavesASeparator() {
        assertLabel("Тверь", " Тверь ", "")
        assertLabel("ул. Мира, 2", "", " ул. Мира, 2 ")
        assertLabel("", "", "")
    }
}
