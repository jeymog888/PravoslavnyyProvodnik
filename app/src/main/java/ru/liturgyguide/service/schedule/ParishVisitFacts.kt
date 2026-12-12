package ru.liturgyguide.service.schedule

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** Short, visible statements from one already verified parish page. Never infer a
 * service time from an opening time or a phone number from an unlabelled link. */
internal data class ParishVisitFacts(
    val hours: String? = null,
    val entrance: String? = null,
    val access: String? = null,
    val schedulePhone: String? = null,
    val usual: String? = null
) {
    companion object {
        fun extract(document: Document): ParishVisitFacts {
            return combined(listOf(document))
        }

        // A closure or exception on a second visitor page also limits what the home page can claim.
        fun combined(documents: List<Document>): ParishVisitFacts {
            val page = VisitPage()
            return if (documents.all { page.read(it) }) page.facts() else ParishVisitFacts()
        }

        // The schedule link alone does not establish ownership. Use the same visibility
        // and traversal limits, and withhold the usual times if a notice could be missed.
        fun hasScheduleChange(document: Document): Boolean {
            val page = VisitPage(noticesOnly = true)
            return !page.read(document) || page.hasScheduleChange()
        }
    }
}

private val ignoredTags = setOf("head", "script", "style", "noscript", "iframe", "template", "svg", "object",
    "canvas", "form", "nav", "aside", "footer", "dialog", "blockquote", "del", "s", "strike", "textarea")
private val ignoredRoles = setOf("navigation", "complementary", "contentinfo", "dialog", "comment")
private val ignoredBox = Regex("(?i)(?:^|[ _-])(?:comments?|commentlist|respond|widget|sidebar|modal|advert|disqus)(?:$|[ _-])")
// An unknown wrapper cannot claim the semantics of Drupal's exact field-label-hidden token.
private val ambiguousField = Regex("""(?i)(?:^|\s)\S+-field--?label-hidden(?=\s|$)""")
private val spaces = Regex("[\\s\\p{Z}]+")

/** Explicit markers only. No scripts, external stylesheets or rendering required. */
internal object ParishVisibility {
    // A whole token matters. overflow-hidden only clips overflow and Drupal's
    // field-label-hidden suppresses a label, not the contents of the field.
    private val hiddenBox = Regex("""(?i)(?:^|\s)(?:hidden|d-none|sr-only|visually-hidden|element-hidden|element-invisible|screen-reader-text|screen-reader-only)(?=\s|$)""")
    private val hiddenStyle = Regex("""(?i)display\s*:\s*none|visibility\s*:\s*(?:hidden|collapse)|""" +
        """(?:^|;)\s*opacity\s*:\s*[+-]?(?:0+(?:\.0*)?|\.0+)%?\s*(?:[;!]|$)""")

    fun hidden(node: Element): Boolean {
        if (node.hasAttr("hidden") || node.hasAttr("inert") ||
            node.attr("aria-hidden").trim().equals("true", true) ||
            hiddenStyle.containsMatchIn(node.attr("style")) || hiddenBox.containsMatchIn(node.id())) return true
        return hiddenBox.containsMatchIn(node.attr("class"))
    }

    // Clean before reading text(): excluded descendants can supply all or part of a name or time.
    fun removeFrom(document: Document) {
        document.select("[hidden],[inert],[aria-hidden],[class],[id],[style]").filter(::hidden).forEach { it.remove() }
    }
}

private val venue = Regex("(?iu)\\b(?:верхн|нижн|приписн|крестильн|больничн|соседн|друг|втор)[а-яё]* (?:храм|собор|церк|часовн)")
private val otherBuilding = Regex("(?iu)\\b(?:храмы прихода|приписные церкви|храмы и часовни|молельная комната|в разных храмах)\\b")
private val buildingName = Regex("(?iu)^(?:храм|собор|церковь|часовня) (?!открыт|работает|расположен|находится)")
private val exception = Regex("(?iu)\\b(?:кроме|исключая|исключением|временно|перерыв|выходн|будн|праздни|летом|зимой|летн|зимн|в пост|в период|сегодня|завтра|по договор[её]нности)")
private val weekday = Regex("(?iu)\\b(?:понедельн|вторник|сред[ауые]|четверг|пятниц|суббот|воскресен|воскресн[а-яё]* дни|(?:пн|вт|ср|чт|пт|сб|вс)\\b)")
private val closure = Regex("(?iu)\\b(?:закрыт|перекрыт|недоступ|не работает|ремонт|перенес[её]н)")
private val cancelledService = Regex("(?iu)^\\*? ?(?:(?:на время|во время|в период) (?:великого )?поста,? )?" +
    "(?:исповедь|литургия|вечерня|утреня|служба) " +
    "(?:по будням |по выходным )?(?:может )?отмен(?:яться|яется|ена)\\b")
private val visitTerms = Regex("(?iu)\\b(?:храм|собор|церк|вход|доступ|посещ|откр|закр|работ|режим|график|перерыв|с \\d|до \\d)" +
    "|\\d ?[–—-] ?\\d|[;!?]|\\. ")
private val historyOfFloors = Regex("(?iu)^краткая историческая справка:.*нижний храм.*верхний храм")
private val serviceInHistory = Regex("(?iu)литурги|служб|служен|исповед|[0-9]{1,2}[:.][0-9]{2}|отмен|\\bвременно|по будням|по выходным|переход|час[аы]? работы")
private val conflictingTime = Regex("(?iu)литурги[а-яё]*.{0,50}[0-9]|[0-9].{0,30}литурги|отмен|исключен|изменени[яе] в расписании")
private val serviceSubject = Regex("(?iu)\\b(?:служб|богослуж|литурги|молеб|панихид|акафист|вечерн[яию]|утрен[яию]|всенощ|исповед|лити[яюи]|крестн[а-яё]* ход)")
private val noChange = Regex("(?iu)\\b(?:не(?: будет| будут)? |без )(?:отмен|перенес|перенос)[а-яё]*\\b")
private val qualifiedHours = Regex("(?iu)^(?:(?:режим|часы|время) работы (?:храма|собора|церкви)|(?:храм|собор|церковь) (?:открыт|работает))")
private const val clock = "([0-9]{1,2})(?:[:.]([0-9]{2}))?"
private val hoursPattern = Regex("(?iu)(?:храм открыт|собор открыт|церковь открыта|(?:режим|часы|время) работы храма:) " +
    "(?:(?:ежедневно|каждый день) )?[сc] $clock до $clock(?: часов| ч)?")
private val entranceStart = Regex("(?iu)(?:^|[.!?] )((?:главный )?вход в (?:храм|собор|церковь) )")
private val direction = Regex("(?iu)(?:(?:открыт|находится|расположен|[—–-]) )?(?:напротив|со стороны|через|с улицы|с ул\\.) ")
private val safePlace = Regex("[а-яА-ЯёЁ.«» ,0-9–—-]+")
private val unsafePlace = Regex("(?iu)\\d{4}|\\b(?:тел|звон|обратит|позвон|пишите|код|паспорт|только|личн|если|кроме)|[.!?] [А-ЯЁ]")
private val accessStatement = Regex("(?iu)(?:ко входу в храм вед[её]т пандус(?:, а также лестница, оборудованная перилами)?|" +
    "вход в храм оборудован пандусом(?: наружного входа)?|перед входом(?: в храм)? установлена кнопка вызова персонала)")
private val confirmation = listOf(
    "в расписании возможны изменения уточнить можно по телефону",
    "телефон для уточнения расписания", "телефон храма для уточнения расписания",
    "уточнить расписание можно по телефону", "расписание можно уточнить по телефону",
    "расписание уточняйте по телефону", "уточняйте расписание по телефону"
)
private val punctuation = Regex("[ :.,—–-]+")
private val phoneCharacters = Regex("(?:\\+7|8)[0-9 ()-]{10,22}")

private fun russianPhone(value: String): String? {
    if (!phoneCharacters.matches(value)) return null
    val digits = value.filter(Char::isDigit)
    if (digits.length != 11 || digits[1] !in "3489") return null
    return "+7" + digits.drop(1)
}

private class VisitPage(private val noticesOnly: Boolean = false) {
    private val lines = mutableListOf<String>()
    private val names = mutableSetOf<String>()
    private val phones = mutableSetOf<String>()
    private val row = StringBuilder()
    private var phoneLink: String? = null
    private var badPhone = false
    private var nodes = 0
    private var characters = 0

    // Keep inline emphasis and links together. Never join separate blocks or consult
    // invisible href text for a number. Bound traversal before doing any text matching.
    fun read(node: Node, depth: Int = 0, inHistory: Boolean = false, inScheduleRow: Boolean = false): Boolean {
        if (++nodes > 12000 || depth > 48 || lines.size > 2000) return false
        if (node is TextNode) {
            val text = node.wholeText
            characters += text.length
            if (characters > 120000) return false
            row.append(text)
        } else if (node is Element) {
            val tag = node.normalName()
            val id = node.attr("id")
            val classes = node.attr("class")
            val style = node.attr("style")
            if (id.length > 1024 || classes.length > 1024 || style.length > 4096) return false
            if (tag in ignoredTags || node.attr("role").lowercase() in ignoredRoles ||
                ignoredBox.containsMatchIn("$id $classes".replace(spaces, " ")) || ambiguousField.containsMatchIn(classes) ||
                ParishVisibility.hidden(node) || style.contains("line-through", ignoreCase = true)) return true
            val historyField = inHistory || (tag == "li" && node.childrenSize() == 2 &&
                node.child(0).normalName() == "span" && node.child(0).text() == "Краткая историческая справка:" &&
                node.child(1).normalName() == "span")
            if ((inHistory || noticesOnly) && tag == "br") {
                row.append(' ')
                return true
            }
            val boundary = node.tag().isBlock || tag == "br" || tag == "td" || tag == "th" || tag == "tr"
            // Only when looking for vetoes keep one table row together, regardless of
            // cell order. Facts never cross a cell and notices never cross a row.
            if (boundary) {
                if (inScheduleRow) row.append(' ') else finishLine()
            }
            if (!noticesOnly && tag == "a") {
                val href = node.attr("href").trim()
                if (href.startsWith("tel:", true)) phoneLink = if (phoneLink != null) "" else russianPhone(href.drop(4)) ?: ""
            }
            val joinCells = inScheduleRow || noticesOnly && tag == "tr"
            for (i in 0 until node.childNodeSize()) {
                if (!read(node.childNode(i), depth + 1, historyField, joinCells)) return false
            }
            if (boundary) {
                if (inScheduleRow) row.append(' ') else finishLine()
            }
        }
        return true
    }

    private fun finishLine() {
        val line = row.toString().replace(spaces, " ").trim().trimEnd('.')
        row.clear()
        if (line.isNotEmpty()) {
            lines += line
            if (noticesOnly) return
            if (line.length <= 110 && buildingName.containsMatchIn(line)) names += line.lowercase()
            if (line.length <= 240) collectPhone(line)
        }
        phoneLink = null
    }

    private fun collectPhone(line: String) {
        val start = line.indexOfFirst { it.isDigit() || it == '+' }
        if (start < 1) return
        val label = line.substring(0, start).lowercase().replace(punctuation, " ").trim()
            .replace("расписание богослужений", "расписание").replace("расписания богослужений", "расписания")
            .replace("расписание служб", "расписание").replace("расписания служб", "расписания")
            .removeSuffix(" храма")
        if (label !in confirmation) return
        val phone = russianPhone(line.substring(start))
        if (phone == null || phoneLink != null && phoneLink != phone) badPhone = true else phones += phone
    }

    fun hasScheduleChange(): Boolean {
        finishLine()
        // Do not join the page title to an unrelated cancellation (e.g. Sunday school).
        return lines.any { line ->
            serviceSubject.containsMatchIn(line) && ScheduleWeekdayTable.cancellation(line.replace(noChange, " "))
        }
    }

    fun facts(): ParishVisitFacts {
        finishLine()
        if (names.size > 1 || lines.any(otherBuilding::containsMatchIn)) return ParishVisitFacts()
        val venues = lines.filter(venue::containsMatchIn)
        // A historical description of two floors is never evidence for one of them.
        // Keep only an explicitly labelled parish-wide note, with no projected event,
        // phone, directions or building-specific opening hours.
        val history = venues.singleOrNull()?.takeIf {
            it.length <= 6_000 && historyOfFloors.containsMatchIn(it) && !serviceInHistory.containsMatchIn(it)
        }
        if (venues.isNotEmpty() && history == null) return ParishVisitFacts()
        val phone = phones.singleOrNull()?.takeUnless { badPhone }
        if (lines.any(closure::containsMatchIn)) return ParishVisitFacts(schedulePhone = phone.takeIf { history == null })
        // An annual dedication label is not an exception to opening hours. Do not ignore
        // text after the label, or any separate restriction on this or another page.
        val profile = lines.singleOrNull { it.startsWith("Расписание богослужений (общее кратко)", true) }
        val brief = profile?.let(BriefParishOrder::read)
        val limits = if (brief == null) lines else lines.filterNot { it == profile || it == history }
            .map { it.removePrefix("Престольные праздники:") }
        val restricted = limits.any(::mayLimitOpening) || (brief != null && limits.any {
            ScheduleCancellation.containsMatchIn(it) || conflictingTime.containsMatchIn(it)
        })
        val hours = if (restricted) null else
            (lines.filter(qualifiedHours::containsMatchIn) + listOfNotNull(brief?.doors))
                .distinct().singleOrNull()?.let(::hours)
        if (history != null) {
            if (hours == null || brief == null) return ParishVisitFacts()
            return ParishVisitFacts(usual = "${brief.usual}. В объявлении прихода сказано «${brief.doors}». " +
                "Уточните, где будет служба, в верхнем или нижнем храме.")
        }
        val excerpts = lines.filter { it.length <= 400 }
        return ParishVisitFacts(hours, excerpts.mapNotNull(::entrance).distinct().singleOrNull(),
            excerpts.map { it.substringBefore(". Социальная служба храма") }.filter { it.length <= 110 && accessStatement.matches(it) }.map {
                it.replace("ведет", "ведёт").replaceFirstChar { c -> c.uppercase() }
            }.distinct().singleOrNull(), phone, brief?.usual?.takeIf { hours != null })
    }

    private fun mayLimitOpening(line: String): Boolean {
        if (!exception.containsMatchIn(line) && !weekday.containsMatchIn(line)) return false
        // A standalone note about cancelled confessions or services concerns their timing only.
        // Keep ambiguous notes, opening ranges and all restrictions in other paragraphs as vetoes.
        return line.length > 240 || !cancelledService.containsMatchIn(line) || visitTerms.containsMatchIn(line)
    }

    private fun hours(line: String): String? {
        if (line.length > 100) return null
        val text = line.removeSuffix(" (история храма)")
        val match = hoursPattern.matchEntire(text) ?: return null
        fun minutes(index: Int): Int {
            val h = match.groupValues[index].toInt()
            val m = match.groupValues[index + 1].toIntOrNull() ?: 0
            return if (h in 0..23 && m in 0..59) h * 60 + m else -1
        }
        val opening = minutes(1)
        return text.takeIf { opening >= 0 && opening < minutes(3) }?.replaceFirstChar { it.uppercase() }
    }

    private fun entrance(line: String): String? {
        val start = entranceStart.find(line)?.groups?.get(1) ?: return null
        val rest = line.substring(start.range.last + 1)
        if (direction.matchAt(rest, 0) == null || rest.length !in 8..95 || !safePlace.matches(rest)) return null
        val place = rest.replace("м. ", "м ").replace("ул. ", "ул ")
        if (unsafePlace.containsMatchIn(place)) return null
        return (start.value + rest).replaceFirstChar { it.uppercase() }
    }
}
