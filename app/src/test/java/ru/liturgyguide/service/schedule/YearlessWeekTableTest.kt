package ru.liturgyguide.service.schedule

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class YearlessWeekTableTest {
    private val today = LocalDate.of(2026, 11, 14)
    private val names = listOf("Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье")
    private fun week(start: Int) = buildString {
        append("<table><tr><td colspan='2'><p>24-я седмица по Пятидесятнице.</p></td></tr>")
        names.forEachIndexed { index, name ->
            append("<tr><td><p><b>$name, ${start + index} ноября</b></p><p>Память святого.</p></td><td>")
            append(when (index) {
                5 -> "<p>08.00 Утреня. Литургия.</p><p>18.00 Вечерня.</p><p><i>Исповедь.</i></p>"
                6 -> "<p>08.30 Часы.</p><p>09.00 Литургия.</p><p>18.00 Службы нет.</p>"
                else -> "<p>08.00 Часы. Литургия.</p><p>18.00 Вечерня.</p>"
            })
            append("</td></tr>")
        }
        append("</table>")
    }

    private fun inspect(body: String, date: LocalDate = today, path: String = "timetable/") =
        ScheduleHtmlParser.inspect(Jsoup.parse("<title>Расписание богослужений</title><article>$body</article>",
            "https://parish.example/$path"), date)

    @Test fun onlyCurrentWeekOwnsItsTimedParagraphsAndExactAbsence() {
        val html = week(9) + week(16)
        val result = inspect(html)
        assertTrue(result.yearInferred)
        assertTrue(result.knownPartial)
        assertFalse(inspect(week(9)).knownPartial)
        assertEquals(listOf("08:00", "18:00"), result.events.filter { it.date == "2026-11-14" }.map { it.time })
        assertEquals("Утреня. Литургия", result.events.first { it.date == "2026-11-14" }.title)
        assertTrue(result.events.any { it.title == "Вечерня. Исповедь" })
        assertEquals(listOf("08:30", "09:00"), result.events.filter { it.date == "2026-11-15" }.map { it.time })
        assertEquals("liturgy", result.events.last().kind)
        assertEquals(setOf("2026-11-15T18:00"), result.withdrawnStarts)
        assertTrue(result.withdrawnDates.isEmpty())
        assertFalse(result.withdrawsAll)
        val following = inspect(html, today.plusDays(2))
        assertEquals("2026-11-16", following.events.first().date)
        assertFalse(following.knownPartial)
        assertTrue(inspect(html, today.plusWeeks(2)).events.isEmpty())
    }

    @Test fun decemberFastHeadingIsOnlyACaptionAndDoesNotWidenTheWeek() {
        val date = LocalDate.of(2026, 12, 12)
        fun december(start: Int, number: Int) = week(start).replace("ноября", "декабря")
            .replace("24-я", "$number-я")
            .replace("Пятидесятнице.</p>", "Пятидесятнице.</p><p><strong>Рождественский пост.</strong></p>")
        val html = december(7, 28) + december(14, 29)
        val result = inspect(html, date)
        assertTrue(result.yearInferred)
        assertTrue(result.knownPartial)
        assertEquals(listOf("11T08:00", "11T18:00", "12T08:00", "12T18:00", "13T08:30", "13T09:00"),
            result.events.map { it.date.takeLast(2) + "T" + it.time })
        assertEquals(setOf("2026-12-13T18:00"), result.withdrawnStarts)
        assertEquals("2026-12-14", inspect(html, date.plusDays(2)).events.first().date)
        for (invalid in listOf(
            html.replace("пост.", "пост. Уточните изменения."),
            html.replace("пост.", "пост. Службы нет."),
            html.replace("пост.", "пост. В 10.00 Литургия."),
            html.replace("<strong>", "<strong hidden>"),
            html.replace("</strong>", "</strong><br>"),
            html.replace("12 декабря", "13 декабря")
        )) {
            val rejected = inspect(invalid, date)
            assertTrue(rejected.events.isEmpty())
            assertTrue(rejected.withdrawnStarts.isEmpty())
        }
        assertTrue(inspect(week(9).replace("Пятидесятнице.</p>",
            "Пятидесятнице.</p><p>Рождественский пост.</p>")).events.isEmpty())
    }

    @Test fun archiveAndContradictoryOrHiddenEvidenceDefeatAnOtherwiseMatchingWeek() {
        val html = week(9)
        assertTrue(inspect(html, path = "archive/2015/").events.isEmpty())
        for (invalid in listOf(
            "<p>Архив за 2015 год</p>$html", "<h2>В другом храме</h2>$html",
            html.replace("Понедельник, 9", "Вторник, 9"),
            html.replace("Среда, 11", "Среда, 18"),
            html.replaceFirst("<td>", "<td style='display:none'>"),
            html.replace("09.00 Литургия.", "<s>09.00 Литургия.</s>"),
            html.replace("09.00 Литургия.", "09.00 или 10.00 Литургия."),
            html.replace("09.00 Литургия.", "08.30 Литургия."),
            html + html
        )) {
            val result = inspect(invalid)
            assertTrue(result.events.isEmpty())
            assertTrue(result.withdrawnStarts.isEmpty())
        }
    }

    @Test fun mixedCancellationDoesNotInventADatedOrGlobalWithdrawal() {
        val result = inspect(week(9).replace("18.00 Службы нет.", "18.00 Литургия отменена. Вечерня."))
        assertTrue(result.unresolvedWithdrawal)
        assertTrue(result.events.isEmpty())
        assertTrue(result.withdrawnStarts.isEmpty())
        assertTrue(result.withdrawnDates.isEmpty())
        assertFalse(result.withdrawsAll)
    }
}
