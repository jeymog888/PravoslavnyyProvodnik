package ru.liturgyguide.service.schedule

import java.time.LocalTime
import java.util.Locale

internal object RegularScheduleText {
    data class Rule(val days: Set<Int>, val time: LocalTime, val title: String, val alsoHolidays: Boolean, val evidence: String)
    private data class Cycle(val pattern: String, val days: Set<Int>)
    private val cycles = listOf(
        Cycle("ежедневно|каждый день|во все дни недели", (1..7).toSet()),
        Cycle("с понедельника по субботу", (1..6).toSet()),
        Cycle("с понедельника по пятницу|по будням|в будние дни|в будни", (1..5).toSet()),
        Cycle("по выходным|в выходные дни|по субботам и воскресеньям|в субботние и воскресные дни", setOf(6, 7)),
        Cycle("по понедельникам|каждый понедельник", setOf(1)),
        Cycle("по вторникам|каждый вторник", setOf(2)),
        Cycle("по средам|каждую среду", setOf(3)),
        Cycle("по четвергам|каждый четверг", setOf(4)),
        Cycle("по пятницам|каждую пятницу", setOf(5)),
        Cycle("по субботам|каждую субботу|в субботние дни", setOf(6)),
        Cycle("в воскресные и праздничные дни|воскресенье и праздничные дни|по воскресеньям и праздникам|по воскресеньям|каждое воскресенье|в воскресные дни", setOf(7))
    )
    private val cycle = Regex(cycles.joinToString("|", "(?iu)(?<![а-яё])(?:", ")(?![а-яё])") { it.pattern })
    private val daySets = cycles.flatMap { c -> c.pattern.split('|').map { it to c.days } }.toMap()
    private const val service = "(?:часы\\s*[.,]\\s*(?:божественная\\s+)?литургия|(?:(?:ранняя|поздняя)\\s+)?(?:божественная\\s+)?литургия|всенощное бдение|вечернее богослужение|вечерня|утреня|исповедь|панихида|молебен|акафист)"
    private const val clock = "([0-9]{1,2})[:.-]([0-9]{2})(?![0-9])"
    private const val separator = "[\\s.:,;|—–-]*"
    private val timeFirst = Regex("(?iu)(?:в\\s+)?$clock$separator(?:совершается\\s+)?($service)(?![а-яё])")
    private val nameFirst = Regex("(?iu)($service)$separator(?:в\\s+)?$clock")
    private val singleClock = Regex("(?iu)(?:в\\s+)?$clock")
    // "В девять" has to be an explicit clock, never an unqualified duration or
    // a range of opening hours. Keep the unmodified words as the displayed evidence.
    private val wholeHour = Regex("(?iu)(?<![а-яё])в\\s+([0-9]{1,2})\\s+час(?:а|ов)?(?![а-яё])")
    private val fixedService = Regex("(?iu)($service)(?:\\s+совершается)?")
    private val fieldLabel = Regex("(?iu)^расписание богослужений(?:\\s*\\(общее кратко\\))?\\s*[:.\\-—–]\\s*")
    private val labelTitles = mapOf("начало божественной литургии" to "Божественная литургия", "начало литургии" to "Литургия",
        "начало исповеди" to "Исповедь")
    private val spaces = Regex("[\\s\\u00a0]+")
    private val separators = " \t.:,;|—–-"

    fun normalized(text: String): String = text.replace(spaces, " ").trim()
    fun hasCycle(text: String) = cycle.containsMatchIn(text)
    fun isCycleHeading(text: String) = cycle.matches(text.trimEnd(':', '.'))

    /** Consume the complete clause. An unfamiliar condition or leftover time prevents a projection. */
    fun parse(excerpt: String): List<Rule> {
        if (excerpt.length !in 1..RegularScheduleSnapshot.MAX_EXCERPT_LENGTH ||
            ScheduleVenue.hasUnsafeSharedInput(excerpt) || ScheduleCancellation.containsMatchIn(excerpt)) return emptyList()
        BriefParishOrder.rules(excerpt)?.let { return it }
        val content = excerpt.replaceFirst(fieldLabel, "").replace(wholeHour) { "в " + it.groupValues[1] + ":00" }
        val matches = cycle.findAll(content).toList()
        if (matches.isEmpty() || matches.size > 7) return emptyList()
        val prefix = content.substring(0, matches.first().range.first).trim { it in separators }.lowercase(Locale.ROOT)
        val fixedTitle = labelTitles[prefix] ?: fixedService.matchEntire(prefix)?.groupValues?.get(1)
            ?.replaceFirstChar { it.uppercase() }
        if (prefix.isNotEmpty() && fixedTitle == null) return emptyList()
        val result = mutableListOf<Rule>()
        for ((index, day) in matches.withIndex()) {
            val name = day.value.lowercase(Locale.ROOT)
            val days = daySets.getValue(name)
            var remaining = content.substring(day.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: content.length)
                .trim { it in separators }
            if (remaining.isEmpty()) return emptyList()
            while (remaining.isNotEmpty()) {
                val time = if (fixedTitle != null) singleClock.matchEntire(remaining) else timeFirst.matchAt(remaining, 0)
                if (fixedTitle != null && time == null) return emptyList()
                val entry = time ?: nameFirst.matchAt(remaining, 0) ?: return emptyList()
                val hourIndex = if (time != null) 1 else 2
                val hour = entry.groupValues[hourIndex].toInt()
                val minute = entry.groupValues[hourIndex + 1].toInt()
                if (hour !in 0..23 || minute !in 0..59) return emptyList()
                val title = fixedTitle ?: entry.groupValues[if (time != null) 3 else 1].replaceFirstChar { it.uppercase() }
                result += Rule(days, LocalTime.of(hour, minute), title, "празд" in name, excerpt)
                remaining = remaining.substring(entry.range.last + 1).trimStart { it in separators }
            }
        }
        return result
    }

    fun comparableTitle(value: String) = value.lowercase(Locale.ROOT).replace("божественная литургия", "литургия")

    /** Two distinct hours for the same unqualified service and weekday are ambiguous. */
    fun rules(excerpts: List<String>): List<Rule> {
        val values = excerpts.flatMap(::parse).distinct()
        val hours = mutableMapOf<Pair<Int, String>, LocalTime>()
        for (value in values) for (day in value.days) {
            val key = day to comparableTitle(value.title)
            if (hours.put(key, value.time)?.let { it != value.time } == true) return emptyList()
        }
        return values
    }
}
