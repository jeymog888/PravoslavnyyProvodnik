package ru.liturgyguide.service.schedule

import kotlinx.coroutines.CancellationException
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
import java.net.URI
import java.net.URLDecoder

class ParishVisitLookupTest {
    private val site = "https://parish.example/"
    private val contacts = site + "contacts"
    private val directions = site + "way"
    private val parish = Parish("nikola", "Никольский храм", "Никольский храм", "Тверь",
        "ул. Садовая, 7", "", site, "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private val source = requireNotNull(visitSource(parish, null, listOf(parish)))
    private val own = "<h1>Никольский храм</h1>"
    private val foreign = "<h1>Покровский храм</h1>"
    private val nav = "<a href='/contacts'>Контакты</a><a href='/way'>Как добраться</a>"
    private val hours = "Храм открыт ежедневно с 7 до 22 часов"
    private val entrance = "Вход в храм со стороны сада"
    private val access = "Вход в храм оборудован пандусом"
    private val phone = "Расписание богослужений можно уточнить по телефону храма: 8 (3452) 000-011"

    private fun html(url: String, body: String) =
        ScheduleResponse(url, body.toByteArray(), "text/html; charset=UTF-8")

    private class Site(private val reply: suspend (String) -> ScheduleResponse) : ScheduleTransport {
        val calls = mutableListOf<String>()
        override suspend fun fetch(url: String): ScheduleResponse {
            calls += url
            return reply(url)
        }
    }

    private fun pages(vararg entries: Pair<String, String>): Site {
        val content = entries.toMap()
        return Site { url -> html(url, content[url] ?: throw AssertionError("Unexpected visit to $url")) }
    }

    @Test fun resolvesLinksAgainstTheFinalPageAndCitesThePageThatSuppliedEachFact() = runBlocking {
        val home = "https://www.parish.example/start/"
        val contactPage = home + "office"
        val finalContact = site + "office/"
        val way = site + "?page_id=27"
        val pages = Site { url ->
            when (url) {
                site -> html(home, """
                    $own<h2 class="site-description">Официальный приходской сайт, по благословению настоятеля храма иерея</h2>
                    <p>$hours</p>
                    <nav>
                        <a href="/past">История храма</a><a href="/relics">Наши святыни</a>
                        <a href="/new">Впервые в храме</a><a href="/access">Доступная среда</a>
                        <a href="$way">Как добраться</a>
                        <a href="office"><span>Наши</span> контакты</a>
                    </nav>
                """.trimIndent())
                contactPage -> html(finalContact, """
                    <h1>Контакты</h1><p>Телефон для уточнения расписания служб:
                    <a href="tel:+73452000011">8(3452) 000-011</a></p>
                    <a href="/another">Контакты</a>
                """.trimIndent())
                way -> html(url, "$own<p>$entrance.</p><p>$access.</p>")
                else -> throw AssertionError("Unexpected visit to $url")
            }
        }
        val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
        assertEquals(listOf(site, contactPage, way), pages.calls)
        assertEquals(mapOf(VisitTopic.HISTORY to "https://www.parish.example/past",
            VisitTopic.SHRINES to "https://www.parish.example/relics",
            VisitTopic.FIRST_VISIT to "https://www.parish.example/new",
            VisitTopic.ACCESS to "https://www.parish.example/access",
            VisitTopic.CONTACTS to contactPage, VisitTopic.DIRECTIONS to way), report.links)
        assertEquals(VisitEvidence(hours, home), report.hours)
        assertEquals(VisitEvidence("+73452000011", finalContact), report.phone)
        assertEquals(VisitEvidence(entrance, way), report.entrance)
        assertEquals(VisitEvidence(access, way), report.access)
        assertFalse(report.incomplete)
    }

    @Test fun invisibleUserSubmittedExternalAndActionLinksDoNotCompeteWithRealContacts() = runBlocking {
        val root = """
            $own
            <section hidden><a href="/old">Контакты</a></section>
            <div style="display: none"><a href="/hidden">Контакты</a></div>
            <div id="comments"><a href="/comment">Контакты</a></div>
            <form><a href="/form">Контакты</a></form>
            <a href="https://other.example/contacts">Контакты</a>
            <a href="http://parish.example/insecure">Контакты</a>
            <a href="/contacts.pdf">Контакты</a>
            <a href="/login">Контакты</a><a href="/visit?subscribe=1">Контакты</a>
            <a href="/file" download>Контакты</a><a href="/school">Контакты школы</a>
            <a href="#section">Контакты</a><a href="/contacts">Контакты</a>
            <a href="https://www.parish.example/contacts">Контакты</a>
        """.trimIndent()
        val pages = pages(site to root, contacts to "$own<p>$phone</p>")
        val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
        assertEquals(mapOf(VisitTopic.CONTACTS to contacts), report.links)
        assertEquals(listOf(site, contacts), pages.calls)
        assertEquals(VisitEvidence("+73452000011", contacts), report.phone)
    }

    @Test fun ambiguousContactPagesAreSkippedAndRepeatedDestinationsAreReadOnlyOnce() = runBlocking {
        val pages = pages(site to (own + nav + "<a href='/annex'>Наши контакты</a>" +
            "<a href='/way'>Схема проезда</a><a href='/way'>Доступная среда</a>"),
            directions to "$own<p>$access</p>")
        val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
        assertEquals(listOf(site, directions), pages.calls)
        assertEquals(mapOf(VisitTopic.ACCESS to directions, VisitTopic.DIRECTIONS to directions), report.links)
        assertEquals(VisitEvidence(access, directions), report.access)
        assertNull(report.phone)
    }

    @Test fun foreignRootOrNeighbourCannotSupplyFactsEvenOnTheSameHost() = runBlocking {
        for (heading in listOf(foreign, "$own<h2>Покровский храм</h2>", "<title>Покровский храм</title>$own")) {
            val pages = pages(site to "$heading$nav<p>$hours</p>")
            assertNull(ParishVisitLookup(pages).find(parish, source))
            assertEquals(listOf(site), pages.calls)
        }
        val pages = pages(site to own + nav, contacts to "$foreign<p>$phone</p><p>$hours</p>",
            directions to "$own<p>$entrance</p>")
        val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
        assertTrue(report.incomplete)
        assertNull(report.phone)
        assertNull(report.hours)
        assertEquals(VisitEvidence(entrance, directions), report.entrance)
    }

    @Test fun aSubheadingCanDisqualifyTheContactPageButCannotEstablishOwnership() = runBlocking {
        val link = "<a href='/contacts'>Контакты</a>"
        suspend fun lookup(heading: String, title: String = own): VisitReport {
            val pages = pages(site to title + link, contacts to "<h1>Контакты</h1>$heading<p>$phone</p><p>$hours</p>")
            return requireNotNull(ParishVisitLookup(pages).find(parish, source))
        }
        for (tag in listOf("h3", "h4", "h5", "h6", "div role='heading'")) {
            val report = lookup("<$tag>Покровский храм</${tag.substringBefore(' ')}>")
            assertNull(tag, report.phone)
            assertNull(tag, report.hours)
            assertTrue(tag, report.incomplete)
            assertFalse(tag, VisitTopic.CONTACTS in report.links)
        }
        for (label in listOf("Никольский храм", "Контактная информация")) {
            val actual = lookup("<h3>$label</h3><div hidden><h4>Покровский храм</h4></div>")
            assertEquals(VisitEvidence("+73452000011", contacts), actual.phone)
            assertFalse(actual.incomplete)
        }
        assertFalse(lookup("<h3>Никольский храм</h3>", "<h1>Добро пожаловать</h1>").hasFacts)
    }

    @Test fun hiddenNamesCannotConfirmTheHomeOrItsUnnamedContactsPage() = runBlocking {
        for (invisible in listOf("<div style='opacity:0'>$own</div>",
            "<h1><span class='d-none'>Никольский храм</span></h1>",
            "<h1><span class='visually-hidden'>Никольский храм</span></h1>",
            "<h1><del>Никольский храм</del></h1>",
            "<h1><span hidden>Никольский храм</span></h1>",
            "<h1><span style='opacity:.0'>Никольский храм</span></h1>")) {
            val pages = pages(site to "$invisible<p>$hours</p><a href='/contacts'>Контакты</a>",
                contacts to "<h1>Контакты</h1><p>$phone</p>")
            val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
            assertFalse(invisible, report.hasFacts)
        }
    }

    @Test fun aHiddenCaptionCannotCompeteWithTheVisibleContactLink() = runBlocking {
        val pages = pages(site to "$own<a href='/fake'><span hidden>Контакты</span></a>" +
            "<a href='/other' style='opacity:0'>Контакты</a>" +
            "<a href='/contacts' style='opacity:0.9'>Контакты<span class='d-none'> школы</span></a>",
            contacts to "<h1>Контакты</h1><p>$phone</p>")
        val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
        assertEquals(listOf(site, contacts), pages.calls)
        assertEquals(VisitEvidence("+73452000011", contacts), report.phone)
    }

    @Test fun genericSiteCannotVouchForAnotherUnnamedPage() = runBlocking {
        for (invisible in listOf("", "<div style='display: none'>$own</div>",
            "<h1 style='visibility:hidden'>Никольский храм</h1>", "<div class='d-none'>$own</div>")) {
            val pages = pages(site to "<h1>Добро пожаловать</h1>$invisible$nav<p>$hours</p>",
                contacts to "<h1>Контакты</h1><p>$phone</p>",
                directions to "$own<p>$access</p>")
            val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
            assertNull(invisible, report.hours)
            assertNull(invisible, report.phone)
            assertEquals(VisitEvidence(access, directions), report.access)
        }
    }

    @Test fun anUnnamedScheduleCanVetoTheUsualTimesButCannotSupplyVisitFacts() = runBlocking {
        val doors = "Храм открыт ежедневно с 7:00 до 19:00"
        val schedule = site + "schedule"
        val home = "<h1 class='overflow-hidden'>Никольский храм</h1>" +
            "<nav><a href='/schedule'>Расписание богослужений</a></nav>" +
            "<li class='overflow-hidden'>Расписание богослужений (общее кратко):Литургия в будни в 7:30, " +
            "в субботу и воскресенье в 8:00. $doors.</li>"
        suspend fun lookup(notice: String): VisitEvidence? {
            val pages = pages(site to home, schedule to "<h1>Расписание богослужений</h1>" +
                "$notice<p>$hours</p><p>$phone</p><p>$access</p>")
            val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
            assertEquals(listOf(site, schedule), pages.calls)
            assertEquals(VisitEvidence(doors, site), report.hours)
            assertNull(report.phone)
            assertNull(report.access)
            assertFalse(report.closureNotice)
            return report.usual
        }
        for (notice in listOf("<p>Перенесение мощей святителя Николая</p>", "<p hidden>Литургия отменена</p>",
            "<div class='comments'>Литургии не будет</div>", "<p>Занятия в школе отменены</p>",
            "<p>Отменены занятия в воскресной школе</p>", "<p>Литургия не отменена</p>",
            "<p>Богослужения не будут отменены</p>", "<p>Литургия. Перенесение мощей святителя Николая</p>",
            "<table><tr><td>Литургия</td></tr><tr><td>Отменена</td><td>Встреча в школе</td></tr></table>")) {
            assertEquals(notice, VisitEvidence("В будни в 07:30, в выходные в 08:00", site), lookup(notice))
        }
        for (notice in listOf("<p>Литургия по будням отменена</p>", "<p>Литургии <strong>не будет</strong></p>",
            "<p>Перенесение мощей святителя Николая. Начало службы перенесено</p>",
            "<p class='overflow-hidden'>Литургия отменена</p>",
            "<p>Все богослужения не состоятся</p>", "<p>Службы не будут совершаться</p>",
            "<p>Перенесение мощей святителя Николая. Богослужения не состоятся</p>",
            "<table><tr><td>Литургия</td><td>07:30</td><td>Отменена</td></tr></table>",
            "<table><tr><td>Отменена</td><td>07:30</td><td><p>Литургия</p></td></tr></table>",
            "<table><tr><td>Литургия</td><td>Отменена</td></tr></table>")) {
            assertNull(notice, lookup(notice))
        }
    }

    @Test fun anUnvisitedScheduleWithholdsOnlyTheUsualTimesWithinTheExistingBudget() = runBlocking {
        val doors = "Храм открыт ежедневно с 7:00 до 19:00"
        val profile = "<li>Расписание богослужений (общее кратко):Литургия в будни в 7:30, " +
            "в субботу и воскресенье в 8:00. $doors.</li>"
        val pages = pages(site to "$own$profile<nav>$nav<a href='/schedule'>Расписание богослужений</a></nav>",
            contacts to "<h1>Контакты</h1><p>$phone</p>", directions to "<h1>Как добраться</h1><p>$access</p>")
        val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
        assertEquals(listOf(site, contacts, directions), pages.calls)
        assertEquals(site + "schedule", report.links[VisitTopic.SCHEDULE])
        assertEquals(VisitEvidence(doors, site), report.hours)
        assertEquals(VisitEvidence("+73452000011", contacts), report.phone)
        assertEquals(VisitEvidence(access, directions), report.access)
        assertNull(report.usual)
    }

    @Test fun sharedSiteShowsNavigationWithoutImportingOneBuildingsContacts() = runBlocking {
        assertFalse(source.shared)
        for (url in listOf("https://www.parish.example/other", "http://parish.example/other")) {
            val neighbour = parish.copy(id = "other", name = "Покровский храм", website = url)
            val shared = requireNotNull(visitSource(parish, null, listOf(parish, neighbour)))
            assertTrue(url, shared.shared)
            val pages = pages(site to "$own$nav<p>$hours</p><p>$phone</p>")
            val report = requireNotNull(ParishVisitLookup(pages).find(parish, shared))
            assertEquals(mapOf(VisitTopic.CONTACTS to contacts, VisitTopic.DIRECTIONS to directions), report.links)
            assertFalse(report.hasFacts)
            assertEquals(listOf(site), pages.calls)
        }
    }

    @Test fun contradictoryFactsAreWithheldWithoutLosingUncontestedDirections() = runBlocking {
        val conflicting = pages(site to "$own$nav<p>$hours</p><p>$phone</p><p>$entrance</p>",
            contacts to "$own<p>Храм открыт с 8 до 18 часов</p><p>${phone.replace("011", "012")}</p>",
            directions to "$own<p>$entrance</p><p>$access</p>")
        val report = requireNotNull(ParishVisitLookup(conflicting).find(parish, source))
        assertNull(report.phone)
        assertNull(report.hours)
        assertEquals(VisitEvidence(entrance, site), report.entrance)
        assertEquals(VisitEvidence(access, directions), report.access)

        val closure = pages(site to "$own$nav<p>$hours</p><p>$entrance</p><p>$access</p>",
            contacts to "$own<p>Храм временно закрыт на ремонт.</p><p>$phone</p>",
            directions to "$own<p>$access</p>")
        val closed = requireNotNull(ParishVisitLookup(closure).find(parish, source))
        assertNull(closed.hours)
        assertNull(closed.entrance)
        assertNull(closed.access)
        assertEquals(VisitEvidence("+73452000011", contacts), closed.phone)
    }

    @Test fun homeNewsDoesNotClaimTheBuildingOrMaskOfficialVisitorPages() = runBlocking {
        val link = site + "liturgy"
        val home = """
            <title>Никольский храм | Официальный приходской сайт, по благословению настоятеля храма иерея</title>
            <h1 class="site-title">Никольский храм</h1>
            <nav><a href="/contacts">Контакты</a><a href="/liturgy">Расписание богослужений</a></nav>
            <article class="post type-post"><h1>В Покровском храме прошла встреча</h1>
            <p>Телефон для уточнения расписания: 8 (3452) 000-022</p></article>
            <article class="post type-post"><p>В воскресенье состоялся концерт</p></article>
        """.trimIndent()
        for (closed in listOf(false, true)) {
            val root = if (closed) home.replace("состоялся концерт", "храм закрыт на ремонт") else home
            val sitePages = pages(site to root, contacts to "<p>$hours</p>", link to "$own<p>$phone</p>")
            val found = requireNotNull(ParishVisitLookup(sitePages).find(parish, source))
            assertEquals(listOf(site, contacts, link), sitePages.calls)
            assertEquals(VisitEvidence("+73452000011", link), found.phone)
            assertEquals(if (closed) null else VisitEvidence(hours, contacts), found.hours)
            assertEquals(closed, found.closureNotice)
        }
    }

    @Test fun onlyAValidSelectedSourceCanOverrideTheDirectory() {
        val alternate = "https://nikola.example/"
        val evidence = "https://directory.example/nikola"
        val binding = ScheduleEntityIdentity.bind(parish, alternate, evidence, parish.name, ScheduleBindingMethod.ARTICLE_SCOPE)
        val state = InternetScheduleState(parish.id, website = alternate, siteEvidenceUrl = evidence, siteBinding = binding)
        assertEquals(alternate, visitSource(parish, state, listOf(parish))?.url)
        for (blocked in listOf(
            state.copy(parishId = "neighbour"), state.copy(sourceNeedsVerification = true),
            state.copy(publicationRejected = true), state.copy(sourceChangeBlock = ScheduleSourceChangeBlock.CONFLICT),
            state.copy(sourceChangeBlock = ScheduleSourceChangeBlock.HISTORY),
            state.copy(siteEvidenceUrl = site), state.copy(siteBinding = null),
            state.copy(website = site, siteBinding = null, customSource = contacts),
            state.copy(siteBinding = binding.copy(selectedIdentity = "old"))
        )) assertNull(visitSource(parish, blocked, listOf(parish)))
    }

    @Test fun unsuitableSitesAndStaleBuildingIdentityAreRejectedBeforeFetch() = runBlocking {
        for (url in listOf("http://parish.example/", "https://m.vk.com/parish", "https://t.me/parish",
            "https://azbyka.ru/temple", "https://www.openstreetmap.org/node/7", "")) {
            assertNull(url, visitSource(parish.copy(website = url), null, emptyList()))
        }
        val pages = pages()
        val lookup = ParishVisitLookup(pages)
        assertNull(lookup.find(parish.copy(address = "ул. Садовая, 9"), source))
        assertNull(lookup.find(parish.copy(id = "neighbour"), source))
        assertNull(lookup.find(parish, source.copy(url = "http://parish.example/")))
        assertTrue(pages.calls.isEmpty())
    }

    @Test fun failuresAreIsolatedAndForeignRedirectsNeverSupplyFacts() = runBlocking {
        val misleading = "$own<p>$phone</p>"
        val badResponses = listOf(
            html("https://other.example/contacts", misleading),
            html("http://parish.example/contacts", misleading),
            html(contacts, misleading).copy(contentType = "application/pdf"),
            html(contacts, misleading).copy(bytes = misleading.toByteArray().copyOf(1_500_001))
        )
        for (bad in badResponses) {
            assertNull(ParishVisitLookup(Site { bad }).find(parish, source))
        }
        for (bad in badResponses + listOf(null)) {
            val pages = Site { url ->
                when (url) {
                    site -> html(url, own + nav)
                    contacts -> bad ?: throw IOException("offline")
                    directions -> html(url, "$own<p>$entrance</p>")
                    else -> throw AssertionError("Unexpected visit to $url")
                }
            }
            val report = requireNotNull(ParishVisitLookup(pages).find(parish, source))
            assertTrue(report.incomplete)
            assertNull(report.phone)
            assertEquals(VisitEvidence(entrance, directions), report.entrance)
            assertEquals(listOf(site, contacts, directions), pages.calls)
        }
    }

    @Test fun cancellationDuringContactsIsNotARequestForTheNextPageOrAPartialReport() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val pages = Site { url ->
            if (url == site) html(site, "$own$nav<p>$hours</p>")
            else {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        val job = launch {
            ParishVisitLookup(pages).find(parish, source)
            fail("A cancelled visit must not publish any result")
        }
        withTimeout(5_000) { started.await() }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(listOf(site, contacts), pages.calls)

        // A transport can also cancel its own work while the caller remains active.
        val cancelled = Site { if (it == site) html(site, own + nav) else throw CancellationException("stopped") }
        try {
            ParishVisitLookup(cancelled).find(parish, source)
            fail("Cancellation must reach the caller")
        } catch (_: CancellationException) {
            assertEquals(listOf(site, contacts), cancelled.calls)
        }
    }

    @Test fun mapUsesCoordinatesOrASingleEncodedAddressAndNeverAnUnqualifiedCity() {
        fun destination(place: Parish): String {
            val raw = requireNotNull(parishMapUri(place))
            assertEquals("geo", URI(raw).scheme)
            assertTrue(raw.startsWith("geo:0,0?q="))
            assertFalse(raw.contains('&') || raw.contains('#') || raw.contains(' ') || raw.contains('+'))
            return URLDecoder.decode(raw.removePrefix("geo:0,0?q="), "UTF-8")
        }
        val located = parish.copy(latitude = 56.85, longitude = 35.9, shortName = "Храм + дом #1 & сад")
        assertEquals("56.85,35.9(Храм + дом #1 & сад)", destination(located))
        assertEquals("56.85,35.9(Никольский храм)", destination(located.copy(shortName = "")))
        for ((lat, lon) in listOf(0.0 to 0.0, 91.0 to 35.9, 56.85 to -181.0, Double.NaN to 35.9, 56.85 to null)) {
            assertEquals("Тверь, ул. Садовая, 7", destination(parish.copy(latitude = lat, longitude = lon)))
        }
        assertEquals("Тверь, ул. Садовая, 7", destination(parish.copy(address = "Тверь, ул. Садовая, 7")))
        assertNull(parishMapUri(parish.copy(address = " Тверь ")))
        assertNull(parishMapUri(parish.copy(address = "")))
    }
}
