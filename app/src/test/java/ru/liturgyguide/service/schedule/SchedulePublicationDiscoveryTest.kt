package ru.liturgyguide.service.schedule

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import java.io.IOException
import java.time.Instant

class SchedulePublicationDiscoveryTest {
    private val website = "https://parish.example/"
    private val parish = Parish("osm:node:42", "Храм Николая Чудотворца", "Никольский храм", "Тверь", "", "", website,
        "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val now = Instant.parse("2026-12-11T09:00:00Z")
    private fun response(url: String, body: String) = ScheduleResponse(url, body.toByteArray(), "text/html; charset=UTF-8")
    private fun rules(time: String) = "<h1>Храм Николая Чудотворца</h1><h2>Расписание богослужений</h2>" +
        "<p>По воскресеньям — $time Божественная литургия</p>"
    private class Cache : ScheduleCacheStore {
        var value: String? = null
        override fun read(parishId: String) = value
        override fun write(parishId: String, value: String) { this.value = value }
    }
    private fun repo(cache: Cache, get: (String) -> String) = InternetScheduleRepository(
        ScheduleTransport { url -> response(url, get(url)) }, cache, siteResolver = ScheduleSiteResolver { null })

    @Test fun tyumenSchoolMenuDoesNotSpendTheLastRequestBeforeTheActualTimetable() = runBlocking {
        // The link order, labels and destinations are from the captured home page of
        // blagovest72.prihod.ru (case 018, 0000.body). The weekly section is verbatim.
        val root = "https://blagovest72.prihod.ru/"
        val weekly = "main-page/raspisanie-bogosluzhenij/"
        val old = "2026/04/28/raspisanie-bogosluzhenij-na-fevral-2026/"
        val calls = mutableListOf<String>()
        val result = repo(Cache()) { url ->
            calls += url
            when (url.removePrefix(root)) {
                "" -> """<ul class='menu'>
                    <li><a href='//blagovest72.prihod.ru/raspisanie-zanyatij-v-voskresnoj-shkole/'>Расписание занятий</a></li>
                    <li><a href='//blagovest72.prihod.ru/$weekly'>Расписание богослужений</a></li></ul>
                    <div class='post hentry'><h2 class='entry-title'></h2>
                        <a href='/files/2026/10/1.jpg'><img src='/files/2026/10/1-150x150.jpg'></a></div>
                    <div class='post hentry'><h2 class='entry-title'>Паломническая поездка в чудное Чимеево</h2>
                        <a href='/files/2026/09/Чимеево.jpg'><img src='/files/2026/09/Чимеево-300x201.jpg'></a></div>
                    <div class='post hentry'>
                        <h2 class='entry-title'><a href='//blagovest72.prihod.ru/$old' rel='bookmark'>Расписание богослужений</a></h2>
                    </div>"""
                old -> "<a href='$root$weekly'>РАСПИСАНИЕ</a>"
                weekly -> requireNotNull(javaClass.getResource("/schedule/day-scope/blagovest72-weekly-section-2026-11.html")).readText()
                else -> error("Unrelated school page or attachment: $url")
            }
        }.refresh(parish.copy(name = "Собор Благовещения Пресвятой Богородицы", shortName = "Благовещенский собор",
            city = "Тюмень", timezone = "Asia/Yekaterinburg", website = root), Instant.parse("2026-11-15T06:00:00Z"), force = true)
        assertEquals(listOf(root, root + old, root + weekly), calls)
        assertEquals(root + weekly, result.publication?.sourceUrl)
        assertEquals(listOf("07:00", "08:30", "11:00"),
            result.publication?.events?.filter { it.date == "2026-11-15" }?.map { it.time })
    }

    @Test fun classCaptionsDoNotSuppressServiceEvidenceOrCancellations() {
        val page = org.jsoup.Jsoup.parse("""
            <a href='/lessons'>Расписание уроков</a>
            <a href='/class'>Расписание занятий в воскресной школе</a>
            <a href='/class'>Расписание богослужений</a>
            <a href='/mixed'>Расписание занятий и богослужений</a>
            <a href='/notice' title='Отмена'>Расписание занятий</a>
            <a href='/raspisanie-bogosluzhenij/'>Расписание занятий</a>
        """.trimIndent(), website)
        assertEquals(setOf("class", "mixed", "notice", "raspisanie-bogosluzhenij/"),
            ScheduleDocumentLinks.find(page).map { it.url.removePrefix(website) }.toSet())
    }

    @Test fun calendarIndexChoosesCurrentPeriodButCannotSupplyTheMissingDateOfAService() = runBlocking {
        for (dated in listOf(true, false)) {
            val calls = mutableListOf<String>()
            val result = repo(Cache()) { url ->
                calls += url
                when (url.removePrefix(website)) {
                    "" -> "<main><h1>Расписание богослужений</h1>" +
                        (1..15).joinToString("") { "<a href='/prior-$it'>1–6 декабря 2026</a>" } +
                        "<a href='/current'>7–13 декабря 2026</a></main>"
                    "current" -> if (dated)
                        "<article data-day='2026-12-13'><ul><li><time>09:00</time><span>Литургия</span></li></ul></article>"
                    else "<article><p>09:00 Литургия</p></article>"
                    else -> "<p>Архив</p>"
                }
            }.refresh(parish, now, force = true)
            assertEquals(website + "current", calls[1])
            assertTrue(calls.size <= 3)
            if (dated) assertEquals("2026-12-13", result.publication?.events?.single()?.date)
            else assertNull(result.publication)
        }
    }

    @Test fun embeddedPdfUsesTheExistingDocumentReaderAndCannotRelayAnHtmlPage() = runBlocking {
        for (actualPdf in listOf(true, false)) {
            val cache = Cache()
            val calls = mutableListOf<String>()
            val repository = InternetScheduleRepository(ScheduleTransport { url ->
                calls += url
                if (url == website) response(url,
                    "<h1>Расписание богослужений</h1><object type='application/pdf' data='/current.pdf'></object>")
                else if (actualPdf) ScheduleResponse(url, "%PDF-fixture".toByteArray(), "application/pdf")
                else response(url, "<a href='/relay'>Расписание богослужений</a>" +
                    "<article data-day='2026-12-13'><ul><li><time>11:00</time><span>Литургия</span></li></ul></article>")
            }, cache, ScheduleDocumentExtractor { data -> ScheduleDocument(data.url, "pdf", listOf(
                ScheduleDocumentPage(listOf(ScheduleDocumentLine("Декабрь 2026"), ScheduleDocumentLine("13 Вс. 09:30 Литургия"))))) },
                siteResolver = ScheduleSiteResolver { null })
            val result = repository.refresh(parish, now, force = true)
            assertEquals(listOf(website, website + "current.pdf"), calls)
            if (actualPdf) {
                assertEquals("09:30", result.publication?.events?.single()?.time)
                assertEquals(website, result.publication?.linkedFrom)
                assertEquals(website + "current.pdf", repository.cached(parish).publication?.sourceUrl)
            } else assertNull(result.publication)
        }
    }

    @Test fun oneAdditionalExplicitChildCanRecoverTheTimetableWithoutExpandingUnrelatedIndexes() = runBlocking {
        val calls = mutableListOf<String>()
        val repository = repo(Cache()) { url ->
            calls += url
            when (url.removePrefix(website)) {
                "" -> "<nav><a href='/schedule-one'>Расписание</a><a href='/schedule-two'>Расписание</a>" +
                    "<a href='/schedule-shopping'>Расписание магазина</a></nav>"
                "schedule-one" -> "<article><a href='/published'>Расписание богослужений</a></article>"
                "schedule-two" -> "<p>Новости</p>"
                "published" -> "<article data-day='2026-12-13'><ul><li><time>09:00</time><span>Литургия</span></li></ul></article>"
                else -> error("Unrelated HTML must stay outside the budget: $url")
            }
        }
        val state = repository.refresh(parish, now, force = true)
        assertEquals(listOf("", "schedule-one", "schedule-two", "published").map { website + it }, calls)
        assertEquals(InternetScheduleStatus.READY, state.status)
        assertEquals("2026-12-13", state.publication?.events?.single()?.date)
    }

    @Test fun landingPageSuccessCannotMaskAFailedRequestForTheActualPoster() = runBlocking {
        val state = repo(Cache()) { url ->
            if (url == website) "<a href='/list.pdf'>Расписание богослужений</a>" else throw IOException("network unavailable")
        }.refresh(parish, now, force = true)
        assertEquals(InternetScheduleStatus.UNAVAILABLE, state.status)
        assertFalse(state.publicationRejected)
    }

    @Test fun undatedWeeklyRulesSurviveOfflineButARecheckedPageCanWithdrawThem() = runBlocking {
        val cache = Cache()
        var body = rules("09:00")
        var online = true
        val repository = repo(cache) { if (!online) throw IOException("offline") else body }
        val first = repository.refresh(parish, now, force = true)
        val snapshot = requireNotNull(first.regularSchedule)
        assertNull(first.publication)
        assertNotEquals(InternetScheduleStatus.READY, first.status)
        assertEquals(snapshot, repo(cache) { error("Offline read attempted network") }.cached(parish).regularSchedule)
        online = false
        assertEquals(snapshot, repository.refresh(parish, now.plusSeconds(60), force = true).regularSchedule)
        online = true
        body = "<h1>Храм Николая Чудотворца</h1><p>Обратитесь в храм.</p>"
        assertNull(repository.refresh(parish, now.plusSeconds(120), force = true).regularSchedule)
        assertNull(repository.cached(parish).regularSchedule)
    }

    @Test fun completedWithdrawalOfAWeeklyRuleSurvivesCancellationOfTheFollowingRequest() = runBlocking {
        val cache = Cache()
        repo(cache) { rules("09:00") }.refresh(parish, now, force = true)
        val waiting = CompletableDeferred<Unit>()
        val repository = InternetScheduleRepository(ScheduleTransport { url ->
            if (url == website) response(url, "<h1>Храм Николая Чудотворца</h1><a href='/next'>Расписание служб</a>")
            else { waiting.complete(Unit); awaitCancellation() }
        }, cache, siteResolver = ScheduleSiteResolver { null })
        val job = launch { repository.refresh(parish, now.plusSeconds(60), force = true) }
        try {
            withTimeout(5_000) { waiting.await() }
            assertNull(repository.cached(parish).regularSchedule)
        } finally { job.cancelAndJoin() }
        assertNull(repository.cached(parish).regularSchedule)
    }

    @Test fun changedWeeklyTimeDoesNotRestoreTheOldOneWhenFollowUpIsInterrupted() = runBlocking {
        for (replacement in listOf("09:00", "10:00")) {
            val cache = Cache()
            val original = requireNotNull(repo(cache) { rules("09:00") }.refresh(parish, now, force = true).regularSchedule)
            val waiting = CompletableDeferred<Unit>()
            val repository = InternetScheduleRepository(ScheduleTransport { url ->
                if (url == website) response(url, rules(replacement) + "<a href='/next'>Расписание служб</a>")
                else { waiting.complete(Unit); awaitCancellation() }
            }, cache, siteResolver = ScheduleSiteResolver { null })
            val job = launch { repository.refresh(parish, now.plusSeconds(60), force = true) }
            try { withTimeout(5_000) { waiting.await() } } finally { job.cancelAndJoin() }
            assertEquals(original.takeIf { replacement == "09:00" }, repository.cached(parish).regularSchedule)
        }
    }

    @Test fun onlyAFrameThatIdentifiesTheSelectedBuildingCanPublishItsDatedEvent() = runBlocking {
        for ((building, expected) in listOf("Храм Николая Чудотворца" to true, "Церковь Михаила Архангела" to false, "" to false)) {
            val state = repo(Cache()) { url ->
                if (url == website) "<iframe title='Расписание богослужений' src='/calendar'></iframe>" else
                    "<h1>$building</h1><article data-day='2026-12-13'><ul><li><time>09:00</time><span>Литургия</span></li></ul></article>"
            }.refresh(parish, now, force = true)
            assertEquals(building, expected, state.publication?.events?.isNotEmpty() == true)
        }
    }

    @Test fun aManuallyTypedDifferentSiteWithTheSameBuildingNameDoesNotAcquireWeeklyRules() = runBlocking {
        val repository = repo(Cache()) { rules("09:00") }
        val state = repository.refresh(parish, now, force = true, sourceOverride = "https://namesake.example/")
        assertNull(state.regularSchedule)
        assertNull(repository.cached(parish).regularSchedule)
    }

    @Test fun contradictoryWeeklyRulesAcrossTwoLeavesDoNotSelectAConvenientTime() = runBlocking {
        val cache = Cache()
        val state = repo(cache) { url ->
            when (url.removePrefix(website)) {
                "" -> "<a href='/one'>Расписание богослужений</a><a href='/two'>Расписание богослужений</a>"
                "one" -> rules("08:00")
                "two" -> rules("10:00")
                else -> error("unexpected: $url")
            }
        }.refresh(parish, now, force = true)
        assertFalse(state.publicationRejected)
        assertNull(state.publication)
        assertNull(state.regularSchedule)
    }
}
