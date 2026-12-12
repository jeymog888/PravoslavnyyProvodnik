package ru.liturgyguide.service.schedule

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.time.LocalDate
import java.time.YearMonth
import ru.liturgyguide.model.Parish

data class ScheduleDocumentLink(val url: String, val linkedFrom: String, val document: Boolean)

/** Cross-site documents are accepted only when explicitly linked from the selected parish page. */
object ScheduleDocumentLinks {
    private val extension = Regex("(?i)\\.(pdf|jpe?g|png|webp)(?:\\?|$)")
    private val schedule = Regex("(?iu)(расписан|raspisan|schedule|богослужен)")
    private val serviceSchedule = Regex("(?iu)(?<![а-яё])(?:расписани[ея]|график|порядок)[\\s\\p{P}]+(?:богослужени[йя]|служб)(?![а-яё])")
    // The same parish menu can offer both timetables. A Sunday school page can
    // otherwise spend an HTML request and all three OCR slots on its class posters.
    private val classTimetable = Regex("(?iu)расписание\\s+(?:(?:занятий|уроков)(?:\\s+в\\s+воскресной\\s+школе)?|(?:занятий\\s+)?воскресной\\s+школы)[.:]?")
    private val serviceCue = Regex("(?iu)(?:богослуж|служб|литурги|вечерн|всенощ|утрен|молеб|исповед|панихид|акафист|bogoslu|sluzh|liturg|измен|уточнен|обновлен)")
    private val pageControl = Regex("(?iu)(?:следующ[а-яё]*\\s+страниц|предыдущ[а-яё]*\\s+страниц|страниц[а-яё]*\\s*\\d)")
    private val decorativeImage = Regex("(?iu)(?:^|[\\s/_.-])(logo|логотип|icon|иконка|tildacopy|t-tildalabel)(?=$|[\\s/_.-])")

    private val raster = Regex("(?i)\\.(jpe?g|png|webp)(?:\\?|$)")
    private const val MAX_LINKS = 12
    private val monthWords = listOf("январ", "феврал", "март", "апрел", "ма", "июн", "июл", "август", "сентябр", "октябр", "ноябр", "декабр")
    private val monthYear = Regex("(?iu)(?<![а-яё])((?:январ|феврал|апрел|июн|июл|сентябр|октябр|ноябр|декабр)[ьяе]|март[ае]?|ма[йяе]|август[ае]?)\\s+(20[0-9]{2})(?![0-9])")
    private val hidden = "[hidden],[aria-hidden=true],[inert],.modal"
    private val hiddenStyle = Regex("(?iu)display\\s*:\\s*none|visibility\\s*:\\s*hidden")

    internal data class Discovery(val links: List<ScheduleDocumentLink>, val publicationPages: Set<String>, val frames: Set<String>)

    fun find(page: Document): List<ScheduleDocumentLink> = discover(page).links

    internal fun discover(page: Document, today: LocalDate? = null): Discovery {
        val links = mutableListOf<ScheduleDocumentLink>()
        val preferredHtml = mutableSetOf<String>()
        val pinned = mutableSetOf<String>()
        val datedRanks = mutableMapOf<String, Int>()
        val explicitDocuments = mutableSetOf<String>()
        val requireDocumentLabel = MyPrihodScheduleHtml.appliesTo(page)
        val copy = page.clone()
        ScheduleHtmlDiscussion.removeFrom(copy)
        copy.select("nav,footer,aside,header,[role=navigation],.sidebar,#sidebar,#header,#footer,.header-links,#t-header,#t-footer,.t-tildalabel").remove()
        // Hidden site-wide dialogs must not borrow the page's schedule heading for
        // unlabelled downloads. Explicit schedule anchors are still read from page below.
        copy.select("[hidden],[aria-hidden=true],.modal").remove()
        val content = copy.selectFirst("main,[role=main]") ?: copy.body()
        // Some site builders publish their visible page heading as a div. Page metadata is
        // a fallback only: a news heading must not inherit a site's generic schedule title.
        val headings = copy.select("h1,h2,h3,[role=heading],.t-title").filter { it.text().isNotBlank() }
        val primaryHeadings = headings.filter { it.tagName() == "h1" || it.attr("aria-level") == "1" }
        val metadata = copy.title() + " " + copy.select("meta[property=og:title]").attr("content")
        // A small "Богослужения" subsection of a contact page does not make its
        // portraits, prayers and social icons timetable attachments.
        val schedulePage = schedule.containsMatchIn((primaryHeadings.ifEmpty { headings }).joinToString(" ") { it.text() }) ||
            (headings.isEmpty() && schedule.containsMatchIn(metadata))
        // Wordpress often renders multiple posts as div.hentry. A title in a
        // neighbouring post does not assign a date or topic to an untitled photograph.
        val posts = "article,.hentry"
        val multiplePosts = copy.select(posts).size > 1
        val pageHeading = headings.any { it.closest(posts) == null && schedule.containsMatchIn(it.text()) }
        fun inSchedule(element: Element): Boolean {
            val article = element.closest(posts)
            val articleHeadings = article?.select("h1,h2,h3,[role=heading],.t-title")
                ?.filter { it.closest(posts) === article && it.text().isNotBlank() }.orEmpty()
            if (articleHeadings.isEmpty()) return schedulePage && (!multiplePosts || pageHeading)
            val primary = articleHeadings.filter { it.tagName() == "h1" || it.attr("aria-level") == "1" }
            return schedule.containsMatchIn(primary.ifEmpty { articleHeadings }.joinToString(" ") { it.text() })
        }
        // A schedule heading does not make every attachment in the site's footer a schedule.
        // Keep all articles on the cleaned page: the schedule need not be its first article.
        val contentLinks = copy.select("a[href]").asSequence().filter {
            extension.containsMatchIn(it.attr("href")) && inSchedule(it)
        }.mapNotNull { ScheduleUrl.publicSource(it.absUrl("href")) }.toSet()
        // An archive often labels each link by period only. Scope such links to one
        // unambiguous heading in their own section. Site titles and menus are insufficient.
        val archiveHeadings = mutableMapOf<Element, Element?>()
        fun inArchive(element: Element): Boolean {
            if (element.closest("nav,aside,header,footer,[role=navigation],.sidebar,.menu,.pagination") != null ||
                !visibleElement(element)) return false
            val scope = "article,section,main,[role=main],body"
            val owner = element.closest(scope) ?: return false
            if (owner !in archiveHeadings) {
                archiveHeadings[owner] = owner.select("h1,h2,h3,[role=heading],.t-title").filter {
                    it.closest(scope) === owner && it.closest("nav,aside,header,footer,[role=navigation],.sidebar") == null &&
                        visibleElement(it) && !ScheduleHtmlDiscussion.contains(it)
                }.singleOrNull()?.takeIf { serviceSchedule.matches(visibleCaption(it).trimEnd(':', '.')) }
            }
            val heading = archiveHeadings[owner] ?: return false
            // A date before that heading belongs to a different block.
            val block = generateSequence(element) { it.parent() }.firstOrNull { it.parent() === owner } ?: return false
            return heading.parent() === owner && heading.elementSiblingIndex() < block.elementSiblingIndex()
        }
        fun period(visible: String): SchedulePublicationWindow? {
            val title = serviceSchedule.find(visible)?.takeIf { it.range.first == 0 }
            val caption = if (title == null) visible else visible.substring(title.range.last + 1).trimStart(' ', ':', '-', '–', '—')
            return SchedulePublicationWindow.read(caption)
        }
        // Navigation often contains the only schedule link; retain anchors there, but not images.
        page.select("a[href]").asSequence().filterNot(ScheduleHtmlDiscussion::contains).take(1_000).forEach { anchor ->
            val publishedUrl = ScheduleUrl.publicSource(anchor.absUrl("href")) ?: return@forEach
            // WordPress sharing buttons repeat the schedule pathname but perform a share
            // action. Require both explicit button metadata and its action parameter; normal
            // date/page queries and public share-token document links remain eligible.
            val sharingButton = anchor.hasAttr("data-shared") || anchor.classNames().any { it.startsWith("share-") }
            val sharingAction = publishedUrl.substringAfter('?', "").split('&').any {
                decoded(it.substringBefore('=')).equals("share", ignoreCase = true)
            }
            if (sharingButton && sharingAction) return@forEach
            val caption = anchor.text()
            val accessibleLabel = if (visibleElement(anchor))
                listOf(anchor.attr("aria-label"), anchor.attr("title"),
                    anchor.select("img[alt]").filter(::visibleElement).joinToString(" ") { it.attr("alt") }
                ).joinToString(" ") else ""
            val label = caption + " " + decoded(anchor.attr("href")) + " " + accessibleLabel
            val binary = extension.containsMatchIn(publishedUrl)
            // Only a complete, unambiguous caption excludes a class timetable.
            // Never drop mixed notices, cancellations or a second link to the same URL.
            if (!binary && classTimetable.matches(caption) && !serviceCue.containsMatchIn(label) &&
                !ScheduleCancellation.containsMatchIn(label)) return@forEach
            val archive = !requireDocumentLabel && caption.length in 4..100 && "20" in caption &&
                SchedulePublicationWindow.read(caption) != null && inArchive(anchor) && visibleCaption(anchor) == caption &&
                sameSite(page.baseUri(), publishedUrl)
            if (!archive && !schedule.containsMatchIn(label) && !serviceSchedule.containsMatchIn(caption) &&
                !(binary && !requireDocumentLabel && publishedUrl in contentLinks)) return@forEach
            val url = if (binary) publishedUrl else secureHtmlLink(page.baseUri(), publishedUrl)
            if (!binary && !sameSite(page.baseUri(), url)) return@forEach
            links += ScheduleDocumentLink(url, page.baseUri(), binary)
            // Preserve a notice even when another occurrence of its URL looks like an ordinary index.
            if (ScheduleCancellation.containsMatchIn(label)) pinned += url
            val visible = visibleCaption(anchor).ifBlank {
                if (caption.isBlank()) accessibleLabel else ""
            }
            if (!binary && (archive || preferredHtmlAnchor(anchor, url, visible))) preferredHtml += url
            if (binary && (archive || serviceSchedule.containsMatchIn(visible))) explicitDocuments += url
            if (today != null && (archive || serviceSchedule.containsMatchIn(visible))) {
                val captionRank = period(visible)?.rank(today) ?: publicationMonth(visible, today)
                val pathRank = publicationMonth(decoded(URI(url).rawPath.orEmpty()).replace('-', ' ').replace('_', ' '), today)
                val rank = when {
                    captionRank == 0 -> pathRank
                    pathRank == 0 || pathRank == captionRank || pathRank == 2 && captionRank == 3 -> captionRank
                    else -> 0
                }
                if (rank != 0) datedRanks[url] = maxOf(datedRanks[url] ?: Int.MIN_VALUE, rank)
            }
        }
        val directImageChoices = mutableMapOf<String, String>()
        content.select("img[src],img[data-src],img[data-original],img[data-img-zoom-url]").take(30).forEach { picture ->
            // Lazy-loaded previews may be transparent placeholders. OCR needs the published
            // original, but every candidate still goes through the same public-URL policy.
            val url = listOf("data-img-zoom-url", "data-original", "data-src", "src").firstNotNullOfOrNull { attribute ->
                ScheduleUrl.publicSource(picture.absUrl(attribute))?.takeIf {
                    extension.containsMatchIn(it) && !it.contains("/-/empty/", ignoreCase = true)
                }
            } ?: return@forEach
            val label = picture.attr("alt") + " " + picture.attr("title") + " " + decoded(url)
            if (decorativeImage.containsMatchIn(label + " " + picture.className()) ||
                picture.attr("role") == "presentation" || picture.attr("aria-hidden") == "true") return@forEach
            val small = listOf("width", "height").mapNotNull { picture.attr(it).toIntOrNull() }.any { it < 150 }
            // A separate news article does not become a schedule because its sibling is one.
            if (small || (!schedule.containsMatchIn(label) && (requireDocumentLabel || !inSchedule(picture)))) return@forEach
            // Only a clearly labelled, same-origin WordPress thumbnail may
            // change rendition here. A page heading alone is not permission.
            val chosen = directImageChoices.getOrPut(url) {
                if (!visibleElement(picture) || !serviceSchedule.matches(picture.attr("alt").trim()) ||
                    !ScheduleUrl.sameOrigin(page.baseUri(), url)) url
                else readingImageUrl(picture, url, links, sameFile = true)
            }
            links += ScheduleDocumentLink(chosen, page.baseUri(), true)
            if (serviceSchedule.containsMatchIn(label)) explicitDocuments += chosen
        }
        // Some calendars are server-rendered inside the parish's own frame. Keep the actual
        // published edge and scope: a foreign widget or an unrelated frame has no authority.
        val frameUrls = mutableSetOf<String>()
        val directUrls = links.mapTo(mutableSetOf()) { it.url }
        content.select("iframe[src],object[data],embed[src]").take(20).filter { visibleElement(it) && !it.hasAttr("srcdoc") }.forEach { frame ->
            val url = ScheduleUrl.publicSource(frame.absUrl(if (frame.tagName() == "object") "data" else "src")) ?: return@forEach
            if (!sameSite(page.baseUri(), url)) return@forEach
            val labels = listOf(frame.attr("title"), frame.attr("aria-label")).map(String::trim).filter(String::isNotEmpty).distinct()
            val label = labels.joinToString(" ")
            val pdf = URI(url).path.endsWith(".pdf", ignoreCase = true)
            if (pdf) {
                if (frame.hasAttr("type") && !frame.attr("type").equals("application/pdf", true)) return@forEach
                // A PDF may not repeat the building printed in the wrapper. Refuse a
                // qualified/foreign or conflicting label rather than stripping the qualifier.
                if (labels.isEmpty()) {
                    if (requireDocumentLabel || !inArchive(frame)) return@forEach
                } else if (labels.size != 1 || !(serviceSchedule.matches(label) ||
                    serviceSchedule.containsMatchIn(label) && period(label) != null)) return@forEach
                explicitDocuments += url
                if (today != null) period(label)?.let { datedRanks[url] = it.rank(today) }
            } else {
                if (frame.tagName() != "iframe" || !serviceSchedule.containsMatchIn(label)) return@forEach
                preferredHtml += url
            }
            if (ScheduleCancellation.containsMatchIn(label)) pinned += url
            if (url !in directUrls) frameUrls += url
            links += ScheduleDocumentLink(url, page.baseUri(), pdf)
        }

        val all = links.distinctBy { it.url }
        val slots = all.take(MAX_LINKS).toMutableList()
        fun rank(link: ScheduleDocumentLink) = (datedRanks[link.url] ?: 0) * 2 +
            if (link.url in preferredHtml || link.url in explicitDocuments) 1 else 0
        // Reserve original slots for notices and attachments; a late explicit notice or document
        // can replace a generic HTML index. Rank all eligible HTML before truncating to the slots.
        val overflow = all.drop(MAX_LINKS).filter { it.url in pinned || it.document && rank(it) > 0 }
            .sortedWith(compareByDescending<ScheduleDocumentLink> { it.url in pinned }.thenByDescending(::rank))
        val replaceable = slots.indices.reversed().filter { i ->
            !slots[i].document && slots[i].url !in pinned && rank(slots[i]) <= 0
        }.take(overflow.size).sorted()
        replaceable.zip(overflow).forEach { (index, link) -> slots[index] = link }
        val html = all.filter { !it.document && it.url !in pinned }.sortedByDescending(::rank).iterator()
        // Prefer a dated attachment or an explicitly labelled complete PDF. Preserve the order of undated multipart images.
        fun documentRank(link: ScheduleDocumentLink) = (datedRanks[link.url] ?: 0) * 2 +
            if (link.url in explicitDocuments && URI(link.url).path.endsWith(".pdf", ignoreCase = true)) 1 else 0
        val documents = (slots.filter { it.document } + all.filter { it.document && documentRank(it) > 0 })
            .distinctBy { it.url }.filter { it.url !in pinned }.sortedByDescending(::documentRank).iterator()
        val ranked = slots.map { when {
            it.url in pinned -> it
            it.document -> documents.next()
            else -> html.next()
        } }
        return Discovery(ranked, ranked.filter { !it.document && (it.url in pinned ||
            it.url in preferredHtml && (datedRanks[it.url] ?: 0) >= 0) }.mapTo(mutableSetOf()) { it.url }, frameUrls)
    }

    /** Pick one explicitly published width variant only for a new direct image.
     * The declared aspect is a selection estimate; the decoder still enforces real bounds. */
    internal fun readingImageUrl(picture: Element, base: String, alreadyAdmitted: List<ScheduleDocumentLink>,
        sameFile: Boolean = false): String {
        if (alreadyAdmitted.any { it.url == base } || picture.closest("a[href],picture") != null ||
            ScheduleUrl.publicSource(picture.absUrl("src")) != base ||
            listOf("data-img-zoom-url", "data-original", "data-src").any { picture.hasAttr(it) }) return base
        return runCatching {
            val width = picture.attr("width").toInt().also { require(it in 1..30_000) }
            val height = picture.attr("height").toInt().also { require(it in 1..30_000) }
            val declared = picture.attr("srcset")
            val lazy = picture.attr("data-srcset")
            require(declared.length <= 8_192 && lazy.length <= 8_192)
            require(declared.isBlank() || lazy.isBlank() || declared == lazy)
            val raw = declared.ifBlank { lazy }.also { require(it.length in 1..8_192) }
            val suffix = "-${width}x${height}"
            val stem = base.substringBeforeLast('.')
            val format = base.substringAfterLast('.')
            if (sameFile) require('?' !in base && stem.endsWith(suffix) &&
                stem.removeSuffix(suffix).substringAfterLast('/').isNotBlank())
            val entries = raw.split(',').also { require(it.size in 2..16) }.map { entry ->
                val parts = entry.trim().split(Regex("\\s+")).also { require(it.size == 2) }
                require(Regex("[1-9][0-9]{0,4}w").matches(parts[1]))
                val candidateWidth = parts[1].dropLast(1).toInt().also { require(it <= 30_000) }
                val resolved = URI(picture.baseUri()).resolve(parts[0])
                require(resolved.rawFragment == null)
                val url = requireNotNull(ScheduleUrl.publicSource(resolved.toString()))
                require(raster.containsMatchIn(url) && !url.contains("/-/empty/", ignoreCase = true) &&
                    ScheduleUrl.sameOrigin(base, url))
                if (sameFile) {
                    // Compare the published names only. Never synthesize a request URL.
                    require('?' !in url && url.substringAfterLast('.') == format)
                    val variant = url.substringBeforeLast('.')
                    val original = stem.removeSuffix(suffix)
                    val prefix = "$original-${candidateWidth}x"
                    require(variant == original || variant.startsWith(prefix) &&
                        variant.removePrefix(prefix).matches(Regex("[1-9][0-9]{0,4}")))
                }
                url to candidateWidth
            }
            require(entries.map { it.first }.distinct().size == entries.size &&
                entries.map { it.second }.distinct().size == entries.size)
            require(entries.singleOrNull { it.first == base }?.second == width)
            entries.filter { (_, w) ->
                val estimatedHeight = (w.toLong() * height + width - 1) / width
                w >= width && estimatedHeight in 1..30_000 &&
                    w.toLong() * estimatedHeight <= ScheduleDocumentExtractor.MAX_IMAGE_PIXELS
            }.maxByOrNull { it.second }?.first ?: base
        }.getOrDefault(base)
    }

    /** A frame is a separate document. A shared host and a generic schedule caption
     * cannot assign an embedded calendar for another building to the selected parish. */
    internal fun frameIdentifies(page: Document?, parish: Parish): Boolean {
        if (page == null) return false
        val body = page.selectFirst("main,[role=main]") ?: page.body()
        val venues = body.select("h1,h2,h3").filter { heading ->
            heading.closest("nav,aside,footer,$hidden") == null && !ScheduleHtmlDiscussion.contains(heading) &&
                (heading.parents() + heading).none { hiddenStyle.containsMatchIn(it.attr("style")) }
        }.map { it.text() }.filter(ScheduleVenue::isLabel)
        return venues.isNotEmpty() && venues.all { ScheduleVenue.matches(it, parish) }
    }

    /** Ranking only. A caption cannot set a service's year or timestamp. */
    private fun publicationMonth(caption: String, today: LocalDate): Int {
        val periods = monthYear.findAll(caption).map { match ->
            YearMonth.of(match.groupValues[2].toInt(), monthWords.indexOfFirst {
                match.groupValues[1].lowercase(Locale.ROOT).startsWith(it)
            } + 1)
        }.toSet()
        if (periods.size != 1) return 0
        val period = periods.single()
        return when {
            period == YearMonth.from(today) -> 2
            period == YearMonth.from(today.plusMonths(1)) -> 1
            period < YearMonth.from(today) -> -1
            else -> 0
        }
    }

    /** Only a proven metadata backlink is unnecessary after a dated publication.
     * Discovery, source safety and all ambiguous/content edges keep their old behaviour. */
    internal fun fromPublishedPage(page: Document, parsed: ScheduleParseResult,
        links: List<ScheduleDocumentLink>, viableEvents: List<InternetService>): List<ScheduleDocumentLink> {
        if (viableEvents.isEmpty() || viableEvents.any { it !in parsed.events } || parsed.disposition != ScheduleParseDisposition.PARSED || parsed.events.isEmpty() || parsed.yearInferred ||
            parsed.safetyConflict || parsed.unresolvedWithdrawal || parsed.withdrawsAll ||
            parsed.withdrawnDates.isNotEmpty() || parsed.withdrawnStarts.isNotEmpty()) return links
        val owner = page.select("article,.hentry").filterNot(ScheduleHtmlDiscussion::contains).singleOrNull() ?: return links
        val month = owner.select("h1,h2,h3,h4,h5,h6").filter { it.closest("article,.hentry") === owner &&
            it.closest("[hidden],[aria-hidden=true],nav,header,footer,aside,[role=navigation]") == null &&
            (it.parents() + it).none { node -> Regex("(?iu)(display\\s*:\\s*none|visibility\\s*:\\s*hidden)").containsMatchIn(node.attr("style")) }
        }.mapNotNull { ScheduleWeekdayTable.month(it.text()) }.singleOrNull() ?: return links
        if (viableEvents.any { runCatching { java.time.YearMonth.from(java.time.LocalDate.parse(it.date)) != month }.getOrDefault(true) }) return links
        val anchors = page.select("a[href]").filterNot(ScheduleHtmlDiscussion::contains)
        if (anchors.size > 500) return links
        val metadata = ".byline,.entry-meta,.post-meta,.postmeta,.post-categories,[itemprop=articleSection]"
        val navigation = "nav,header,footer,aside,[role=navigation],[role=menu],[role=menubar],.menu,.pager,.pagination,.sidebar,#sidebar"
        val neutral = Regex("(?iu)^(?:(?:рубрика|категория):?\\s*)?(?:расписание(?:\\s+(?:богослужений|служб))?|богослужения)$")
        val amendment = Regex("(?iu)(change|updat|revis|cancel|reschedul|(?<![a-z])new(?![a-z])|измен|обнов|уточн|дополн|актуал|(?<![а-яё])(?:новое|новый|новые|сегодня|завтра)(?![а-яё]))")
        val visible = page.clone().also {
            ScheduleHtmlDiscussion.removeFrom(it)
            it.select("script,style").remove()
        }.body().wholeText()
        val datedTarget = Regex("(?iu)([0-9]|январ|феврал|март|апрел|ма[йя]|июн|июл|август|сентябр|октябр|ноябр|декабр|januar|februar|march|mart|april|aprel|may|mai|maj|june|july|august|septemb|octob|novemb|decemb|yanvar|fevral|iyun|iyul|avgust|sentyabr|oktyabr|noyabr|dekabr)")
        fun neutralNavigation(anchor: Element): Boolean = anchor.closest("nav,[role=navigation]") != null &&
            anchor.closest("article,.hentry,.entry-content,[itemprop=articleBody]") == null
        fun neutralAnchor(anchor: Element): Boolean {
            val label = anchor.wholeText()
            if (label.length > 2_000 || ScheduleVenue.hasUnsafeSharedInput(label) ||
                !neutral.matches(label.replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim())) return false
            if (anchor.select("img,svg,picture,table").isNotEmpty() || anchor.attributes().asList().any { it.key.startsWith("on", true) }) return false
            for (attribute in listOf("title", "aria-label")) if (anchor.attr(attribute).isNotBlank() &&
                !neutral.matches(anchor.attr(attribute).trim())) return false
            val target = runCatching { URI(anchor.absUrl("href")) }.getOrNull() ?: return false
            if (datedTarget.containsMatchIn(decoded(target.rawPath.orEmpty() + " " + target.rawQuery.orEmpty()))) return false
            if (visible.length > 20_000 || ScheduleWeekdayTable.unsafe(visible) ||
                ScheduleCancellation.containsMatchIn(visible) || amendment.containsMatchIn(visible)) return false
            val context = anchor.closest(metadata) ?: anchor.closest(navigation) ?: return false
            val complete = owner.wholeText() + " " + context.wholeText() + " " + label + " " + decoded(anchor.attr("href"))
            return complete.length <= 8_000 && !ScheduleWeekdayTable.unsafe(complete) &&
                !ScheduleCancellation.containsMatchIn(complete) &&
                !amendment.containsMatchIn(complete)
        }
        fun taxonomy(anchor: Element): Boolean = anchor.closest("article,.hentry") === owner &&
            anchor.closest(".entry-content,[itemprop=articleBody]") == null && anchor.closest(metadata) != null &&
            anchor.attr("rel").split(Regex("\\s+")).filter(String::isNotBlank).map { it.lowercase(Locale.ROOT) }.toSet() == setOf("category", "tag")
        val occurrences = anchors.mapNotNull { anchor ->
            val published = ScheduleUrl.publicSource(anchor.absUrl("href")) ?: return@mapNotNull null
            secureHtmlLink(page.baseUri(), published) to anchor
        }.groupBy({ it.first }, { it.second })
        return links.filter { link ->
            if (link.document || link.linkedFrom != page.baseUri()) true
            else {
                val same = occurrences[link.url].orEmpty()
                // A body link, update, cancellation or unknown occurrence retains the GET.
                val allNeutral = same.isNotEmpty() && same.all(::neutralAnchor)
                val taxonomyBacklink = same.any(::taxonomy) && same.all { taxonomy(it) || neutralNavigation(it) }
                val generalNavigation = same.isNotEmpty() && same.all(::neutralNavigation)
                !(allNeutral && (taxonomyBacklink || generalNavigation))
            }
        }
    }

    private fun visibleElement(element: Element): Boolean = element.closest(hidden) == null &&
        (element.parents() + element).none { hiddenStyle.containsMatchIn(it.attr("style")) }

    private fun visibleCaption(anchor: Element): String {
        if (!visibleElement(anchor)) return ""
        val source = if (anchor.selectFirst("$hidden,[style]") == null) anchor else anchor.clone().apply {
            select("$hidden,[style]").filter { it.`is`(hidden) || hiddenStyle.containsMatchIn(it.attr("style")) }
                .forEach { it.remove() }
        }
        return source.text().replace('\u00a0', ' ')
    }

    private fun preferredHtmlAnchor(anchor: Element, url: String, visible: String): Boolean {
        if (anchor.closest("nav,header,footer,[role=navigation],[role=menu],[role=menubar],.menu,.pager,.pagination") != null)
            return false
        if (!serviceSchedule.containsMatchIn(visible) || pageControl.containsMatchIn(visible)) return false
        if (anchor.attr("rel").split(Regex("\\s+")).any { it.equals("next", true) || it.equals("prev", true) }) return false
        return url.substringAfter('?', "").substringBefore('#').split('&').none { part ->
            val key = decoded(part.substringBefore('='))
            key.equals("page", true) || key.equals("paged", true)
        }
    }

    private fun secureHtmlLink(pageUrl: String, publishedUrl: String): String {
        val page = ScheduleUrl.publicSource(pageUrl) ?: return publishedUrl
        if (!page.startsWith("https://") || !publishedUrl.startsWith("http://")) return publishedUrl
        // Old same-host anchors may still say HTTP on a working HTTPS page. Request only
        // the HTTPS equivalent; neither foreign HTML nor cleartext fallback is authorized.
        val upgraded = ScheduleUrl.normalized(publishedUrl) ?: return publishedUrl
        return upgraded.takeIf { ScheduleUrl.sameOrigin(page, it) } ?: publishedUrl
    }
    private fun decoded(value: String) = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    internal fun sameSite(first: String, second: String) = ScheduleUrl.sameOrigin(first, second) || ScheduleUrl.permittedRedirect(first, second)
}


/** A one-attempt discovery hint, never a venue, year, cancellation or parser permission. */
internal class ScheduleNavigationIntent private constructor(
    private val attempt: Any,
    private val fingerprint: String,
    private val root: String,
    private val parent: ScheduleResponse,
    private val parentSha: String,
    // Discovery uses this original admitted cue edge; the FIFO request keeps its own provenance.
    private val cueLink: ScheduleDocumentLink,
) {
    private var consumed = false

    /** The old ordered result is always the exact prefix; failed use grants no extra link. */
    fun discover(parish: Parish, root: String, attempt: Any, link: ScheduleDocumentLink,
        response: ScheduleResponse, parsed: ScheduleParseResult,
        admitted: List<ScheduleDocumentLink>, today: LocalDate? = null): List<ScheduleDocumentLink> {
        if (consumed || this.attempt !== attempt || this.root != root ||
            fingerprint != ScheduleEntityIdentity.fingerprint(parish) || link.document ||
            link.url != cueLink.url || cueLink.document || cueLink.linkedFrom != parent.url ||
            ScheduleSourceCandidate.sha(parent.bytes) != parentSha) return admitted
        consumed = true
        return runCatching {
            require(!safety(parsed) && exactTarget(cueLink.url, response.url))
            val page = originalPage(response) ?: return admitted
            require(admitted == ScheduleDocumentLinks.discover(page, today).links)
            val area = ownArea(page) ?: return admitted
            // A nonblank title/og:title is harmless metadata, never inherited service context.
            require(page.select("h1,h2,h3,[role=heading],.t-title").none {
                visible(it, area) && it.text().isNotBlank()
            })
            val extras = mutableListOf<ScheduleDocumentLink>()
            page.select("a[href]").take(500).filter { inArea(it, area) && wholeVisible(it, area) }.forEach { anchor ->
                val url = ScheduleUrl.publicSource(anchor.absUrl("href")) ?: return@forEach
                val pictureLabel = anchor.attr("title") + " " + anchor.text() + " " + decoded(url) + " " +
                    anchor.select("img").joinToString(" ") { it.attr("alt") + " " + it.attr("title") }
                if (extension.containsMatchIn(url) && !url.contains("/-/empty/", ignoreCase = true) &&
                    !decorative.containsMatchIn(pictureLabel + " " + anchor.className()) &&
                    !anchor.attr("role").equals("presentation", true) && anchor.select("img").all { picture ->
                        imageUrl(picture)?.let { usableImage(picture, it, area) } == true
                    }) extras += ScheduleDocumentLink(url, response.url, true)
            }
            val directImageChoices = mutableMapOf<String, String>()
            page.select("img[src],img[data-src],img[data-original],img[data-img-zoom-url]").take(30)
                .filter { inArea(it, area) && visible(it, area) }.forEach { picture ->
                    val base = imageUrl(picture) ?: return@forEach
                    if (!usableImage(picture, base, area)) return@forEach
                    val url = directImageChoices[base] ?: ScheduleDocumentLinks.readingImageUrl(picture, base, admitted + extras)
                        .takeIf { usableImage(picture, it, area) } ?: base
                    if (usableImage(picture, url, area)) {
                        directImageChoices.putIfAbsent(base, url)
                        extras += ScheduleDocumentLink(url, response.url, true)
                    }
                }
            (admitted + extras).distinctBy { it.url }.take(12)
        }.getOrDefault(admitted)
    }

    companion object {
        private val extension = Regex("(?i)\\.(pdf|jpe?g|png|webp)(?:\\?|$)")
        private val decorative = Regex("(?iu)(?:^|[\\s/_.-])(logo|логотип|icon|иконка|tildacopy|t-tildalabel)(?=$|[\\s/_.-])")
        private const val excluded = "nav,header,footer,aside,[role=navigation],[role=complementary],[role=menu]," +
            "[role=menubar],.menu,.pager,.pagination,.modal,dialog,[role=dialog],#sidebar,.sidebar," +
            "#header,#footer,.header-links,#t-header,#t-footer,.t-tildalabel," +
            "#comments,.comments,.comment-list,.commentlist,.comment,.comment-content,#respond,.comment-respond,.discussion,blockquote,q"
        private val labels = setOf("расписание", "расписание богослужений", "расписание служб")
        private val hiddenStyle = Regex("(?iu)(?:display\\s*:\\s*none|visibility\\s*:\\s*hidden)")

        /** Only the original response and the unchanged admitted list may issue this hint. */
        fun issue(parish: Parish, root: String, attempt: Any, response: ScheduleResponse,
            parsed: ScheduleParseResult, admitted: List<ScheduleDocumentLink>, today: LocalDate? = null): Map<String, ScheduleNavigationIntent> = runCatching<Map<String, ScheduleNavigationIntent>> {
            require(!safety(parsed) && ScheduleUrl.publicSource(root) == root &&
                ScheduleDocumentLinks.sameSite(root, response.url))
            val page = originalPage(response) ?: return emptyMap()
            require(admitted == ScheduleDocumentLinks.discover(page, today).links)
            val area = ownArea(page) ?: return emptyMap()
            val htmlTargets = admitted.filter { !it.document && it.linkedFrom == response.url }.map { it.url }.toSet()
            val sha = ScheduleSourceCandidate.sha(response.bytes)
            val result = linkedMapOf<String, ScheduleNavigationIntent>()
            page.select("a[href]").take(500).filter { inArea(it, area) && wholeVisible(it, area) }.forEach { anchor ->
                if (literal(anchor.text()) !in labels) return@forEach
                val href = anchor.attr("href").trim()
                if (href.isEmpty() || href.startsWith('#')) return@forEach
                val published = ScheduleUrl.publicSource(anchor.absUrl("href")) ?: return@forEach
                if (extension.containsMatchIn(published)) return@forEach
                // Exactly the same upgrade as the old HTML discovery, never an extra alias.
                val emitted = if (response.url.startsWith("https://") && published.startsWith("http://"))
                    ScheduleUrl.normalized(published)?.takeIf { ScheduleUrl.sameOrigin(response.url, it) } ?: published
                else published
                if (emitted !in htmlTargets || emitted == response.url || !ScheduleUrl.sameOrigin(response.url, emitted)) return@forEach
                if (anchor.attr("rel").split(Regex("\\s+")).any { it.equals("next", true) || it.equals("prev", true) }) return@forEach
                val query = URI(emitted).rawQuery.orEmpty().split('&').map { decoded(it.substringBefore('=')).lowercase(Locale.ROOT) }
                if (query.any { it in setOf("page", "paged", "share") }) return@forEach
                val cueLink = admitted.first { it.url == emitted && !it.document && it.linkedFrom == response.url }
                result.putIfAbsent(emitted, ScheduleNavigationIntent(attempt, ScheduleEntityIdentity.fingerprint(parish),
                    root, response, sha, cueLink))
            }
            result
        }.getOrDefault(emptyMap())

        // The anchor path must judge exactly the image URL the direct-image path would use.
        // A decorative unused src cannot override a valid published lazy original.
        private fun imageUrl(picture: Element): String? =
            listOf("data-img-zoom-url", "data-original", "data-src", "src").firstNotNullOfOrNull { attribute ->
                ScheduleUrl.publicSource(picture.absUrl(attribute))?.takeIf {
                    extension.containsMatchIn(it) && !it.contains("/-/empty/", ignoreCase = true)
                }
            }

        private fun usableImage(picture: Element, url: String, area: Element): Boolean {
            val label = picture.attr("alt") + " " + picture.attr("title") + " " + decoded(url)
            val small = listOf("width", "height").mapNotNull { picture.attr(it).toIntOrNull() }.any { it < 150 }
            return visible(picture, area) && !small && !decorative.containsMatchIn(label + " " + picture.className()) &&
                !picture.attr("role").equals("presentation", true) && !picture.attr("aria-hidden").equals("true", true)
        }

        private fun originalPage(response: ScheduleResponse): Document? {
            if (ScheduleUrl.publicSource(response.url) != response.url) return null
            val page = response.html() ?: return null
            if (page.select("script[type=text/plain]").isNotEmpty() || MyPrihodScheduleHtml.appliesTo(page)) return null
            return page
        }
        private fun ownArea(page: Document): Element? {
            val mains = page.select("main,[role=main]")
            val area = if (mains.isNotEmpty()) mains.singleOrNull() else page.select("article").singleOrNull()
            return area?.takeIf { visible(it, it) && it.select("article").size <= 1 }
        }
        private fun inArea(element: Element, area: Element): Boolean = element === area || area in element.parents()
        private fun hidden(element: Element, layoutMain: Element?): Boolean = element.hasAttr("hidden") ||
            element.attr("aria-hidden").equals("true", true) || hiddenStyle.containsMatchIn(element.attr("style")) ||
            element.classNames().any { it.startsWith("sidebar-") || it.startsWith("sidebar_") } &&
                !(layoutMain != null && (element === layoutMain || layoutMain.parents().any { it === element }))
        private fun visible(element: Element, area: Element): Boolean {
            // A unique semantic main scopes layout modifiers; actual sidebar descendants
            // and explicit hidden/sidebar semantics retain every existing veto.
            val layoutMain = area.takeIf { inArea(element, it) &&
                (it.tagName() == "main" || it.attr("role").equals("main", true)) }
            return element.closest(excluded) == null && !ScheduleHtmlDiscussion.contains(element) &&
                !hidden(element, layoutMain) && element.parents().none { hidden(it, layoutMain) }
        }
        private fun wholeVisible(element: Element, area: Element): Boolean = visible(element, area) &&
            element.getAllElements().all { visible(it, area) }
        private fun literal(text: String) = text.map { if (it == '\u00a0' || it.isWhitespace()) ' ' else it }
            .joinToString("").replace(Regex(" +"), " ").trim().lowercase(Locale.ROOT)
        private fun decoded(value: String) = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
        private fun safety(result: ScheduleParseResult) = result.safetyConflict || result.unresolvedWithdrawal || result.withdrawsAll ||
            result.withdrawnDates.isNotEmpty() || result.withdrawnStarts.isNotEmpty()
        private fun exactTarget(requested: String, received: String): Boolean = runCatching {
            require(ScheduleUrl.publicSource(requested) == requested && ScheduleUrl.publicSource(received) == received)
            if (requested == received) return true
            val before = URI(requested); val after = URI(received)
            ScheduleUrl.sameOrigin(requested, received) && before.rawQuery == after.rawQuery &&
                before.rawPath.isNotEmpty() && before.rawPath != "/" && !before.rawPath.endsWith('/') &&
                after.rawPath == before.rawPath + "/"
        }.getOrDefault(false)
    }
}
