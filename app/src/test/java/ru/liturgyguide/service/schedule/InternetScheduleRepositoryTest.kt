package ru.liturgyguide.service.schedule

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.ui.arrivalSchedule
import java.io.IOException
import java.time.Instant
import java.time.LocalDate

class InternetScheduleRepositoryTest {
    private val now = Instant.parse("2026-11-10T06:00:00Z")
    private val html = """<article data-day="2026-11-10"><li><time>09:00</time><span>Литургия</span></li></article>"""
    private fun parish(id: String = "osm:node:42", site: String = "") = Parish(id, "Храм", "Храм", "Москва", "Адрес", "", site,
        "Europe/Moscow", "", "", "", "", emptyList(), "", "")
    private class Cache : ScheduleCacheStore {
        val data = mutableMapOf<String, String>()
        var writes = 0
        override fun read(parishId: String) = data[parishId]
        override fun write(parishId: String, value: String) { writes++; data[parishId] = value }
    }
    private fun response(url: String, body: String, type: String = "text/html; charset=utf-8") = ScheduleResponse(url, body.toByteArray(), type)

    @Test fun plainDatedScheduleRemainsReadableBesideOnlyAnInertDayNumberPanel() = runBlocking {
        val site = "https://example.org/schedule/"
        val selected = parish(site = site).copy(name = "Никольский храм", shortName = "Никольский храм")
        val main = """<main><h1>Расписание ноябрь 2026</h1><div><h2>15 ноября</h2>
            <p>08:30 Часы<br>09:00 Божественная литургия<br>17:00 Вечерня</p></div></main>"""
        val numbers = "<aside><span data-day='1'>1</span><span data-day='2'>2</span></aside>"
        for (panel in listOf("", "<aside data-day='1'></aside>", numbers, "<div data-day='1'></div>",
            "<aside data-day='2026-11-15'></aside>", "<aside data-day='1'>Все службы отменены</aside>",
            "<aside data-day='1' title='Казанский храм'></aside>", "<aside class='bg_ortcal_schedule' data-day='1'></aside>")) {
            val calls = mutableListOf<String>()
            val repository = InternetScheduleRepository(ScheduleTransport { url ->
                calls += url
                response(url, panel + main)
            }, Cache(), siteResolver = ScheduleSiteResolver { null })
            val state = repository.refreshForVisit(selected, now)
            assertEquals(listOf(site), calls)
            if (panel in listOf("", "<aside data-day='1'></aside>", numbers)) {
                val publication = requireNotNull(state.publication) { panel }
                assertEquals(panel, listOf("08:30", "09:00", "17:00"), publication.events.map { it.time })
                assertTrue(publication.events.all { it.date == "2026-11-15" })
                assertEquals(site, publication.sourceUrl)
            } else assertNull(panel, state.publication)
            assertEquals(panel, state, repository.cached(selected))
        }
    }

    @Test fun numericSidebarDoesNotOverrideBuildingScopeOrReviveAWithdrawnDay() = runBlocking {
        val site = "https://example.org/schedule/"
        val selected = parish(site = site).copy(name = "Никольский храм", shortName = "Никольский храм")
        val panel = "<aside data-day='1'></aside>"
        val other = "<h1>Ноябрь 2026</h1><h2>Казанский храм</h2>" +
            "<article data-day='2026-11-15'><li><time>09:00</time><span>Литургия</span></li></article>"
        var body = panel + other
        val repository = InternetScheduleRepository(ScheduleTransport { response(it, body) }, Cache(),
            siteResolver = ScheduleSiteResolver { null })
        assertNull(repository.refreshForVisit(selected, now).publication)
        body = panel + html
        assertNotNull(repository.refresh(selected, now.plusSeconds(1), force = true).publication)
        body = panel + "<h1>Все службы отменены</h1>" + html
        val withdrawn = repository.refresh(selected, now.plusSeconds(2), force = true)
        assertTrue(withdrawn.sourceHasWithdrawals)
        assertTrue(withdrawn.publicationRejected)
        assertNull(withdrawn.publication)
        assertEquals(withdrawn, repository.cached(selected))
    }

    @Test fun `known website is visible before the first request without inventing a publication`() {
        val cache = Cache()
        val repo = InternetScheduleRepository(ScheduleTransport { error("Initial state must not request the network") }, cache)
        val selected = parish(site = "https://EXAMPLE.org/schedule/#top")
        val state = repo.cached(selected)
        assertEquals("https://example.org/schedule/", state.website)
        assertEquals(state.website, state.configuredWebsite)
        assertEquals(InternetScheduleStatus.IDLE, state.status)
        assertNull(state.publication)
        assertEquals("", state.checkedAt)
        assertEquals(0, cache.writes)
        assertEquals(state, OfflineInternetSchedules.cached(selected))
        assertEquals("", repo.cached(selected.copy(website = "javascript:alert(1)")).website)
    }

    @Test fun `exact OSM identity enriches a website then imports a real same origin schedule`() = runBlocking {
        val cache = Cache()
        val calls = mutableListOf<String>()
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            calls += url
            when (url) {
                "https://api.openstreetmap.org/api/0.6/node/42.json" -> response(url,
                    """{"elements":[{"type":"node","id":99,"tags":{"website":"https://wrong.org/"}},
                    {"type":"node","id":42,"tags":{"contact:website":"https://example.org/"}}]}""", "application/json")
                "https://example.org/" -> response(url, "<a href='/schedule/'>Расписание богослужений</a>")
                "https://example.org/schedule/" -> response(url, html)
                else -> error("Unexpected request $url")
            }
        }, cache)
        val selected = parish()
        val result = repo.refresh(selected, now)
        assertEquals(InternetScheduleStatus.READY, result.status)
        assertEquals(3, calls.size)
        assertEquals("https://example.org/schedule/", result.publication?.sourceUrl)
        assertEquals("liturgy", selected.withInternetSchedule(result, now).schedule.single().kind)
        assertEquals(result, repo.cached(selected))
        repo.refresh(selected, now.plusSeconds(60))
        assertEquals(3, calls.size)
        assertNull(repo.cached(parish("osm:node:43")).publication)
    }

    @Test fun `www redirect on a child schedule survives recreation and offline refresh`() = runBlocking {
        val cache = Cache()
        val selected = parish()
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            when (url) {
                "https://example.org/" -> response(url, "<a href='/schedule/'>Расписание</a>")
                "https://example.org/schedule/" -> response("https://www.example.org/schedule/", html)
                else -> error("Unexpected request $url")
            }
        }, cache)
        val result = repo.refresh(selected, now, sourceOverride = "https://example.org/")
        assertEquals(InternetScheduleStatus.READY, result.status)
        assertEquals("https://www.example.org/schedule/", result.publication?.sourceUrl)
        assertEquals("https://example.org/", result.customSource)
        assertEquals(result, repo.cached(selected))

        val restored = InternetScheduleRepository(ScheduleTransport { throw IOException() }, cache)
        assertEquals(result, restored.cached(selected))
        val offline = restored.refresh(selected, now.plusSeconds(60), force = true)
        assertEquals(InternetScheduleStatus.UNAVAILABLE, offline.status)
        assertEquals(result.publication, offline.publication)
        assertEquals(result.customSource, offline.customSource)
        assertEquals(offline, restored.cached(selected))

        // Accept only the transport's www alias, not arbitrary subdomains or unrelated sites.
        for (foreign in listOf("https://other.example.org/schedule/", "https://another.org/schedule/")) {
            cache.data[selected.id] = ScheduleCacheCodec.encode(result.copy(
                publication = result.publication!!.copy(sourceUrl = foreign)))
            assertNull(restored.cached(selected).publication)
        }
    }

    @Test fun `missing website unsupported PDF and failed refresh preserve a confirmed publication`() = runBlocking {
        val cache = Cache()
        var fail = false
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            if (fail) throw IOException()
            response(url, if (url.endsWith("pdf")) "PDF" else html, if (url.endsWith("pdf")) "application/pdf" else "text/html")
        }, cache)
        assertEquals(InternetScheduleStatus.NO_WEBSITE, repo.refresh(parish("custom:1"), now).status)
        val selected = parish(site = "https://example.org/")
        val ready = repo.refresh(selected, now)
        fail = true
        val failed = repo.refresh(selected, now.plusSeconds(60), force = true)
        assertEquals(InternetScheduleStatus.UNAVAILABLE, failed.status)
        assertEquals(ready.publication, failed.publication)
        val bundled = selected.copy(scheduleValidFrom = "2026-11-10", scheduleValidUntil = "2026-11-10",
            schedule = listOf(ParishService("2026-11-10", "10:00", "Литургия", "liturgy")))
        assertEquals(listOf("09:00"), bundled.withInternetSchedule(failed, now).schedule.map { it.time })
        fail = false
        val pdf = repo.refresh(selected, now.plusSeconds(120), force = true, sourceOverride = "https://example.org/schedule.pdf")
        assertEquals(InternetScheduleStatus.UNSUPPORTED, pdf.status)
        assertNull(pdf.publication) // Changing the source cannot silently keep data from the former source.
    }

    @Test fun `expired cache cannot drive current service and changing configured website invalidates binding`() = runBlocking {
        val repo = InternetScheduleRepository(ScheduleTransport { response(it, html) }, Cache())
        val selected = parish(site = "https://example.org/")
        val result = repo.refresh(selected, now)
        assertEquals(selected, selected.withInternetSchedule(result, now.plusSeconds(86_401)))
        assertNull(repo.cached(selected.copy(website = "https://another.org/")).publication)
        assertNull(repo.cached(selected.copy(timezone = "Europe/Helsinki")).publication)
        assertFalse(result.publication!!.isFresh(now.minusSeconds(1)))
    }

    @Test fun `cancelled or stale lookup never publishes a late result`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val cache = Cache()
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            entered.complete(Unit)
            withContext(NonCancellable) { release.await() }
            response(url, html)
        }, cache)
        val job = launch { repo.refresh(parish(site = "https://example.org/"), now) }
        entered.await()
        job.cancel()
        release.complete(Unit)
        job.join()
        assertEquals(0, cache.writes)
    }

    @Test fun `a lookup is bounded to three same origin HTML pages and never follows external links`() = runBlocking {
        val calls = mutableListOf<String>()
        var lookups = 0
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            calls += url
            response(url, "<a href='/schedule/1'>Расписание</a><a href='/schedule/2'>Расписание</a><a href='https://outside.org/schedule'>Расписание</a>")
        }, Cache(), siteResolver = ScheduleSiteResolver { lookups++; null })
        assertEquals(InternetScheduleStatus.UNSUPPORTED, repo.refresh(parish(site = "https://example.org/"), now).status)
        assertEquals(3, calls.size)
        assertEquals(1, lookups)
        assertTrue(calls.all { it.startsWith("https://example.org/") })
    }

    @Test fun `generic HTML table imports without a known site template`() = runBlocking {
        val repo = InternetScheduleRepository(ScheduleTransport { url -> response(url,
            "<h1>Расписание ноябрь 2026</h1><table><tr><td>15 ноября</td><td>09:00</td><td>Литургия</td></tr></table>") }, Cache())
        val state = repo.refresh(parish(site = "https://example.org/"), now)
        assertEquals(InternetScheduleStatus.READY, state.status)
        assertEquals("2026-11-15", state.publication!!.events.single().date)
        assertEquals("09:00", state.publication.events.single().time)
    }

    @Test fun `a future homepage announcement does not hide the linked current schedule`() = runBlocking {
        val calls = mutableListOf<String>()
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            calls += url
            response(url, if (url.endsWith("/schedule/"))
                "<h1>Ноябрь 2026</h1><p>11 ноября | 08:00 | Литургия</p>" else
                """<p>30.11.2026 09:00 Литургия</p><a href="/schedule/">Расписание богослужений</a>""")
        }, Cache())
        val result = repo.refresh(parish(site = "https://example.org/"), now)
        assertEquals(listOf("https://example.org/", "https://example.org/schedule/"), calls)
        assertEquals("https://example.org/schedule/", result.publication?.sourceUrl)
        assertEquals(listOf("2026-11-11"), result.publication?.events?.map { it.date })
    }

    @Test fun `a fresh source replaces the bundled time and source even when the bundle covers today`() = runBlocking {
        val selected = parish(site = "https://example.org/").copy(sourceUrl = "https://example.org/old/",
            scheduleSource = "Старое расписание", scheduleValidFrom = "2026-11-10", scheduleValidUntil = "2026-11-10",
            schedule = listOf(ParishService("2026-11-10", "10:00", "Литургия", "liturgy")))
        val repo = InternetScheduleRepository(ScheduleTransport { response(it, html) }, Cache())
        val effective = selected.withInternetSchedule(repo.refresh(selected, now), now)
        assertEquals(listOf("09:00"), effective.schedule.map { it.time })
        assertEquals(selected.website, effective.sourceUrl)
        assertEquals("Страница расписания прихода", effective.scheduleSource)
    }

    @Test fun `a dated cancellation filters a linked schedule without hiding the next day`() = runBlocking {
        val repo = InternetScheduleRepository(ScheduleTransport { url -> response(url,
            if (url.endsWith("/schedule/")) """<h1>Ноябрь 2026</h1><p>15 ноября 09:00 Литургия</p>
                <p>16 ноября 08:00 Литургия</p>""" else """<h1>Ноябрь 2026</h1>
                <h2>15 ноября - все службы отменены</h2><a href="/schedule/">Расписание</a>""") }, Cache())
        val selected = parish(site = "https://example.org/")
        val state = repo.refresh(selected, now)
        assertEquals(listOf("2026-11-16"), state.publication?.events?.map { it.date })
        assertFalse(state.publicationRejected)
        assertEquals(state, repo.cached(selected))
    }

    @Test fun `expiry after a partial cancellation keeps surviving dates saved and never restores the bundle`() = runBlocking {
        val cancelled = LocalDate.of(2026, 11, 15)
        val retained = cancelled.plusDays(1)
        val selected = parish(site = "https://example.org/").copy(
            scheduleValidFrom = cancelled.toString(), scheduleValidUntil = retained.toString(),
            schedule = listOf(ParishService(cancelled.toString(), "09:00", "Литургия", "liturgy"),
                ParishService(retained.toString(), "10:00", "Литургия", "liturgy")))
        val cache = Cache()
        val repository = InternetScheduleRepository(ScheduleTransport { url ->
            response(url, "<h1>Ноябрь 2026</h1><p>15 ноября все службы отменены</p>" +
                "<p>16 ноября 08:00 Литургия</p>")
        }, cache)
        val state = repository.refresh(selected, now)
        assertTrue(state.sourceHasWithdrawals)
        assertFalse(state.publicationRejected)
        assertEquals(listOf("08:00"), selected.withInternetSchedule(state, now.plusSeconds(86_400)).schedule.map { it.time })

        val expired = now.plusSeconds(86_401)
        val offline = InternetScheduleRepository(ScheduleTransport { throw IOException("Offline") }, cache)
        val restored = offline.cached(selected)
        val failed = offline.refresh(selected, expired, force = true)
        for (edition in listOf(restored, failed, offline.cached(selected))) {
            assertTrue(edition.sourceHasWithdrawals)
            val projected = selected.withInternetSchedule(edition, expired)
            assertTrue(projected.schedule.isEmpty())
            val missing = arrivalSchedule(projected, cancelled, expired, edition)
            assertNull(missing.featured)
            assertTrue(missing.entries.isEmpty())
            assertEquals(retained.toString(), missing.next?.service?.date)
            assertTrue(requireNotNull(missing.next).saved)
            val surviving = arrivalSchedule(projected, retained, expired, edition)
            assertEquals(listOf("08:00"), surviving.entries.map { it.time })
            assertTrue(surviving.saved)
        }
        assertTrue(selected.withInternetSchedule(restored.copy(publication = null), expired).schedule.isEmpty())
        assertEquals(selected, selected.withInternetSchedule(restored.copy(sourceHasWithdrawals = false), expired))
    }

    @Test fun `an explicit cancellation cannot fall through or resurrect cached and bundled events`() = runBlocking {
        val selected = parish(site = "https://example.org/").copy(scheduleValidFrom = "2026-11-10", scheduleValidUntil = "2026-11-15",
            schedule = listOf(ParishService("2026-11-10", "10:00", "Литургия", "liturgy")))
        val cache = Cache()
        var body = html
        val repo = InternetScheduleRepository(ScheduleTransport { response(it, body) }, cache)
        assertNotNull(repo.refresh(selected, now).publication)
        body = """<article class="hentry"><h1 class="entry-title">Ноябрь 2026</h1>
            <div class="entry-content"><h2>Все службы отменены</h2><p>15 Вс. 09:00 Литургия</p></div></article>"""
        val rejected = repo.refresh(selected, now.plusSeconds(60), force = true)
        assertNull(rejected.publication)
        assertTrue(rejected.publicationRejected)
        assertTrue(selected.withInternetSchedule(rejected, now).schedule.isEmpty())
        val restored = InternetScheduleRepository(ScheduleTransport { throw IOException() }, cache)
        assertEquals(rejected, restored.cached(selected))
        val offline = restored.refresh(selected, now.plusSeconds(120), force = true)
        assertTrue(offline.publicationRejected)
        assertTrue(selected.withInternetSchedule(offline, now).schedule.isEmpty())
        assertEquals(offline, restored.cached(selected))
        body = html
        val recovered = repo.refresh(selected, now.plusSeconds(180), force = true)
        assertFalse(recovered.publicationRejected)
        assertEquals(listOf("09:00"), selected.withInternetSchedule(recovered, now.plusSeconds(180)).schedule.map { it.time })
    }

    @Test fun `known day containers keep date and building context when a section needs general parsing`() = runBlocking {
        val selected = parish(site = "https://example.org/").copy(name = "Никольский храм", shortName = "Никольский храм")
        val page = """<h1>Ноябрь 2026</h1><h2>Казанский храм</h2>
            <article data-day="2026-11-15"><li><time>09:00</time><span>Литургия</span></li></article>
            <h2>Никольский храм</h2><article data-day="2026-11-15"><li><time>10:00</time><span>Литургия</span></li></article>"""
        val repo = InternetScheduleRepository(ScheduleTransport { response(it, page) }, Cache())
        val result = repo.refresh(selected, now)
        assertEquals(listOf("10:00"), result.publication?.events?.map { it.time })
    }

    @Test fun `new OCR conflict invalidates older HTML and cached events without inventing a global cancellation`() = runBlocking {
        val selected = parish(site = "https://example.org/")
        val cache = Cache()
        var includeImage = false
        val calls = mutableListOf<String>()
        val repository = InternetScheduleRepository(ScheduleTransport { url ->
            calls += url
            if (url.endsWith("schedule.jpg")) response(url, "image bytes", "image/jpeg")
            else response(url, html + if (includeImage) "<a href='/schedule.jpg'>Новое расписание</a>" else "")
        }, cache, ScheduleDocumentExtractor { response -> ScheduleDocument(response.url, "image", listOf(
            ScheduleDocumentPage(emptyList(), rawOcrEvidence = listOf("Все службы отменены"),
                ocrFailure = ScheduleOcrFailure.CONFLICTING_EVIDENCE))) },
            siteResolver = ScheduleSiteResolver { error("Conflicting source must not fall through to another publication") })
        assertNotNull(repository.refresh(selected, now).publication)
        includeImage = true
        val rejected = repository.refresh(selected, now.plusSeconds(60), force = true)
        assertTrue(calls.any { it.endsWith("schedule.jpg") })
        assertNull(rejected.publication)
        assertTrue(rejected.publicationRejected)
        assertFalse(rejected.sourceHasWithdrawals)
        assertEquals("https://example.org/schedule.jpg", rejected.sourceUrl)
        assertEquals(rejected, repository.cached(selected))
        val offline = InternetScheduleRepository(ScheduleTransport { throw IOException("offline") }, cache,
            siteResolver = ScheduleSiteResolver { error("Persisted rejection must not search an alternative") })
        val reopened = offline.refresh(selected, now.plusSeconds(120), force = true)
        assertNull(reopened.publication)
        assertTrue(reopened.publicationRejected)
        assertFalse(reopened.sourceHasWithdrawals)
        assertEquals(reopened, offline.cached(selected))
    }

    @Test fun `an ordinary document for another building does not erase a valid same source schedule`() = runBlocking {
        val selected = parish(site = "https://example.org/").copy(name = "Никольский храм", shortName = "Никольский храм")
        val repository = InternetScheduleRepository(ScheduleTransport { url ->
            if (url.endsWith("schedule.jpg")) response(url, "image bytes", "image/jpeg")
            else response(url, html + "<a href='/schedule.jpg'>Расписание соседнего храма</a>")
        }, Cache(), ScheduleDocumentExtractor { response -> ScheduleDocument(response.url, "image", listOf(
            ScheduleDocumentPage(listOf(ScheduleDocumentLine("Казанский храм", headingLevel = 1),
                ScheduleDocumentLine("10.11.2026 10:00 Литургия"))))) })
        val result = repository.refresh(selected, now)
        assertEquals(InternetScheduleStatus.READY, result.status)
        assertEquals(listOf("09:00"), result.publication?.events?.map { it.time })
        assertFalse(result.publicationRejected)
    }

    @Test fun `external PDF filename returning HTML cannot publish another site or follow its links`() = runBlocking {
        val selected = parish(site = "https://example.org/")
        val cache = Cache()
        val documentUrl = "https://outside.org/schedule.pdf"
        val calls = mutableListOf<String>()
        var lookups = 0
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            calls += url
            response(url, when (url) {
                selected.website -> "<a href='$documentUrl'>Расписание PDF</a>"
                documentUrl -> html + "<a href='/schedule/'>Еще расписание</a>"
                else -> error("Foreign HTML navigation must not be followed")
            })
        }, cache, siteResolver = ScheduleSiteResolver { lookups++; null })
        val state = repo.refresh(selected, now)
        assertEquals(listOf(selected.website, documentUrl), calls)
        assertEquals(1, lookups)
        assertEquals(InternetScheduleStatus.UNSUPPORTED, state.status)
        assertNull(state.publication)
        assertEquals(state, repo.cached(selected))
    }

    @Test fun `lazy original image returning foreign HTML cannot become a parish schedule`() = runBlocking {
        val selected = parish(site = "https://example.org/")
        val documentUrl = "https://cdn.example.org/current.jpg"
        val calls = mutableListOf<String>()
        var lookups = 0
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            calls += url
            response(url, when (url) {
                selected.website -> "<title>Расписание</title><img data-original='$documentUrl'>"
                documentUrl -> html + "<a href='/schedule/'>Расписание</a>"
                else -> error("Foreign HTML navigation must not be followed")
            })
        }, Cache(), ScheduleDocumentExtractor { error("An HTML response must never enter OCR") },
            siteResolver = ScheduleSiteResolver { lookups++; null })
        val state = repo.refresh(selected, now)
        assertEquals(listOf(selected.website, documentUrl), calls)
        assertEquals(1, lookups)
        assertEquals(InternetScheduleStatus.UNSUPPORTED, state.status)
        assertNull(state.publication)
    }

    @Test fun `same site document filename returning HTML still has a valid parish binding`() = runBlocking {
        val selected = parish(site = "https://example.org/")
        val documentUrl = "https://example.org/schedule.pdf"
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            response(url, if (url == selected.website) "<a href='$documentUrl'>Расписание PDF</a>" else html)
        }, Cache())
        val state = repo.refresh(selected, now)
        assertEquals(InternetScheduleStatus.READY, state.status)
        assertEquals(documentUrl, state.publication?.sourceUrl)
        assertEquals("html", state.publication?.documentFormat)
        assertEquals(state, repo.cached(selected))
    }

    @Test fun `explicit linked PDF on another host retains its source relationship through offline cache`() = runBlocking {
        val selected = parish(site = "https://example.org/")
        val cache = Cache()
        val documentUrl = "https://cdn.example.org/schedule.pdf"
        val repo = InternetScheduleRepository(ScheduleTransport { url ->
            if (url == selected.website) response(url, "<h1>Расписание</h1><a href='$documentUrl'>Скачать расписание PDF</a>")
            else response(url, "%PDF-fixture", "application/pdf")
        }, cache, ScheduleDocumentExtractor { data -> ScheduleDocument(data.url, "pdf", listOf(
            ScheduleDocumentPage(listOf(ScheduleDocumentLine("Ноябрь 2026"), ScheduleDocumentLine("15 Вс. 09:30 Исповедь и Литургия"))))) })
        val state = repo.refresh(selected, now)
        assertEquals(InternetScheduleStatus.READY, state.status)
        assertEquals(documentUrl, state.publication?.sourceUrl)
        assertEquals(selected.website, state.publication?.linkedFrom)
        assertEquals(state, repo.cached(selected))
        cache.data[selected.id] = ScheduleCacheCodec.encode(state.copy(publication = state.publication!!.copy(linkedFrom = "https://wrong.org/")))
        assertNull(repo.cached(selected).publication)
    }

    @Test fun `an unsuccessful lookup can retry after five minutes instead of hiding for six hours`() = runBlocking {
        var calls = 0
        var lookups = 0
        val repo = InternetScheduleRepository(ScheduleTransport { calls++; throw IOException() }, Cache(),
            siteResolver = ScheduleSiteResolver { lookups++; null })
        val selected = parish(site = "https://example.org/")
        repo.refresh(selected, now)
        assertEquals(1, calls)
        assertEquals(1, lookups)
        repo.refresh(selected, now.plusSeconds(60))
        assertEquals(1, calls)
        assertEquals(1, lookups)
        repo.refresh(selected, now.plusSeconds(301))
        assertEquals(2, calls)
        assertEquals(2, lookups)
    }

    @Test fun `failed refresh retains the accepted child document binding and visible stale schedule`() = runBlocking {
        for (externalImage in listOf(false, true)) {
            val selected = parish(site = "https://example.org/")
            val source = if (externalImage) "https://cdn.example.org/november.jpg" else "https://example.org/schedule/"
            val cache = Cache()
            val transport = ScheduleTransport { url ->
                when (url) {
                    selected.website -> response(url, "<h1>Расписание</h1><a href='$source'>Расписание</a>")
                    source -> if (externalImage) response(url, "fixture", "image/jpeg") else response(url,
                        "<article data-day='2026-11-12'><li><time>08:00</time><span>Литургия</span></li></article>")
                    else -> throw IOException("Unexpected URL")
                }
            }
            val extractor = ScheduleDocumentExtractor { data -> ScheduleDocument(data.url, "image", listOf(
                ScheduleDocumentPage(listOf(ScheduleDocumentLine("Ноябрь 2026"),
                    ScheduleDocumentLine("12 Чт. 08:00 Литургия"))))) }
            val ready = InternetScheduleRepository(transport, cache, extractor).refresh(selected, now)
            assertEquals(InternetScheduleStatus.READY, ready.status)
            val later = now.plusSeconds(90_000)
            val offline = InternetScheduleRepository(ScheduleTransport { throw IOException("Offline") }, cache)
            val failed = offline.refresh(selected, later, force = true)
            assertEquals(InternetScheduleStatus.UNAVAILABLE, failed.status)
            assertEquals(source, failed.sourceUrl)
            assertEquals(ready.publication, failed.publication)
            assertEquals(failed, offline.cached(selected))
            val display = arrivalSchedule(selected.withInternetSchedule(failed, later),
                LocalDate.parse("2026-11-12"), later, failed)
            assertEquals(listOf("08:00"), display.entries.map { it.time })
            assertTrue(display.saved)
            assertEquals("Сохраненное расписание - проверьте изменения", display.relation)
        }
    }
}
