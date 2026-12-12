package ru.liturgyguide.service.schedule

import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class AllSaintsIdentityTest {
    private val name = "Храм в честь всех Святых г. Самара"
    private val other = "Храм в честь Николая г. Самара"
    private val parish = Parish("custom:42", name, "Храм Всех Святых", "Самара", "Садовая, 7", "", "",
        "Europe/Samara", "", "", "", "", emptyList(), "", "", 53.2, 50.1)
    private val site = "https://church.example/"
    private val proof = "https://www.wikidata.org/wiki/Q42"
    private val now = Instant.parse("2026-11-17T02:00:00Z")
    private val wrong = listOf(other, "Храм Всех Скорбящих Радость", "Храм Всех Святых г. Самарканд",
        "Храм Всех Святых (Москва)", "Часовня Всех Святых", "Придел Всех Святых",
        "Храм Всех Святых, в земле Русской просиявших", "Нижний храм Всех Святых",
        "Храм Всех Святых при Никольском храме")

    @Test fun wordsOfDedicationAndCityCannotBeBorrowedFromAnotherChurch() {
        assertTrue(OpenScheduleSiteResolver.namesMatch(name, "Храм Всех Святых (Самара)"))
        for (title in wrong) {
            assertFalse(title, OpenScheduleSiteResolver.namesMatch(name, title))
            assertFalse(title, OpenScheduleSiteResolver.namesMatch(title, name))
        }
        assertFalse(OpenScheduleSiteResolver.namesMatch(parish.shortName, "Храм Всех Скорбящих Радость"))
    }

    @Test fun aSoleNearbyWrongArticleCannotChooseTheSite() = runBlocking {
        var title = other
        val requests = mutableListOf<String>()
        val resolver = OpenScheduleSiteResolver(ScheduleTransport { url ->
            requests += url
            val text = when {
                url.startsWith("https://ru.wikipedia.org/") ->
                    """{"query":{"pages":{"42":{"title":"$title","coordinates":[{"lat":53.2,"lon":50.1}],"pageprops":{"wikibase_item":"Q42"}}}}}"""
                url.startsWith("https://www.wikidata.org/") ->
                    """{"entities":{"Q42":{"claims":{"P856":[{"mainsnak":{"datavalue":{"value":"$site"}}}]}}}}"""
                else -> "{}"
            }
            ScheduleResponse(url, text.toByteArray(), "application/json")
        })
        assertNull(resolver.resolve(parish))
        assertTrue(requests.any { it.startsWith("https://ru.wikipedia.org/") })
        assertFalse(requests.any { it.startsWith("https://www.wikidata.org/") })
        title = "Храм Всех Святых (Самара)"
        assertEquals(site, resolver.resolve(parish)?.url)
    }

    @Test fun restoredArticleBindingRequiresTheSameDedicationWithoutResettingOtherProofs() {
        fun restored(title: String, method: ScheduleBindingMethod = ScheduleBindingMethod.ARTICLE_SCOPE): InternetScheduleState {
            val saved = InternetScheduleState(parish.id, InternetScheduleStatus.READY, site, site, now.toString(),
                SchedulePublication(parish.id, parish.timezone, site, site, now.toString(),
                    listOf(InternetService("2026-11-17", "08:00", "Литургия", "liturgy"))),
                configuredWebsite = "", siteEvidenceUrl = proof,
                siteBinding = ScheduleEntityIdentity.bind(parish, site, proof, title, method))
            return requireNotNull(ScheduleCacheCodec.decode(ScheduleCacheCodec.encode(saved), parish))
        }
        for (title in wrong) {
            val cached = restored(title)
            assertTrue(title, cached.sourceNeedsVerification)
            assertNull(title, cached.siteBinding)
            assertNull(title, cached.publication)
            assertFalse(title, cached.publicationRejected)
        }
        assertNotNull(restored("Храм Всех Святых (Самара)").publication)
        assertNotNull(restored(name, ScheduleBindingMethod.EXACT_MAP_LINK).publication)
    }

    @Test fun cityInCandidateNameOverridesProximityAndAFormerConfirmation() {
        val selected = parish.copy(name = parish.shortName)
        val identity = ScheduleEntityIdentity.fingerprint(selected)
        val foreign = ScheduleSourceCandidate(selectedIdentity = identity, provider = OfficialMapCandidateProvider.PROVIDER,
            providerLabel = "Карта", providerObjectId = "42", name = "Храм Всех Святых (Москва)", address = "",
            sourceUrl = site, evidenceUrl = proof, evidenceSha256 = "a".repeat(64), checkedAt = now.toString(),
            latitude = 53.2, longitude = 50.1, outcome = ScheduleIdentityOutcome.INSUFFICIENT, reason = "Проверьте сайт")
        fun restored(row: ScheduleSourceCandidate): InternetScheduleState {
            val confirmation = ScheduleCandidateConfirmation(1, ScheduleCandidateConfirmation.TYPE, identity, row, now.toString())
            val binding = ScheduleEntityIdentity.bind(selected, site, proof, row.name, ScheduleBindingMethod.USER_CONFIRMED)
                .copy(candidateConfirmation = confirmation)
            val saved = InternetScheduleState(selected.id, InternetScheduleStatus.READY, site, site, now.toString(),
                SchedulePublication(selected.id, selected.timezone, site, site, now.toString(),
                    listOf(InternetService("2026-11-17", "08:00", "Литургия", "liturgy"))),
                configuredWebsite = "", siteEvidenceUrl = proof, siteBinding = binding)
            return requireNotNull(ScheduleCacheCodec.decode(ScheduleCacheCodec.encode(saved), selected))
        }
        assertFalse(foreign.canConfirm(selected))
        val stale = restored(foreign)
        assertTrue(stale.sourceNeedsVerification)
        assertNull(stale.siteBinding)
        assertNull(stale.publication)
        val local = foreign.copy(name = "Храм Всех Святых (Самара)")
        assertTrue(local.canConfirm(selected))
        assertNotNull(restored(local).publication)
    }

    @Test fun repeatedHomePageNameAllowsCurrentContactsButContradictoryHeadingsDoNot() = runBlocking {
        val selected = parish.copy(name = parish.shortName, address = "Садовая улица, 7")
        val own = selected.name
        val home = OfficialMapCandidateProvider.HOME
        val api = OfficialMapCandidateProvider.API
        var title = own
        var heading = own
        val provider = OfficialMapCandidateProvider(ScheduleTransport { url ->
            val body = when {
                url == home -> "<script src='/unit/ymap-filters-box.js'></script>"
                url == home + "unit/ymap-filters-box.js" -> "token=LOCAL_WIDGET_REPLAY_060&country="
                url.startsWith(api) && "m=info" !in url -> """{"type":"FeatureCollection","features":[
                    {"id":42,"geometry":{"type":"Point","coordinates":[53.2,50.1]},"properties":{"hintContent":"$own"}}]}"""
                url.startsWith(api) -> """<div class="marker-info-content"><h1>$own</h1><ul>
                    <li><span class="ch">Адрес</span><span class="cnt">Садовая улица, 23</span></li>
                    <li><span class="ch">E-mail</span><span class="cnt">mail@church.example</span></li>
                    <li><span class="ch">Сайт</span><span class="cnt"><a href="$site">Сайт</a></span></li></ul></div>"""
                url == site -> """<html><title>$title</title><body><h1>$heading</h1><a href="/contacts">Контакты</a></body></html>"""
                url == site + "contacts" -> "<html><body>Адрес: Садовая улица, 7 Телефон: 123 E-mail: mail@church.example</body></html>"
                else -> error("Unexpected request $url")
            }
            ScheduleResponse(url, body.toByteArray(), if (body.startsWith("{")) "application/json" else "text/html; charset=UTF-8")
        }, Clock.fixed(now, ZoneOffset.UTC))
        suspend fun read() = provider.discover(selected, emptySet()).candidates.single()
        val current = read()
        assertEquals(selected.address, current.currentContactAddress)
        assertTrue(current.canConfirm(selected))
        title = "$own (Москва)"
        assertFalse(read().canConfirm(selected))
        title = own
        heading = other
        assertFalse(read().canConfirm(selected))
    }

    @Test fun titleSeparatorsCannotHideAnotherCityOrADifferentDedication() = runBlocking {
        val selected = parish.copy(website = site)
        val source = requireNotNull(visitSource(selected, null, listOf(selected)))
        val own = parish.shortName
        val rule = "<p>В будни в 07:30 Литургия</p>"
        suspend fun visit(title: String, heading: String = "", extra: String = "") = ParishVisitLookup(ScheduleTransport { url ->
            val html = "<title>$title</title>$heading<p>Храм открыт ежедневно с 7:00 до 19:00.</p>" +
                "<p>Телефон для уточнения расписания: 8 (846) 000-00-11</p>$extra"
            ScheduleResponse(url, html.toByteArray(), "text/html; charset=UTF-8")
        }).find(selected, source)
        fun weekly(title: String, heading: String = "") = RegularScheduleExtractor.extract(
            Jsoup.parse("<title>$title</title>$heading$rule", site), selected, site, site, now)
        assertNull(visit("$own | г. Москва", extra = rule))
        for (title in listOf("$own | г. Москва", "$own — г. Москва", "г. Москва | $own",
                "$own | в земле Русской просиявших", "$own | (Москва)", "$own | Самарканд",
                "$own | Официальный приходской сайт | город Москва")) {
            assertNull(title, visit(title))
            assertNull(title, weekly(title))
            assertNull(title, visit(title, "<h1>$name</h1>"))
            assertNull(title, weekly(title, "<h1>$name</h1>"))
        }
        for (title in listOf("$own | Официальный приходской сайт", "$own | г. Самара", "Контакты | $own")) {
            val report = requireNotNull(visit(title))
            assertEquals(title, "Храм открыт ежедневно с 7:00 до 19:00", report.hours?.value)
            assertEquals(title, "+78460000011", report.phone?.value)
            assertNotNull(title, weekly(title))
        }
    }

    @Test fun exactHeadingCanSupplyHoursAndPhoneButOneConflictingHeadingVetoesBoth() = runBlocking {
        val selected = parish.copy(website = site)
        val source = requireNotNull(visitSource(selected, null, listOf(selected)))
        suspend fun visit(heading: String, section: String = "") = ParishVisitLookup(ScheduleTransport { url ->
            val html = "<title>$name | Официальный приходской сайт</title><h1>$heading</h1>$section" +
                "<p>Храм открыт ежедневно с 7:00 до 19:00.</p><p>Телефон для уточнения расписания: 8 (846) 000-00-11</p>"
            ScheduleResponse(url, html.toByteArray(), "text/html; charset=UTF-8")
        }).find(selected, source)
        val report = requireNotNull(visit(name))
        assertEquals("Храм открыт ежедневно с 7:00 до 19:00", report.hours?.value)
        assertEquals("+78460000011", report.phone?.value)
        for (title in wrong) {
            assertNull(title, visit(title))
            assertNull(title, visit(name, "<h4>$title</h4>"))
        }
    }

    @Test fun weeklyRuleBelongsOnlyToTheExactBuildingAndLocality() {
        fun read(heading: String, selected: Parish = parish) = RegularScheduleExtractor.extract(
            Jsoup.parse("<h1>$heading</h1><p>В будни в 07:30 Литургия</p>", site), selected, site, site, now)
        val result = requireNotNull(read(name))
        assertEquals("07:30", result.forDate(LocalDate.of(2026, 11, 17), now).single().time.toString())
        assertNotNull(read("Храм ВСЕХ СВЯТЫХ"))
        for (title in wrong) {
            assertNull(title, read(title))
            assertNull(title, read(name, parish.copy(name = title)))
        }
        assertNull(read(name, parish.copy(city = "Москва")))
        assertFalse(ScheduleVenue.matches(name, parish.copy(name = other, address = name)))
    }

    @Test fun extractingAnInlineHeadingCannotDiscardAnUnverifiedPlaceOrSecondBuilding() {
        fun matches(title: String, selected: Parish) = ScheduleVenue.matches(ScheduleVenue.inlineLabel(title), selected)
        val local = parish.copy(name = parish.shortName)
        assertTrue(matches("Храм Всех\u00a0Святых, г. Самара", local))
        assertFalse(matches("Храм Всех Святых, г. Самара", local.copy(city = "")))
        for (title in listOf("Храм Всех Святых (Москва)", "Храм Всех Святых (---)",
                "Храм Всех Святых, в земле Российской просиявших", "$name | Никольская часовня",
                "Никольский храм / $name", "$name при больнице")) {
            assertFalse(title, matches(title, local))
        }
    }
}
