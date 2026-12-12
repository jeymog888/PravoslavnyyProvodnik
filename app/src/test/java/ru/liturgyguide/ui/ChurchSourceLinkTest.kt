package ru.liturgyguide.ui

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.schedule.*
import java.net.IDN

class ChurchSourceLinkTest {
    private val website = "https://xn----7sbbgncsdakjgxi3cgfp8d.xn--p1ai/"
    private val schedule = website + "schedule"
    private val poster = "https://static.tildacdn.com/abc/1.JPG?key=a%26b"
    private val parish = Parish("selected", "Храм", "Храм", "Москва", "", "", website, "Europe/Moscow",
        "", "", "", "", emptyList(), "", "")
    private val edition = SchedulePublication(parish.id, parish.timezone, website, poster, "2026-12-12T06:00:00Z",
        emptyList(), documentFormat = "image", linkedFrom = schedule)
    private val current = InternetScheduleState(parish.id, website = website, sourceUrl = poster, publication = edition)

    @Test fun onlyAnUnambiguousRussianDomainGetsADisplayName() {
        val source = requireNotNull(churchSourceLink(website, website))
        assertEquals("елисаветинский-храм.рф", source.host)
        assertEquals(ChurchLinkKind.SITE, source.kind)
        assertEquals(website, source.url)
        for (domain in listOf("хрaм.рф", "храм.ру", "храм.example", "mix.храм.рф", "хрім.рф", "xn--abc.xn--p1ai")) {
            val ascii = IDN.toASCII(domain)
            assertEquals(ascii, churchSourceLink("https://$ascii/", null)?.host)
        }
        for (bad in listOf("", "file:///tmp/1.jpg", "https://name@example.org/file", "https://127.0.0.1/p.pdf",
            "https://example.org/p\u202eevil", "https://example.org:8080/a")) assertNull(churchSourceLink(bad, null))
    }

    @Test fun theAttachmentAndItsParentAreDifferentActionsWithUnchangedAddresses() {
        val links = churchScheduleLinks(parish, current, website)
        assertEquals(listOf(ChurchLinkKind.IMAGE, ChurchLinkKind.PAGE), links.map { it.kind })
        assertEquals(listOf(poster, schedule), links.map { it.url })
        assertEquals("static.tildacdn.com", links.first().host)
        assertEquals("елисаветинский-храм.рф", links.last().host)
        val composed = current.copy(sourceUrl = schedule, publication = edition.copy(sourceUrl = schedule))
        assertEquals(ChurchLinkKind.PAGE, churchScheduleLinks(parish, composed, website).single().kind)
    }

    @Test fun aNestedParishAddressAloneDoesNotPromiseASchedule() {
        for (site in listOf(website + "contacts/", website + "index.php?section=a%26b")) {
            val selected = parish.copy(website = site)
            val fallback = churchScheduleLinks(selected, null, site).single()
            assertEquals(ChurchLinkKind.SITE, fallback.kind)
            assertEquals(site, fallback.url)
            val noEdition = current.copy(website = site, sourceUrl = site, publication = null)
            assertEquals(fallback, churchScheduleLinks(selected, noEdition, site).single())
            val confirmed = noEdition.copy(publication = edition.copy(website = site, sourceUrl = site,
                documentFormat = "html", linkedFrom = ""))
            assertEquals(ChurchLinkKind.PAGE, churchScheduleLinks(selected, confirmed, site).single().kind)
        }
    }

    @Test fun anImageWithoutItsParentOffersTheParishAddressWithoutInventingASchedulePage() {
        val site = website + "contacts/"
        val selected = parish.copy(website = site)
        val attachment = current.copy(website = site, publication = edition.copy(website = site, linkedFrom = ""))
        val links = churchScheduleLinks(selected, attachment, site)
        assertEquals(listOf(ChurchLinkKind.IMAGE, ChurchLinkKind.SITE), links.map { it.kind })
        assertEquals(listOf(poster, site), links.map { it.url })
        val linked = attachment.copy(publication = edition.copy(website = site, linkedFrom = site))
        assertEquals(ChurchLinkKind.PAGE, churchScheduleLinks(selected, linked, site).last().kind)
    }

    @Test fun unverifiedOrForeignMetadataCannotProvideAParentOrConferOwnership() {
        for (record in listOf(null, edition.copy(linkedFrom = "https://other.example/"), edition.copy(parishId = "other"),
            edition.copy(sourceUrl = "https://other.example/file.jpg"), edition.copy(website = "https://other.example/"))) {
            assertEquals(listOf(poster, website), churchScheduleLinks(parish, current.copy(publication = record), website).map { it.url })
        }
        val unknown = current.copy(sourceNeedsVerification = true)
        assertEquals(poster, churchScheduleLinks(parish, unknown, website).single().url)
        assertEquals(website, churchScheduleLinks(parish, current.copy(parishId = "other"), website).single().url)
        assertEquals(poster, churchScheduleLinks(parish, current, "https://other.example/").single().url)
        assertEquals(ChurchLinkKind.SOURCE, churchSourceLink("https://other.example/", website)?.kind)
        assertEquals(ChurchLinkKind.SOURCE, churchSourceLink("https://static.tildacdn.com/", poster)?.kind)
    }

    @Test fun fileClassificationUsesThePathAndMatchedEvidenceRatherThanQueryText() {
        assertEquals(ChurchLinkKind.PAGE, churchSourceLink(website + "schedule?ref=poster.jpg", website)?.kind)
        assertEquals(ChurchLinkKind.PDF, churchSourceLink(website + "poster%2EPdF?key=1", website)?.kind)
        assertEquals(ChurchLinkKind.FILE, churchSourceLink(website + "services.docx", website)?.kind)
        val dynamic = "https://media.example/download?item=2"
        val source = current.copy(sourceUrl = dynamic, publication = edition.copy(sourceUrl = dynamic))
        assertEquals(ChurchLinkKind.IMAGE, churchScheduleLinks(parish, source, website).first().kind)
        assertEquals(ChurchLinkKind.SOURCE, churchScheduleLinks(parish, source.copy(publication = null), website).first().kind)
    }
}
