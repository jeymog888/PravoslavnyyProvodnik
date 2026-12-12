package ru.liturgyguide.service.schedule

import org.jsoup.nodes.Document
import ru.liturgyguide.model.Parish
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Reads positive, undated statements on a page identifying the selected building. */
internal object RegularScheduleExtractor {
    private const val headings = "h1,h2,h3,h4,h5,h6"
    private const val blocks = "p,li,dd,dt,tr,div,section,article"
    private val group = Regex("(?iu)\\b(?:монастыр[ьяея]|обител[ьи]|лавр[аые]|скит[ае]?|храмы прихода|приписн[а-яё]* храм[а-яё]*|верхн[а-яё]* храм[а-яё]*|нижн[а-яё]* храм[а-яё]*)\\b")
    private val dedicated = Regex("(?iu)\\b(?:расписание богослужений|расписание служб|порядок богослужений)\\b")
    private val dated = Regex("(?iu)\\b(?:19\\d{2}|20\\d{2}|\\d{1,2}[./]\\d{1,2}[./]\\d{2,4}|январ[ьяе]|феврал[ьяе]|март[ае]?|апрел[ьяе]|ма[йея]|июн[ьяе]|июл[ьяе]|август[ае]?|сентябр[ьяе]|октябр[ьяе]|ноябр[ьяе]|декабр[ьяе])\\b")
    private val datedPath = Regex("(?iu)(?:^|[-_/])(?:archives?|archiv|arhiv|arkhiv|архив|(?:19|20)\\d{2})(?:[-_/.]|$)")
    private val datedQuery = Regex("(?iu)(?:^|&)(?:date|day|year|month|week|archive|m)=[^&]+")
    private val exception = Regex("(?iu)\\b(?:кроме|исключая|за исключением|только|вместо|по договор[её]нности|временно|по предварительной|изменени[яеи]|измен[её]н[а-яё]*|приостанов[а-яё]*|закры[твы][а-яё]*|не бывает|не будет|не служ[а-яё]*|не провод[а-яё]*|не соверша[а-яё]*|нет богослужений|служб нет|богослужений нет|летом|зимой|на время|в период|во время поста|в пост|постом|через неделю|не кажд[а-яё]*|по ч[её]тным|по неч[её]тным)\\b")
    private val venueLocation = Regex("(?iu)\\b(?:в|во)\\s+(?:[а-яё-]+\\s+){0,3}(?:храме|соборе|церкви|приделе|часовне)\\b")
    private val worship = Regex("(?iu)(богослуж|служб|литурги|молеб|исповед|всенощ|вечерн)")
    private val hiddenStyle = Regex("(?iu)display\\s*:\\s*none|visibility\\s*:\\s*hidden|line-through")

    // A parish profile can put a century of building history directly after its schedule field.
    private val otherProfileField = Regex("(?iu)^(?:краткая историческая справка|статус собора|настоятель|престольные праздники|язык богослужений)\\s*:")
    private val limitedPeriod = Regex("(?iu)\\b(?:с|до|после)\\s+\\d{1,2}\\s*(?:[./]|январ|феврал|март|апрел|мая|июн|июл|август|сентябр|октябр|ноябр|декабр)|\\b(?:на этой неделе|(?:летнее|зимнее) расписание|в летн[а-яё]* время|в зимн[а-яё]* время|на следующей неделе|в (?:дни |течение )?(?:[а-яё]+ )?пост[а]?|[а-яё]+ воскресень[а-яё]* месяца)\\b")
    private val inactive = Regex("(?iu)\\b(?:недействующ[а-яё]*|не действу[а-яё]*|законсервирован[а-яё]*)\\b")
    private val explicitCity = Regex("(?iu)(?:^|[,;\\s])(?:г\\.|город(?:а|е)?)\\s*([а-яё-]+(?: [а-яё-]+){0,3})$")

    fun extract(html: Document, parish: Parish, website: String, sourceUrl: String, now: Instant): RegularScheduleSnapshot? {
        val root = ScheduleUrl.publicSource(website) ?: return null
        val url = ScheduleUrl.publicSource(sourceUrl) ?: return null
        val source = URI(url)
        if (!ScheduleDocumentLinks.sameSite(root, url) || datedPath.containsMatchIn(source.path) ||
            datedQuery.containsMatchIn(source.query.orEmpty()) ||
            runCatching { ZoneId.of(parish.timezone) }.isFailure) return null
        if (html.getAllElements().size > 6000) return null
        val copy = html.clone()
        ScheduleHtmlDiscussion.removeFrom(copy)
        copy.select("script,style,noscript,template,nav,[role=navigation],footer,aside,.sidebar,[hidden],[aria-hidden=true]").remove()
        // A struck clock or an exception can apply to another intact-looking row.
        if (copy.select("s,strike,del,[style]").any { it.tagName() in setOf("s", "strike", "del") ||
                "line-through" in it.attr("style").lowercase(Locale.ROOT) }) return null
        copy.select("[style]").filter { hiddenStyle.containsMatchIn(it.attr("style")) }.forEach { it.remove() }

        val body = copy.selectFirst("main,[role=main]") ?: copy.body()
        val labels = copy.select(headings).map { RegularScheduleText.normalized(it.text()) }
        val head = RegularScheduleText.normalized(copy.title())
        if (!AllSaintsDedication.allowsTitle(parish.name, head, parish.city)) return null
        if ((labels + head).any { (dedicated.containsMatchIn(it) && dated.containsMatchIn(it)) ||
                group.containsMatchIn(it) || it.contains("архив", ignoreCase = true) }) return null
        if ((labels + head.split('|')).any { label ->
                dedicated.containsMatchIn(label) && ScheduleVenue.inlineLabel(label)?.let {
                    !ScheduleVenue.matches(it, parish)
                } == true
            }) return null
        val buildingLabels = (labels + head.split('|')).map { it.trim() }
            .filter { ScheduleVenue.isLabel(it) && !dedicated.containsMatchIn(it) }
        if (buildingLabels.isEmpty() || buildingLabels.any { label ->
                val city = explicitCity.find(label)?.groupValues?.get(1)
                val differentCity = city != null && parish.city.isNotBlank() &&
                    ScheduleEntityIdentity.normalize(city) != ScheduleEntityIdentity.normalize(parish.city)
                differentCity || !ScheduleVenue.matches(label, parish)
            }) return null

        val candidates = body.select(blocks).toSet()
        val containers = candidates.mapNotNullTo(mutableSetOf()) { element ->
            generateSequence(element.parent()) { it.parent() }.firstOrNull { it in candidates }
        }
        val potential = candidates - containers
        val text = RegularScheduleText.normalized(body.text())
        if (text.length > 100_000 || inactive.containsMatchIn(text) || ScheduleCancellation.containsMatchIn(text)) return null
        // A short profile must pass the same visibility, conflict and opening-hour
        // checks as the visit card before dropping the surrounding text. Run once.
        val profileFacts by lazy(LazyThreadSafetyMode.NONE) { ParishVisitFacts.extract(html) }
        val statements = potential.mapNotNull { element ->
            val line = RegularScheduleText.normalized(element.text())
            if (otherProfileField.containsMatchIn(line)) { element.remove(); null }
            else {
                val profile = BriefParishOrder.read(line)
                if (profile == null) {
                    // A stored excerpt can be replayed as a rule. On a fresh page
                    // the same words require the complete, verified profile above.
                    if (BriefParishOrder.rules(line) != null) return null
                    line
                } else {
                    if (group.containsMatchIn(text) || profileFacts.hours != profile.doors ||
                        profileFacts.usual != profile.usual) return null
                    profile.clause
                }
            }
        }
        // Check the whole visible context too. A condition in the parent of a nested list
        // (e.g. "кроме праздников" in an inline span) is not one of its leaf statements.
        val context = RegularScheduleText.normalized(body.text())
        if (exception.containsMatchIn(context) || limitedPeriod.containsMatchIn(context)) return null
        if (statements.any { it.length <= 120 && ScheduleVenue.isLabel(it) && !dedicated.containsMatchIn(it) && !ScheduleVenue.matches(it, parish) ||
                group.containsMatchIn(it) && (worship.containsMatchIn(it) || RegularScheduleText.hasCycle(it)) ||
                venueLocation.containsMatchIn(it) && worship.containsMatchIn(it) }) return null
        if (labels.any { exception.containsMatchIn(it) || dated.containsMatchIn(it) || limitedPeriod.containsMatchIn(it) }) return null

        val excerpts = mutableListOf<String>()
        for ((index, line) in statements.withIndex()) {
            if (!RegularScheduleText.hasCycle(line)) continue
            if (RegularScheduleText.parse(line).isNotEmpty()) {
                // A limitation in a preceding heading or adjacent paragraph must stay attached.
                val previous = statements.getOrNull(index - 1).orEmpty()
                if (previous.length <= 180 && dated.containsMatchIn(previous) && worship.containsMatchIn(previous)) return null
                excerpts += line
            } else if (worship.containsMatchIn(line) || ScheduleClocks.pattern.containsMatchIn(line)) {
                // A second version or qualifier cannot silently be treated as compatible.
                return null
            }
        }
        // The adjacent list or consecutive clock paragraphs belong to this explicit
        // heading. Never skip a paragraph or cross a new heading to find a clock.
        for (heading in body.select("$headings,p")) {
            val day = RegularScheduleText.normalized(heading.text())
            if (!RegularScheduleText.isCycleHeading(day)) continue
            val list = heading.nextElementSibling() ?: continue
            val entries = when (list.tagName()) {
                "ul", "ol" -> {
                    if (list.children().any { it.tagName() != "li" }) continue
                    list.text()
                }
                "p" -> generateSequence(list) { it.nextElementSibling() }
                    .takeWhile { it.tagName() == "p" && !RegularScheduleText.hasCycle(it.text()) }
                    .joinToString(" ") { it.text() }
                else -> continue
            }
            if (entries.isBlank()) continue
            val excerpt = RegularScheduleText.normalized("$day $entries")
            if (RegularScheduleText.parse(excerpt).isEmpty()) return null
            excerpts += excerpt
        }
        val unique = excerpts.distinct()
        if (unique.size !in 1..RegularScheduleSnapshot.MAX_EXCERPTS || RegularScheduleText.rules(unique).isEmpty()) return null
        return RegularScheduleSnapshot(ScheduleEntityIdentity.fingerprint(parish), parish.timezone, root, url, now.toString(), unique)
    }

}
