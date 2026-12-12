package ru.liturgyguide.service.schedule

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.nodes.Document
import ru.liturgyguide.model.Parish
import java.net.URI
import java.net.URLEncoder

/** Information read on demand. These values never enter SchedulePublication or the source picker. */
internal enum class VisitTopic(val title: String) {
    SCHEDULE("Расписание богослужений"), DIRECTIONS("Как добраться"), ACCESS("Доступность входа"), CONTACTS("Контакты"),
    HISTORY("История храма"), SHRINES("Святыни"), FIRST_VISIT("Впервые в храме")
}
internal data class VisitSource(val url: String, val owner: String, val shared: Boolean)
internal data class VisitEvidence(val value: String, val source: String)
internal data class VisitReport(
    val links: Map<VisitTopic, String> = emptyMap(),
    val hours: VisitEvidence? = null,
    val entrance: VisitEvidence? = null,
    val access: VisitEvidence? = null,
    val phone: VisitEvidence? = null,
    val incomplete: Boolean = false,
    val closureNotice: Boolean = false,
    val usual: VisitEvidence? = null,
) {
    val hasFacts get() = hours != null || entrance != null || access != null || phone != null || usual != null
}

internal fun visitSource(parish: Parish, state: InternetScheduleState?, churches: List<Parish>): VisitSource? {
    if (state != null && (state.parishId != parish.id || state.sourceNeedsVerification ||
            state.publicationRejected || state.sourceChangeBlock != ScheduleSourceChangeBlock.NONE)) return null
    val binding = state?.siteBinding
    val website = when {
        binding != null -> state.website.takeIf { binding.validFor(parish, it, state.siteEvidenceUrl) }
        !state?.customSource.isNullOrBlank() -> null
        else -> parish.website
    } ?: return null
    val url = ScheduleUrl.publicSource(website)?.takeIf { it.startsWith("https://") } ?: return null
    if (state != null && state.website.isNotBlank() && !ScheduleDocumentLinks.sameSite(url, state.website)) return null
    val host = URI(url).host.removePrefix("www.")
    if (host in setOf("vk.com", "vk.ru", "t.me", "ok.ru", "yandex.ru", "maps.google.com", "azbyka.ru",
            "openstreetmap.org", "cerkov.ru", "patriarchia.ru") || host.endsWith(".vk.com")) return null
    val shared = churches.any { it.id != parish.id && it.website.isNotBlank() &&
        ScheduleUrl.publicSource(it.website)?.let { other -> URI(other).host.removePrefix("www.") == host } == true }
    return VisitSource(url, ScheduleEntityIdentity.fingerprint(parish), shared)
}

/** The map app only receives the destination when the visitor explicitly asks to open it. */
internal fun parishMapUri(parish: Parish): String? {
    val lat = parish.latitude
    val lon = parish.longitude
    fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)) {
        return "geo:0,0?q=$lat,$lon(" + encode(parish.shortName.ifBlank { parish.name }.take(160)) + ")"
    }
    val address = parish.address.trim().takeIf { it.isNotBlank() && it != parish.city.trim() } ?: return null
    val target = listOf(parish.city.trim().takeUnless { address.contains(it, ignoreCase = true) }, address)
        .filterNotNull().joinToString(", ")
    return "geo:0,0?q=" + encode(target.take(350))
}

internal class ParishVisitLookup(private val transport: ScheduleTransport) {
    private val topicByCaption = mapOf(
        "расписание богослужений" to VisitTopic.SCHEDULE, "богослужебное расписание" to VisitTopic.SCHEDULE,
        "контакты" to VisitTopic.CONTACTS, "контакты и реквизиты" to VisitTopic.CONTACTS,
        "наши контакты" to VisitTopic.CONTACTS, "контактная информация" to VisitTopic.CONTACTS,
        "контакты и проезд" to VisitTopic.DIRECTIONS, "как проехать" to VisitTopic.DIRECTIONS,
        "как добраться" to VisitTopic.DIRECTIONS, "схема проезда" to VisitTopic.DIRECTIONS,
        "как нас найти" to VisitTopic.DIRECTIONS, "адрес и проезд" to VisitTopic.DIRECTIONS,
        "доступная среда" to VisitTopic.ACCESS, "маломобильным прихожанам" to VisitTopic.ACCESS,
        "информация для маломобильных граждан" to VisitTopic.ACCESS,
        "история храма" to VisitTopic.HISTORY, "история прихода" to VisitTopic.HISTORY,
        "история подворья" to VisitTopic.HISTORY, "святыни храма" to VisitTopic.SHRINES,
        "святыни" to VisitTopic.SHRINES, "наши святыни" to VisitTopic.SHRINES,
        "первый раз в храме" to VisitTopic.FIRST_VISIT, "впервые в храме" to VisitTopic.FIRST_VISIT
    )
    // These parsed documents belong only to this lookup. Read headings and captions after
    // cleanup so that a hidden span inside a visible heading cannot vouch for a parish.
    private fun clean(page: Document) {
        ScheduleHtmlDiscussion.removeFrom(page)
        page.select("script,style,noscript,template,iframe,form,del,s,strike,.comment,.reviews,.widget_recent_comments,[contenteditable=true]").remove()
        page.select("[style]").filter { it.attr("style").contains("line-through", ignoreCase = true) }.forEach { it.remove() }
        ParishVisibility.removeFrom(page)
    }

    private val unsuitablePath = Regex("""(?i)(?:^|/)(?:logout|login|register|admin|wp-admin|subscribe|delete|feed)(?:[/.]|$)|\.(?:zip|pdf|apk|docx?|png|jpg|webp)$""")

    private fun link(base: String, raw: String): String? = runCatching {
        if (raw.isBlank() || raw.startsWith('#') || raw.length > 1024) return null
        val safe = ScheduleUrl.publicSource(URI(base).resolve(raw.trim()).toASCIIString()) ?: return null
        val uri = URI(safe)
        if (!ScheduleDocumentLinks.sameSite(base, safe) || safe == base || !safe.startsWith("https://") ||
            unsuitablePath.containsMatchIn(uri.path) || (uri.query != null && !uri.query.matches(Regex("""(?:page_id|p)=\d{1,9}""")))) return null
        safe
    }.getOrNull()

    private fun links(page: Document): Map<VisitTopic, String> {
        val choices = linkedMapOf<VisitTopic, MutableSet<String>>()
        for (a in page.select("a[href]").take(500)) {
            val label = a.text()
            if (label.length !in 4..70) continue
            val topic = topicByCaption[ScheduleEntityIdentity.normalize(label)] ?: continue
            if (a.hasAttr("download")) continue
            val href = link(page.location(), a.attr("href")) ?: continue
            choices.getOrPut(topic) { linkedSetOf() }.add(href)
        }
        // Never select one of several different parish contacts simply by source order.
        fun canonical(url: String): String = url.removePrefix("https://").removePrefix("www.")
        return choices.mapNotNull { (key, urls) ->
            urls.distinctBy(::canonical).singleOrNull()?.takeUnless { canonical(it) == canonical(page.location()) }
                ?.let { key to it }
        }.toMap()
    }

    private enum class Match { OWN, GENERIC, FOREIGN }
    private fun scope(page: Document, parish: Parish): Match {
        fun visibleHeadings(selector: String) = page.select(selector).take(46).map { it.text() }
        val headings = visibleHeadings("h1,h2,.site-title,[itemprop=legalName]")
        val sections = visibleHeadings("h3,h4,h5,h6,[role=heading]")
        if (headings.size > 45 || sections.size > 45) return Match.FOREIGN
        // A subsection may identify another church's contacts. It cannot prove page ownership.
        if (sections.any { text ->
                text.length > 240 || (ScheduleVenue.isLabel(text) &&
                    ScheduleEntityIdentity.normalize(text) !in topicByCaption && !ScheduleVenue.matches(text, parish))
            }) return Match.FOREIGN
        // A WordPress subtitle naming the rector also appears in the page title.
        // Match only the subtitle itself, never a further dedication or place of worship.
        val subtitle = Regex("(?iu)Официальный приходской сайт, по благословению настоятеля храма (?:иерея|протоиерея)(?: [а-яё-]{2,30}){0,3}")
        fun isSubtitle(text: String) = subtitle.matches(text) &&
            !Regex("(?iu)храм|церк|собор").containsMatchIn(text.substringAfter("храма "))
        val title = page.title()
        if (!AllSaintsDedication.allowsTitle(parish.name, title, parish.city) {
                isSubtitle(it) || ScheduleEntityIdentity.normalize(it) in topicByCaption
            }) return Match.FOREIGN
        val names = (headings + title.split('|', '—')).map { it.trim() }
            .filterNot(::isSubtitle)
            .filter { it.length in 5..240 && ScheduleVenue.isLabel(it) }
            .filterNot { ScheduleEntityIdentity.normalize(it) in topicByCaption }
        if (names.any { !ScheduleVenue.matches(it, parish) }) return Match.FOREIGN
        return if (names.isEmpty()) Match.GENERIC else Match.OWN
    }

    suspend fun find(parish: Parish, source: VisitSource): VisitReport? = withContext(Dispatchers.IO) {
        if (source.owner != ScheduleEntityIdentity.fingerprint(parish) || !source.url.startsWith("https://") ||
            ScheduleUrl.publicSource(source.url) != source.url) return@withContext null
        suspend fun page(url: String): Document? = try {
            currentCoroutineContext().ensureActive()
            withTimeoutOrNull(4500) {
                val response = transport.fetchBounded(url, 1_500_000)
                val safe = ScheduleUrl.publicSource(response.url)
                if (safe == null || safe != response.url || !ScheduleDocumentLinks.sameSite(source.url, safe)) null
                else response.html()
            }
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (_: Exception) { null }
        val root = page(source.url) ?: return@withContext null
        // An index can contain dozens of unrelated news headlines, dates and phone numbers.
        // Never mine those for contacts. Keep explicit closure/repair warnings as a veto.
        val postSelector = "article.type-post,article.news-preview"
        val newsIndex = root.select(postSelector).size >= 2 && root.selectFirst("h1.site-title,h1.logo") != null
        clean(root)
        var warning = false
        var scheduleChange = false
        if (newsIndex) {
            val posts = root.select(postSelector)
            val alert = Regex("(?iu)закрыт|перекрыт|недоступ|ремонт|не работает|временно|режим работы|часы работы")
            warning = posts.any { alert.containsMatchIn(it.text()) }
            // A cancellation can invalidate a weekday rule without closing the building.
            scheduleChange = posts.any { ScheduleCancellation.containsMatchIn(it.text()) }
            posts.remove()
        }
        val first = scope(root, parish)
        if (first == Match.FOREIGN) return@withContext null
        val topics = links(root)
        if (source.shared) return@withContext VisitReport(topics)
        val pages = mutableListOf<Document>()
        if (first == Match.OWN) pages += root
        var incomplete = false
        val foreign = mutableSetOf<String>()
        // At most the requested page and two labelled visitor pages, never recursive.
        val next = listOf(VisitTopic.CONTACTS, VisitTopic.DIRECTIONS, VisitTopic.ACCESS, VisitTopic.SCHEDULE)
            .mapNotNull { topics[it] }.distinct().take(2)
        // Keep the existing visit budget and the contact/directions pages. If the
        // timetable falls outside the budget, its exceptions remain unchecked.
        val uncheckedSchedule = topics[VisitTopic.SCHEDULE]?.let { it !in next } == true
        for (url in next) {
            val doc = page(url)
            if (doc == null) { incomplete = true; continue }
            clean(doc)
            when (scope(doc, parish)) {
                Match.FOREIGN -> { incomplete = true; foreign += url; continue }
                Match.GENERIC -> if (url == topics[VisitTopic.SCHEDULE]) {
                    // This linked page may contradict the weekly rule, but cannot establish
                    // any fact about the building, including closure or new service times.
                    if (ParishVisitFacts.hasScheduleChange(doc)) scheduleChange = true
                    continue
                } else if (first != Match.OWN) continue
                Match.OWN -> Unit
            }
            pages += doc
        }
        currentCoroutineContext().ensureActive()
        val facts = pages.map { it.location() to ParishVisitFacts.extract(it) }
        val allowed = if (pages.size == 1) facts.single().second else ParishVisitFacts.combined(pages)
        fun evidence(value: (ParishVisitFacts) -> String?): VisitEvidence? {
            val text = value(allowed) ?: return null
            val url = facts.firstOrNull { text == value(it.second) }?.first ?: return null
            return VisitEvidence(text, url)
        }
        VisitReport(topics.filterValues { it !in foreign }, evidence { it.hours }.takeUnless { warning },
            evidence { it.entrance }.takeUnless { warning }, evidence { it.access }.takeUnless { warning },
            evidence { it.schedulePhone }, incomplete || warning, closureNotice = warning,
            usual = evidence { it.usual }.takeUnless { warning || incomplete || scheduleChange || uncheckedSchedule })
    }
}
