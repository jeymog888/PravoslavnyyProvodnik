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
    val schedulePhone: String? = null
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
    }
}

private val ignoredTags = setOf("head", "script", "style", "noscript", "iframe", "template", "svg", "object",
    "canvas", "form", "nav", "aside", "footer", "dialog", "blockquote", "del", "s", "strike", "textarea")
private val ignoredRoles = setOf("navigation", "complementary", "contentinfo", "dialog", "comment")
private val ignoredBox = Regex("(?i)(?:^|[ _-])(?:comments?|commentlist|respond|widget|sidebar|hidden|d-none|sr-only|modal|advert|disqus)(?:$|[ _-])")
// Drupal hides the field's label, not its contents. Strip only this exact class token.
private val hiddenFieldLabel = Regex("(?:^| )field--?label-hidden(?= |$)")
private val invisible = Regex("(?i)display *: *none|visibility *: *hidden|line-through|opacity *: *0 *(?:[;!]|$)")
private val spaces = Regex("[\\s\\p{Z}]+")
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

private class VisitPage {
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
    fun read(node: Node, depth: Int = 0): Boolean {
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
            val boxClasses = classes.replace(spaces, " ").replace(hiddenFieldLabel, " ")
            if (tag in ignoredTags || node.hasAttr("hidden") || node.hasAttr("inert") ||
                node.attr("aria-hidden").equals("true", true) || node.attr("role").lowercase() in ignoredRoles ||
                ignoredBox.containsMatchIn("$id $boxClasses".replace(spaces, " ")) ||
                invisible.containsMatchIn(style.replace(spaces, " "))) return true
            val boundary = node.tag().isBlock || tag == "br" || tag == "td" || tag == "th"
            if (boundary) finishLine()
            if (tag == "a") {
                val href = node.attr("href").trim()
                if (href.startsWith("tel:", true)) phoneLink = if (phoneLink != null) "" else russianPhone(href.drop(4)) ?: ""
            }
            for (i in 0 until node.childNodeSize()) if (!read(node.childNode(i), depth + 1)) return false
            if (boundary) finishLine()
        }
        return true
    }

    private fun finishLine() {
        val line = row.toString().replace(spaces, " ").trim().trimEnd('.')
        row.clear()
        if (line.isNotEmpty()) {
            lines += line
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

    fun facts(): ParishVisitFacts {
        finishLine()
        if (names.size > 1 || lines.any { venue.containsMatchIn(it) || otherBuilding.containsMatchIn(it) })
            return ParishVisitFacts()
        val phone = phones.singleOrNull()?.takeUnless { badPhone }
        if (lines.any(closure::containsMatchIn)) return ParishVisitFacts(schedulePhone = phone)
        val hours = if (lines.any(::mayLimitOpening)) null else
            lines.filter(qualifiedHours::containsMatchIn).distinct().singleOrNull()?.let(::hours)
        val excerpts = lines.filter { it.length <= 400 }
        return ParishVisitFacts(hours, excerpts.mapNotNull(::entrance).distinct().singleOrNull(),
            excerpts.map { it.substringBefore(". Социальная служба храма") }.filter { it.length <= 110 && accessStatement.matches(it) }.map {
                it.replace("ведет", "ведёт").replaceFirstChar { c -> c.uppercase() }
            }.distinct().singleOrNull(), phone)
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
