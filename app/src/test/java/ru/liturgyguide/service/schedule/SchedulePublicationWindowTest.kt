package ru.liturgyguide.service.schedule

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SchedulePublicationWindowTest {
    private val website = "https://parish.example/"
    private val today = LocalDate.parse("2026-12-11")
    private fun links(body: String) = ScheduleDocumentLinks.discover(Jsoup.parse(body, website), today).links

    @Test fun weeksInTheSameMonthAreOrderedByRelevanceAcrossTheFirstTwelveSlots() {
        val archive = (1..15).joinToString("") {
            "<a href='/old-$it'>Расписание богослужений с 1 по 6 декабря 2026 г.</a>"
        }
        val current = "<a href='/upcoming'>График служб на неделю с 14 по 20 декабря 2026</a>" +
            "<a href='/month'>Расписание богослужений на декабрь 2026 года</a>" +
            "<a href='/current'>Расписание служб 07.12.2026 — 13.12.2026</a>"
        val found = links(archive + current)
        assertEquals(12, found.size)
        assertEquals(listOf("current", "month", "upcoming"), found.take(3).map { it.url.removePrefix(website) })
    }

    @Test fun onlyFullUnambiguousPeriodsAreLinksOnTheirOwn() {
        for (caption in listOf("7–13 декабря 2026", "с 7 декабря по 13 декабря 2026 г.", "07.12–13.12.2026",
                "с 30 ноября по 13 декабря 2026", "11 декабря 2026", "11.12.2026")) {
            assertEquals(caption, 3, SchedulePublicationWindow.read(caption)?.rank(today))
        }
        assertEquals(2, SchedulePublicationWindow.read("Декабрь 2026")?.rank(today))
        assertEquals(3, SchedulePublicationWindow.read("28 декабря 2026 – 3 января 2027")?.rank(LocalDate.parse("2027-01-01")))
        for (caption in listOf("7–13 декабря", "10.12", "31 ноября 2026", "32 декабря 2026", "21–19 декабря 2026",
                "праздники, 11 декабря 2026", "Декабрь 2026, приходская школа", "28 декабря – 3 января 2027")) {
            assertNull(caption, SchedulePublicationWindow.read(caption))
        }
    }

    @Test fun periodOnlyLinksDoNotBorrowContextFromAnotherSectionOrHiddenHeading() {
        val actual = links("""
            <section><h2>Новости</h2><a href='/news'>декабрь 2026</a></section>
            <section><h2 hidden>Расписание служб</h2><a href='/hidden'>декабрь 2026</a></section>
            <section><h2>Расписание служб</h2><h3>Воскресная школа</h3><a href='/class'>декабрь 2026</a></section>
            <section><a href='/before'>Декабрь 2026</a><h2>Расписание богослужений</h2>
                <a href='https://other.example/files'>7–13 декабря 2026</a>
                <div id='comments'><a href='/reply'>декабрь 2026</a></div>
                <a href='/no-year'>7–13 декабря</a>
                <ul><li><a href='/archive'>Ноябрь 2026</a></li><li><a href='/active'>Декабрь 2026</a></li></ul>
            </section>
        """.trimIndent())
        assertEquals(listOf("active", "archive"), actual.map { it.url.removePrefix(website) })
    }

    @Test fun embeddedPdfRequiresAnExplicitVisibleServiceLabelOrAnExclusiveScheduleHeading() {
        val actual = links("""
            <main><h1>Расписание богослужений</h1>
              <object type='application/pdf' data='/one.pdf#page=1'></object>
              <iframe src='/two.pdf' title='График служб'></iframe>
              <embed src='/three.pdf' type='application/pdf'>
              <embed src='/form.pdf' title='Анкета'>
              <iframe src='/thumbnail.pdf' title='Новости'></iframe>
              <object data='/neighbour.pdf' title='Расписание богослужений в Покровском храме'></object>
              <iframe src='/conflict.pdf' title='Расписание служб' aria-label='Школа'></iframe>
              <object data='/wrong.pdf' type='text/html'></object>
              <iframe src='https://elsewhere.example/files.pdf' title='Расписание служб'></iframe>
              <iframe src='/invalid.pdf' srcdoc='test'></iframe>
              <div style='display:none'><embed src='/hidden.pdf'></div>
            </main>
        """.trimIndent())
        assertEquals(listOf("one.pdf", "two.pdf", "three.pdf"), actual.map { it.url.removePrefix(website) })
        assertTrue(actual.all { it.document && it.linkedFrom == website })
        assertTrue(links("<h1>Новости прихода</h1><object data='/paper.pdf'></object>").isEmpty())
    }
}
