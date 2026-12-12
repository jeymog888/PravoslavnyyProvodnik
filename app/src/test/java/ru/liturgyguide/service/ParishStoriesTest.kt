package ru.liturgyguide.service

import com.google.gson.stream.JsonReader
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.service.ParishStory.Scope
import ru.liturgyguide.service.schedule.ScheduleUrl
import java.net.URI

class ParishStoriesTest {
    private fun asset(name: String) = requireNotNull(javaClass.classLoader?.getResourceAsStream(name))
        .bufferedReader(Charsets.UTF_8)

    private val directory = asset("churches.json").use { ParishRepository(it.readText()) }
        .directory.churches.associateBy { it.id }

    private fun checkReferences(story: ParishStory) {
        assertTrue(story.title.isNotBlank() && story.text.isNotBlank())
        assertTrue(story.sources.isNotEmpty())
        assertEquals(story.sources.size, story.sources.distinctBy { it.url }.size)
        for ((label, url) in story.sources) {
            assertTrue(label.isNotBlank())
            assertEquals(url, ScheduleUrl.publicSource(url))
            val uri = URI(url)
            assertEquals("https", uri.scheme)
            assertTrue(uri.host in setOf("azbyka.ru", "foma.ru", "monastery.ru", "mosmit.ru",
                "www.mmom.ru", "vsecnahabino.cerkov.ru"))
        }
    }

    @Test fun reviewedStoriesMatchThePackagedBuildingsAndTheirSources() {
        for ((id, detail) in mapOf(
            "elisavetinsky_opalikha" to "Марфо-Мариинскую",
            "vsetsaritsa_nakhabino" to "Пантанасса",
            "sretensky_old" to "1679",
            "sretensky_new" to "2017"
        )) {
            val p = directory.getValue(id)
            val story = ParishStories.forChurch(p)
            assertEquals(id, Scope.BUILDING, story.scope)
            assertTrue(id, detail in story.text)
            checkReferences(story)
            // A new daily edition does not alter a building. A changed identity does.
            assertEquals(story, ParishStories.forChurch(p.copy(schedule = emptyList())))
            for (changed in listOf(
                p.copy(id = "neighbour"), p.copy(name = "Храм Николая Чудотворца"),
                p.copy(city = "Тверь"), p.copy(address = "Соседняя улица, 9"),
                p.copy(website = "https://different.example/"), p.copy(sourceUrl = "https://other.example/"),
                p.copy(latitude = 58.2), p.copy(longitude = 40.1)
            )) assertEquals(id, Scope.GENERAL, ParishStories.forChurch(changed).scope)
        }
    }

    @Test fun sharedStreetAndSiteNeverTransferAStoryBetweenTheTwoCathedrals() {
        val old = directory.getValue("sretensky_old")
        val new = directory.getValue("sretensky_new")
        assertEquals(old.website, new.website)
        assertEquals(Scope.GENERAL, ParishStories.forChurch(old.copy(id = new.id)).scope)
        assertEquals(Scope.GENERAL, ParishStories.forChurch(new.copy(address = old.address)).scope)
        assertFalse("2017" in ParishStories.forChurch(old).text)
        assertFalse("1679" in ParishStories.forChurch(new).text)
        assertNull(ParishStories.byName("Храм Воскресения Христова и Новомучеников и Исповедников Церкви Русской"))
    }

    @Test fun fullNamedSubjectsOnlyAndNoFallbackToShortNameOrAddress() {
        val base = directory.getValue("sretensky_new").copy(id = "local",
            shortName = "Церковь Николая Чудотворца", address = "Храм Петра и Павла")
        for (name in listOf("", "Церковь", "Никольский храм", "Сретенский монастырь",
            "Церковь Николая Чудотворца и Сергия Радонежского", "Часовня при храме Николая Чудотворца",
            "Храм Николая Чудотворца / Иоанна Богослова", "Бывшая церковь Николая Чудотворца",
            "Храм Николая Чудотворца (придел Троицы)", "Храм Воскресения Словущего",
            "Храм Илии Пророка?", "Храм\nНиколая Чудотворца", "Храм Николая Чудотворца".padEnd(301))) {
            val story = ParishStories.forChurch(base.copy(name = name))
            assertEquals(name, Scope.GENERAL, story.scope)
            assertFalse("Николай" in story.text)
            checkReferences(story)
        }
    }

    @Test fun exactSpellingVariantsExplainTheNameOnly() {
        val pairs = mapOf(
            " ХРАМ   ВО ИМЯ СВЯТИТЕЛЯ НИКОЛАЯ ЧУДОТВОРЦА " to "Николай Чудотворец",
            "Церковь в честь иконы Божией Матери «Казанская»" to "Казанская икона Божией Матери",
            "Часовня Илии пророка" to "Пророк Илия",
            "Собор\u00a0Живоначальной Троицы" to "Святая Троица",
            "Храм Преображения Господня" to "Преображение Господне"
        )
        for ((name, title) in pairs) {
            val story = requireNotNull(ParishStories.byName(name))
            assertEquals(Scope.NAME, story.scope)
            assertEquals(title, story.title)
        }
    }

    @Test fun countMatchesOnTheBundledMapWithoutPromotingNamesToBuildingHistory() {
        val readings = mutableSetOf<ParishStory>()
        var hits = 0
        JsonReader(asset("discovery/churches-ru.json")).use { json ->
            json.beginObject()
            while (json.hasNext()) {
                if (json.nextName() != "churches") { json.skipValue(); continue }
                json.beginArray()
                while (json.hasNext()) {
                    json.beginObject()
                    while (json.hasNext()) {
                        if (json.nextName() != "name") { json.skipValue(); continue }
                        val story = ParishStories.byName(json.nextString()) ?: continue
                        assertEquals(Scope.NAME, story.scope)
                        readings += story
                        hits++
                    }
                    json.endObject()
                }
                json.endArray()
            }
            json.endObject()
        }
        // Snapshot 2026-11-10. Review the aliases when the bundled map changes.
        assertEquals(5455, hits)
        assertEquals(20, readings.size)
        readings.forEach(::checkReferences)
    }
}
