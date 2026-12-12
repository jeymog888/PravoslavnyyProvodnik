package ru.liturgyguide.service.schedule

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** A qualified current-month interpretation, never evidence that the source printed the year. */
internal object ScheduleYearInference {
    data class Month(val value: YearMonth, val headingIndices: Set<Int>)
    private val monthRoots = listOf("январ", "феврал", "март", "апрел", "ма", "июн", "июл", "август", "сентябр", "октябр", "ноябр", "декабр")
    private val monthWord = "(?:январ[ьяе]|феврал[ьяе]|март[ае]?|апрел[ьяе]|ма[йяе]|июн[ьяе]|июл[ьяе]|август[ае]?|сентябр[ьяе]|октябр[ьяе]|ноябр[ьяе]|декабр[ьяе])"
    private val monthHeading = Regex("(?iu)^(?:расписание(?:\\s+богослужени[йя])?(?:\\s+на)?\\s+)?($monthWord)(?:\\s+месяц)?[.!]?$")
    private val printedYear = Regex("(?<!\\d)(?:19|20|21)\\d{2}(?!\\d)")
    private val shortPrintedYear = Regex("(?<!\\d)\\d{1,2}\\s*[./]\\s*\\d{1,2}\\s*[./]\\s*\\d{2}(?!\\d)")
    private val namedDay = Regex("(?iu)^\\s*(\\d{1,2})\\s+($monthWord)(?=\\s|[,|.]|$)")
    private val numericDay = Regex("^\\s*(\\d{1,2})\\s*[./]\\s*(\\d{1,2})(?![\\d./])")
    private val simpleDay = Regex("^\\s*(\\d{1,2})(?=\\s|\\|)")

    fun months(document: ScheduleDocument, today: LocalDate): Map<Int, Month> {
        val pages = document.pages.take(12)
        // Calendars repeat (9 Nov is Monday in both 2015 and 2026). Archive evidence
        // in the actual document URL must defeat a plausible current-year reading.
        val sourceLocation = runCatching {
            val uri = URI(document.sourceUrl)
            URLDecoder.decode(uri.rawPath.orEmpty() + "?" + uri.rawQuery.orEmpty(), "UTF-8")
        }.getOrNull() ?: return emptyMap()
        if (printedYear.findAll(sourceLocation).any { it.value.toInt() != today.year }) return emptyMap()
        // A printed stale year must never be replaced by the phone's year, including a
        // two-digit year. A different page of the same document is still publication evidence.
        if (pages.any { page -> page.lines.any { line ->
                // Historical years inside a complete known calendar name are not the
                // publication year. Compare ranges on the same original UTF-16 text;
                // every year outside those exact spans remains publication evidence.
                val calendar = ScheduleVenue.calendarRanges(line.text)
                printedYear.findAll(line.text).any { year -> calendar.none { range ->
                    year.range.first >= range.first && year.range.last <= range.last
                } } || shortPrintedYear.containsMatchIn(line.text)
            } }) return emptyMap()
        return pages.mapIndexedNotNull { index, page -> month(page, today)?.let { index to it } }.toMap()
    }

    private fun month(page: ScheduleDocumentPage, today: LocalDate): Month? {
        val headings = page.lines.mapIndexedNotNull { index, line ->
            monthHeading.matchEntire(line.text.replace('\u00a0', ' ').trim())?.let { index to monthNumber(it.groupValues[1]) }
        }
        if (headings.isEmpty()) return currentWeek(page, today)
        if (headings.any { it.second != today.monthValue }) return null
        if (headings.any { !reliable(page.lines[it.first]) }) return null
        val distinctDays = mutableSetOf<Int>()
        for (line in page.lines.drop(headings.first().first + 1)) {
            val text = line.text.replace('\u00a0', ' ').trim()
            val named = namedDay.find(text)
            val numeric = if (named == null) numericDay.find(text) else null
            val simple = if (named == null && numeric == null) simpleDay.find(text) else null
            val match = named ?: numeric ?: simple ?: continue
            val day = match.groupValues[1].toInt()
            val statedWeekday = ScheduleWeekdays.prefix.find(text.substring(match.range.last + 1))?.groupValues?.get(1)
            // A bare number can be a feast/anniversary description. It supplies no date evidence.
            if (simple != null && statedWeekday == null) continue
            val month = when {
                named != null -> monthNumber(named.groupValues[2])
                numeric != null -> numeric.groupValues[2].toInt()
                else -> today.monthValue
            }
            if (month != today.monthValue || !reliable(line)) return null
            val date = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
            if (statedWeekday != null) {
                if (!ScheduleWeekdays.agrees(statedWeekday, date)) return null
                distinctDays += day
            }
        }
        if (distinctDays.size < 3) return null
        return Month(YearMonth.from(today), headings.map { it.first }.toSet())
    }

    /** Without a month heading, only complete day/month/weekday anchors in this civil week qualify. */
    private fun currentWeek(page: ScheduleDocumentPage, today: LocalDate): Month? {
        val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val weekEnd = weekStart.plusDays(6)
        val anchors = linkedMapOf<Int, LocalDate>()
        for ((index, line) in page.lines.withIndex()) {
            val text = line.text.replace('\u00a0', ' ').trim()
            val named = namedDay.find(text)
            val numeric = if (named == null) numericDay.find(text) else null
            val match = named ?: numeric ?: continue
            val month = if (named != null) monthNumber(named.groupValues[2]) else numeric!!.groupValues[2].toInt()
            val stated = ScheduleWeekdays.prefix.find(text.substring(match.range.last + 1))?.groupValues?.get(1)
            if (stated == null) {
                // A dotted clock (8.30) is not a date. Other printed date headings without
                // a weekday cannot be silently assigned the inferred year of nearby rows.
                if (numeric != null && month !in 1..12) continue
                return null
            }
            if (month != today.monthValue || !reliable(line)) return null
            val date = runCatching { LocalDate.of(today.year, month, match.groupValues[1].toInt()) }.getOrNull() ?: return null
            if (date !in weekStart..weekEnd || !ScheduleWeekdays.agrees(stated, date)) return null
            anchors[index] = date
        }
        if (anchors.values.distinct().size < 3) return null
        // The first complete date establishes the same qualified month scope as a month heading
        return Month(YearMonth.from(today), setOf(anchors.keys.first()))
    }

    private fun reliable(line: ScheduleDocumentLine) = !line.struck && line.confidence >= 75 && line.temporalConfidence >= 75
    private fun monthNumber(value: String) = monthRoots.indexOfFirst { value.lowercase(Locale.ROOT).startsWith(it) } + 1

    private val timedAbsence = Regex("(?iu)^([01]?\\d|2[0-3])[.:]([0-5]\\d)\\s+службы\\s+нет[.!]?$")
    private val negative = Regex("(?iu)(?<![а-яё])(?:нет|не)(?![а-яё])")
    internal fun absentStart(text: String): String? = timedAbsence.matchEntire(text)?.let {
        it.groupValues[1].padStart(2, '0') + ":" + it.groupValues[2]
    }

    private val weekTitle = Regex("(?iu)^\\d{1,2}-я\\s+седмица\\s+по\\s+Пятидесятнице\\.?$")
    private val timedEntry = Regex("^(?:[01]?\\d|2[0-3])[.:][0-5]\\d\\s+\\D+$")
    private data class WeekDay(val date: LocalDate, val header: String, val notes: List<String>, val entries: List<String>)

    /** Weekday-first dates in one cell and complete timed paragraphs in another.
     * Validate every printed day before granting a date to any individual entry.
     * An adjacent week never grants the rest of the page a guessed month. */
    internal fun weekTables(document: Document, today: LocalDate): Map<Element, List<ScheduleDocumentLine>> {
        val tables = document.select("table")
        if (tables.size !in 1..2 || tables.any { it.parent() !== tables[0].parent() } ||
            document.selectFirst("script[type=text/plain],[data-day],.sch-day-item") != null) return emptyMap()
        val month = YearMonth.from(today)
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val weeks = tables.map { table -> weekDays(table, month) ?: return emptyMap() }
        if (weeks.size == 2 && weeks.last().first().date != weeks.first().first().date.plusWeeks(1)) return emptyMap()
        val selected = weeks.indexOfFirst { it.first().date == monday }
        if (selected < 0) return emptyMap()
        val table = tables[selected]
        if (!ScheduleYearlessDataCalendar.contextAllows(document, table, month)) return emptyMap()
        val omittedFutureWeek = selected < weeks.lastIndex && weeks.last().any { day ->
            day.entries.any { absentStart(it) == null && !ScheduleWeekdayTable.cancellation(it) }
        }
        val lines = mutableListOf<ScheduleDocumentLine>()
        val key = ScheduleYearlessDataCalendar.key(table.text())
        for (day in weeks[selected]) {
            if (day.date < today.minusDays(1)) continue
            lines += ScheduleDocumentLine("", startsDayContainer = true)
            for (entry in day.entries) {
                // Only an exact, time-qualified absence can withdraw a single start.
                // A mixed cancellation must neither publish the other rows nor cancel a whole day.
                val kind = when {
                    absentStart(entry) != null -> ScheduleYearlessCalendarLine.Kind.NEGATIVE
                    ScheduleWeekdayTable.cancellation(entry) || negative.containsMatchIn(entry) ->
                        ScheduleYearlessCalendarLine.Kind.UNRESOLVED
                    else -> ScheduleYearlessCalendarLine.Kind.ROW
                }
                val proof = ScheduleYearlessCalendarLine(key, month, day.date.dayOfMonth, day.header, day.notes,
                    entry, lines.size, kind, omittedFutureWeek = omittedFutureWeek)
                lines += ScheduleDocumentLine(entry, venueEvidence = proof.safetyText(), htmlScopeText = entry,
                    htmlYearlessCalendar = proof)
            }
            lines += ScheduleDocumentLine("", endsDayContainer = true)
        }
        return mapOf(table to lines)
    }

    private fun weekCaption(cell: Element, month: YearMonth): Boolean {
        if (cell.attr("colspan") != "2") return false
        if (weekTitle.matches(cell.text())) return true
        // Some December publications add a season on a second line. Do not ignore
        // a cancellation, a different venue, an unlabelled date or any other tail.
        val parts = cell.children()
        return month.monthValue == 12 && parts.size == 2 && cell.ownText().isBlank() &&
            parts.all { it.tagName() == "p" } && weekTitle.matches(parts[0].text()) &&
            parts[1].text() == "Рождественский пост." &&
            cell.text() == parts.joinToString(" ") { it.text() }
    }

    private fun weekDays(table: Element, month: YearMonth): List<WeekDay>? {
        val rows = table.select("tr")
        if (rows.size !in 7..8 || !ScheduleYearlessDataCalendar.eligible(table) ||
            table.selectFirst("table table,caption,thead,tfoot,[rowspan],s,del,strike,br,script,style,img") != null) return null
        if (rows.size == 8) {
            val title = rows[0].children().singleOrNull() ?: return null
            if (!weekCaption(title, month)) return null
        }
        val days = mutableListOf<WeekDay>()
        for (row in rows.takeLast(7)) {
            val cells = row.children()
            if (cells.size != 2 || cells.any { it.tagName() != "td" || it.hasAttr("colspan") }) return null
            val columns = cells.map { cell ->
                val paragraphs = cell.children()
                if (paragraphs.size !in 1..12 || paragraphs.any { it.tagName() != "p" } || cell.ownText().isNotBlank()) return null
                paragraphs.map { it.text() }.also { texts ->
                    if (texts.any { it.length !in 1..300 || ScheduleYearlessDataCalendar.unsafe(it) }) return null
                }
            }
            val header = columns.first().first()
            val date = ScheduleYearlessDataCalendar.headerDate(header, month) ?: return null
            if (date.dayOfWeek.value != days.size + 1 || days.isNotEmpty() && days.last().date.plusDays(1) != date) return null
            val notes = columns.first().drop(1)
            if (notes.any { ScheduleClocks.pattern.containsMatchIn(it) || ScheduleVenue.hasSharedScopeRestriction(it) ||
                    ScheduleWeekdayTable.cancellation(it) || !ScheduleYearlessDataCalendar.namedDatesAgree(it, date) }) return null
            val entries = mutableListOf<String>()
            for (text in columns.last()) {
                if (timedEntry.matches(text)) entries += text
                else {
                    if (entries.isEmpty() || text.any(Char::isDigit)) return null
                    entries[entries.lastIndex] += " $text"
                }
            }
            val times = entries.map { it.substringBefore(' ').replace('.', ':').padStart(5, '0') }
            if (entries.any { it.length > 300 } || times.zipWithNext().any { (a, b) -> a >= b }) return null
            days += WeekDay(date, header, notes, entries)
        }
        val nodes = table.getAllElements()
        if (nodes.size > 1_000 || nodes.any { it.attr("style").contains("line-through", true) ||
                !ScheduleYearlessDataCalendar.eligible(it) }) return null
        return days
    }
}
