package ru.liturgyguide.service.schedule

import com.google.gson.Gson
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class RegularScheduleTest {
    private val now = Instant.parse("2026-11-17T05:10:00Z")
    private val site = "https://example.org/"
    private val page = site + "schedule/"
    private val parish = Parish("church-1", "Храм Николая Чудотворца", "Никольский храм", "Старая Русса",
        "ул. Возрождения, 1", "", site, "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private fun read(rows: String, name: String = parish.name, url: String = page, selected: Parish = parish) =
        RegularScheduleExtractor.extract(Jsoup.parse("<h1>$name</h1><h2>Расписание богослужений</h2>$rows", url),
            selected, site, url, now)

    @Test fun invisibleRowsOrDedicationsCannotSupplyAWeeklyRule() {
        val line = "По воскресеньям в 09:00 Литургия"
        val visible = "<p>$line</p>"
        assertNotNull(read(visible))
        for (attr in listOf("class='d-none'", "class='hidden'", "class='sr-only'", "class='visually-hidden'", "inert",
            "style='opacity:0'", "style='opacity: 0.00 !important;'", "style='OPACITY:0%'")) {
            assertNull(attr, read("<div $attr>$visible</div>"))
            assertNull(attr, read(visible, name = "<span $attr>${parish.name}</span>"))
            assertNull(attr, read("<p>По воскресеньям <span $attr>в 09:00</span> Литургия</p>"))
        }
    }

    @Test fun clippingOverflowHidesNeitherARuleNorItsExceptions() {
        val line = "По воскресеньям в 09:00 Литургия"
        val visible = "<p class='overflow-hidden'>$line</p>"
        assertEquals(listOf(line), requireNotNull(read(visible)).excerpts)
        for (note in listOf("Литургия отменена", "Кроме праздников", "Летом другое расписание")) {
            assertNull(note, read("<p>$line</p><p class='overflow-hidden'>$note</p>"))
        }
        assertNull(read("<p>$line</p><h3 class='overflow-hidden'>Покровский храм</h3>"))
        assertNull(read("<p>$line</p><del>Литургия в 08:00</del>"))
    }

    @Test fun theVisibleRuleSurvivesAHiddenDuplicateAndTheOriginalDocumentStaysIntact() {
        val line = "По воскресеньям в 09:00 Литургия"
        val mixed = "<h1>${parish.name}</h1><h2>Расписание богослужений</h2>" +
            "<p class='d-none'>По субботам в 11:00 Литургия</p>" +
            "<p class='field--label-hidden' style='opacity:0.65'>По воскресеньям " +
            "<span style='opacity:0'>в 08:00</span>в 09:00 Литургия</p>"
        val doc = Jsoup.parse(mixed, page)
        val snapshot = requireNotNull(RegularScheduleExtractor.extract(doc, parish, site, page, now))
        assertEquals(listOf(line), snapshot.excerpts)
        assertTrue(doc.text().contains("08:00"))
        assertTrue(doc.text().contains("11:00"))
    }

    @Test fun weekdayParishCardKeepsExactEvidenceAndLeavesSaturdaysUnknown() {
        // The Prihod.ru card in Staraya Russa publishes these two standing rules with separate service times.
        val weekday = "Расписание богослужений (общее кратко):с понедельника по пятницу - 7.30. Исповедь 8.00. Литургия"
        val sunday = "Воскресенье и праздничные дни - 8.30. Исповедь, 9.00. Литургия"
        val published = requireNotNull(read("<li>$weekday<br>$sunday</li>"))
        val next = published.upcoming(now, 30)
        assertEquals(LocalDate.of(2026, 11, 18), next.first().date)
        assertEquals(LocalTime.of(7, 30), next.first().time)
        assertEquals("Исповедь", next.first().title)
        assertEquals(page, next.first().sourceUrl)
        assertTrue(next.first().evidence.contains("7.30. Исповедь"))
        assertTrue(next.none { it.date == LocalDate.of(2026, 11, 21) })
        assertEquals(listOf("08:30", "09:00"), next.filter { it.date == LocalDate.of(2026, 11, 22) }.map { it.time.toString() })
    }

    @Test fun selectedDayPreservesEarlierTimesAndUsesParishLocalDate() {
        val checked = Instant.parse("2026-11-16T21:15:00Z") // Already Tuesday in Moscow.
        val doc = Jsoup.parse("<h1>${parish.name}</h1><p>По вторникам в 08:00 Литургия</p>", page)
        val snapshot = requireNotNull(RegularScheduleExtractor.extract(doc, parish, site, page, checked))
        assertEquals("08:00", snapshot.forDate(LocalDate.of(2026, 11, 17), now).single().time.toString())
        assertTrue(snapshot.upcoming(now).isEmpty()) // The following Tuesday's 08:00 is beyond expiry.
        assertTrue(snapshot.forDate(LocalDate.of(2026, 11, 10), now).isEmpty())
    }

    @Test fun reconstructedPublishedProfileAllowsHistoricalTextAndRefusesInactiveStatus() {
        val profile = "<li>Статус собора:кафедральный собор</li><li>Статус:действующий</li>" +
            "<li>Расписание богослужений (общее кратко):по будням 8.00. Литургия</li>" +
            "<li>Краткая историческая справка:В 1936 году собор был закрыт.</li>"
        val selected = parish.copy(name = "Собор Воскресения Христова", shortName = "Воскресенский собор")
        assertNotNull(read(profile, "Воскресенский Собор, г. Старая Русса", selected = selected))
        assertNull(read(profile.replace("Статус:действующий", "Статус:недействующий"), "Воскресенский Собор, г. Старая Русса", selected = selected))
    }

    @Test fun adjacentWeekdayListKeepsItsWholeHeadingAndDoesNotCrossAnUnrelatedBlock() {
        val rows = "<h3>По субботам</h3><ul><li>08:00 Исповедь</li><li>09:00 Литургия</li></ul>"
        val snapshot = requireNotNull(read(rows))
        val events = snapshot.forDate(LocalDate.of(2026, 11, 21), now)
        assertEquals(listOf("Исповедь", "Литургия"), events.map { it.title })
        assertTrue(events.all { it.evidence == "По субботам 08:00 Исповедь 09:00 Литургия" })
        assertNull(read(rows.replace("</h3>", "</h3><p>Богослужения в поездке</p>")))
    }

    @Test fun explicitTimeAndCompoundTitleRemainOneSuggestion() {
        val result = requireNotNull(read("<p>По воскресеньям — 09:00 Часы. Божественная литургия</p>"))
        val event = result.upcoming(now).single()
        assertEquals("Часы. Божественная литургия", event.title)
        assertEquals(LocalDate.of(2026, 11, 22), event.date)
        assertEquals("09:00", event.time.toString())
    }

    @Test fun aRepeatedServiceCanNameTheServiceBeforeItsDaysWithoutDroppingTheWording() {
        val line = "Божественная литургия совершается с понедельника по субботу в 8-30, в воскресные дни в 10 часов."
        val result = requireNotNull(read("<p>$line</p>"))
        val weekend = result.upcoming(now, 10).filter { it.date.dayOfWeek.value >= 6 }
        assertEquals(listOf("08:30", "10:00"), weekend.map { it.time.toString() })
        assertTrue(weekend.all { it.evidence == line && it.title == "Божественная литургия" })
        assertNull(read("<p>В воскресные дни 2 часа Исповедь</p>"))
        assertNull(read("<p>В воскресные дни в 9 часов 30 минут Литургия</p>"))
        assertNull(read("<p>Каждую субботу в 25 часов Вечерня</p>"))
        assertNull(read("<p>В будни с 8-00 до 19-00 открыт храм</p>"))
    }

    @Test fun consecutiveParagraphsStayBoundToTheirOwnHeading() {
        val rows = "<h3>По субботам</h3><p>Исповедь в 08:30</p><p>09:00 Литургия</p>" +
            "<h3>По воскресеньям</h3><p>В 10 часов совершается Литургия</p>"
        val snapshot = requireNotNull(read(rows))
        assertEquals(listOf("08:30", "09:00", "10:00"), snapshot.upcoming(now).map { it.time.toString() })
        assertNull(read(rows.replace("<p>09:00", "<p>Если будет священник</p><p>09:00")))
        assertNull(read("<div><span>Кроме праздников</span>$rows</div>"))
        assertNull(read("<section>В дни Великого поста $rows</section>"))
        assertNull(read("<section>Зимнее расписание $rows</section>"))
        assertNull(read(rows, url = page + "?year=2018"))
        assertNull(read(rows, url = site + "архив/"))
    }

    @Test fun threeNameAndTimeFormsAreReadWithoutGuessing() {
        val rules = requireNotNull(read("<p>Начало Божественной литургии: по будням — в 08:00, в воскресные и праздничные дни — в 09:00.</p>"))
        assertEquals("Божественная литургия", rules.upcoming(now).first().title)
        assertEquals("08:00", rules.upcoming(now).first().time.toString())
        assertNotNull(read("<p>По субботам Исповедь в 08:30, Литургия в 09:00.</p>"))
        assertNotNull(read("<p>Каждое воскресенье в 09:00 — Божественная литургия.</p>"))
    }

    @Test fun exceptionsDatedPostsAndSharedSitesDoNotBecomeWeeklyEvents() {
        val row = "<p>По воскресеньям в 09:00 литургия</p>"
        for (extra in listOf("<p>Кроме первого воскресенья месяца</p>", "<p>22 ноября богослужений не будет</p>",
                "<h2>Скорбященский храм</h2>", "<p>Литургия в Успенском соборе</p>", "<p>На время ремонта изменён порядок</p>",
                "<h3>На декабрь 2026 года</h3>", "<p><del>07:00</del></p>")) assertNull(extra, read(row + extra))
        assertNull(read(row + "<h3>Расписание богослужений в Покровском храме</h3>"))
        assertNull(read(row, "Никольский храм, г. Новосибирск"))
        assertNull(read(row + "<p>До 15 декабря</p>"))
        assertNull(read("<p>Начало литургии: по будням исповедь в 07:30</p>"))
        assertNull(read(row + "<p>Покровский храм</p>"))
        assertNull(read(row, "Новости монастыря"))
        assertNull(read(row, url = site + "2020/08/service/"))
        assertNull(read(row, url = "https://another.example/schedule/"))
        assertNull(read("<p>В воскресенье, 22 ноября — 09:00 Литургия</p>"))
        assertNull(read("<p>По воскресеньям c 07:00 до 19:00 храм открыт</p>"))
        assertNull(read("<div id='comments'>$row</div>"))
        assertNull(read("<p>По воскресеньям Часы. Литургия.</p>"))
        assertNull(read("<p>По воскресеньям 25:00 Литургия.</p>"))
        assertNull(read(row + "<p>По воскресеньям в 10:00 Божественная литургия</p>"))
    }

    @Test fun originalPublicHtmlDoesNotTurnShopHoursOrSeasonalDescriptionsIntoServices() {
        val samples = listOf(
            Triple("/schedule/official-own-contact/nikolsky-schedule.html",
                "https://nikolskyhram.cerkov.ru/raspisanie-bogosluzhenij/", "Храм во имя святителя Николая Чудотворца"),
            Triple("/schedule/publisher-geometry/own-http-about-services.html",
                "http://kaluga-voznesenie.ru/bogosluzheniya-v-nashem-hrame/", "Храм Вознесения Господня")
        )
        for ((file, url, title) in samples) {
            val html = requireNotNull(javaClass.getResourceAsStream(file)).use { Jsoup.parse(it, "UTF-8", url) }
            val selected = parish.copy(name = title, shortName = title, website = url)
            assertNull(file, RegularScheduleExtractor.extract(html, selected, url, url, now))
        }
    }

    @Test fun decodingRechecksIdentityEvidenceUrlTimeAndExpiry() {
        val original = requireNotNull(read("<p>Ежедневно — 17:00 Вечернее богослужение.</p>"))
        val json = Gson().toJsonTree(original).asJsonObject
        assertEquals(original, RegularScheduleSnapshot.decode(json, parish, site))
        assertNull(RegularScheduleSnapshot.decode(json, parish.copy(address = "другой адрес"), site))
        assertNull(RegularScheduleSnapshot.decode(json, parish, "https://other.example/"))
        assertTrue(original.upcoming(now.plus(Duration.ofDays(8))).isEmpty())
        assertTrue(original.upcoming(now.minusSeconds(1)).isEmpty())
        json.addProperty("sourceUrl", "https://other.example/schedule/")
        assertNull(RegularScheduleSnapshot.decode(json, parish, site))
    }

    @Test fun semanticComparisonIgnoresSpacingAndTracksHolidayQualifier() {
        val first = requireNotNull(read("<p>По воскресеньям в 09:00 Литургия</p>"))
        val same = requireNotNull(read("<p>Каждое воскресенье — 9.00 литургия.</p>"))
        val holidays = requireNotNull(read("<p>В воскресные и праздничные дни — 09:00 Литургия</p>"))
        assertTrue(first.agreesWith(same))
        assertFalse(first.agreesWith(holidays))
    }
}
