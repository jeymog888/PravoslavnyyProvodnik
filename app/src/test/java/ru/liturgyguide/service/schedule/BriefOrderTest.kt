package ru.liturgyguide.service.schedule

import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import java.time.Instant
import java.time.LocalDate

class BriefOrderTest {
    private val url = "https://parish.example/"
    private val name = "Никольский храм"
    private val parish = Parish("nik", name, name, "Самара", "", "", url, "Europe/Samara", "", "", "", "", emptyList(), "", "")
    private val now = Instant.parse("2026-12-10T02:00:00Z")
    private val times = "Литургия в будни в 7:30, в субботу и воскресенье в 8:00"
    private val doors = "Храм открыт ежедневно с 7:00 до 19:00"
    private val row = "Богослужения в храме совершаются ежедневно. Вечернее богослужение начинается в 17:00. " +
        "$times. $doors. Начало исповеди - 7:00."
    private fun html(value: String = row, extra: String = "") = "<h1>$name</h1><ul><li>" +
        "<span>Расписание богослужений (общее кратко):</span><span>$value</span></li></ul>$extra"
    private fun rule(data: String) = RegularScheduleExtractor.extract(Jsoup.parse(data, url), parish, url, url, now)
    private fun visit(data: String) = runBlocking {
        requireNotNull(ParishVisitLookup(ScheduleTransport {
            ScheduleResponse(url, data.toByteArray(), "text/html; charset=UTF-8")
        }).find(parish, requireNotNull(visitSource(parish, null, listOf(parish)))))
    }

    @Test fun onlyExplicitLiturgyHasAWeeklyRuleAndCacheCarriesTheActualWords() {
        val page = html()
        val snapshot = requireNotNull(rule(page))
        assertEquals(listOf(times), snapshot.excerpts)
        val restored = requireNotNull(RegularScheduleSnapshot.decode(Gson().toJsonTree(snapshot), parish, url))
        for (day in 10..14) {
            val result = restored.forDate(LocalDate.of(2026, 12, day), now).single()
            assertEquals(if (day in 12..13) "08:00" else "07:30", result.time.toString())
            assertEquals("Литургия", result.title)
        }
        assertTrue(restored.forDate(LocalDate.of(2026, 12, 18), now.plusSeconds(8 * 86400)).isEmpty())
        assertTrue(ScheduleHtmlParser.inspect(Jsoup.parse(page, url), LocalDate.of(2026, 12, 12)).events.isEmpty())
        val found = visit(page)
        assertEquals(VisitEvidence(doors, url), found.hours)
        assertEquals(VisitEvidence("В будни в 07:30, в выходные в 08:00", url), found.usual)
    }

    @Test fun unknownTimesOrConditionsDoNotCreateAProjection() {
        for (text in listOf("Ежедневно", row.replace("7:30", "7:75"), row.replace("17:00", "25:00"),
            row.replace("8:00", "8:00 или 10:00"), row.replace("с 7:00", "с 9:00"), row + " Летом иначе.",
            row + " В праздники две литургии.", row.replace("в будни", "по договорённости"))) {
            assertNull(text, rule(html(text)))
            assertNull(text, visit(html(text)).hours)
        }
    }

    @Test fun historicFloorsAllowOnlyTheExplicitParishNoteAndNoPerBuildingProjection() {
        val history = "<li><span>Краткая историческая справка:</span><span>У современного здания.<br>Нижний храм построен в 2008 году. Есть верхний храм.</span></li>"
        val page = html(extra = history)
        val card = visit(page)
        assertTrue(requireNotNull(card.usual).value.contains("нижнем храме"))
        assertNull(card.hours)
        assertNull(rule(page))
        for (invalid in listOf(history.replace("2008 году", "8:00"), history + "<p>Каникулы, службы отменены</p>",
            history + "<p>Храм закрыт</p>", history.replace("историческая справка", "информация"),
            history + "<p>В нижнем храме своя служба</p>")) {
            assertFalse(visit(html(extra = invalid)).hasFacts)
        }
    }

    @Test fun hiddenProfilesCannotSupplyAVisitOrAWeeklyTime() {
        for (attr in listOf("class='d-none'", "style='opacity:0'", "aria-hidden='true'", "inert")) {
            val page = html().replace("<li>", "<li $attr>")
            assertNull(attr, rule(page))
            assertFalse(attr, visit(page).hasFacts)
        }
    }

    @Test fun theCachedClauseAloneCannotBypassEvidenceChecksInHtml() {
        for (extra in listOf("<p class='d-none'>$times</p>", "<p style='opacity:0'>$times</p>",
            "<p>$times</p><p>Храм открыт с 9:00 до 19:00</p>")) {
            assertNull(extra, rule("<h1>$name</h1>$extra"))
        }
    }

    @Test fun noTransferAcrossClosuresConflictsOrCancelledServices() {
        for (note in listOf("Временно закрыт на ремонт", "Храм открыт ежедневно с 8:00 до 18:00",
            "Храм открыт с 9:00 до 19:00", "Литургия в воскресенье в 10:00",
            "Литургия отменена", "По воскресеньям литургия в 10:00")) {
            val data = html(extra = "<p>$note</p>")
            assertNull(note, rule(data))
            assertNull(note, visit(data).hours)
            assertNull(note, visit(data).usual)
        }
    }

    @Test fun newsOfCancellationVetoesTheUsualTimeButDoesNotCloseTheDoors() {
        fun frontPage(notice: String) = html(extra = "<article class='type-post'>$notice</article>" +
            "<article class='news-preview'>Приходская встреча</article>").replace("<h1>", "<h1 class='site-title'>")
        val ordinary = visit(frontPage("Перенесение мощей святителя Николая"))
        assertEquals(VisitEvidence("В будни в 07:30, в выходные в 08:00", url), ordinary.usual)
        for (note in listOf("Литургия по будням отменена", "Литургии не будет",
            "Перенесение мощей святителя Николая. Начало службы перенесено")) {
            val page = frontPage(note)
            val found = visit(page)
            assertNull(note, found.usual)
            assertNull(note, rule(page))
            assertEquals(note, VisitEvidence(doors, url), found.hours)
            assertFalse(found.closureNotice)
        }
    }
}
