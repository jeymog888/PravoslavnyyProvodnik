package ru.liturgyguide.service.schedule

import java.time.LocalTime

/**
 * A parish profile can put opening hours, the start of confession and a weekly rule in one field.
 * Consume the whole visible field. Only the clause that names both day groups can supply a rule.
 */
internal data class BriefParishOrder(val clause: String, val doors: String, val usual: String) {
    companion object {
        private const val time = "(?:[01]?[0-9]|2[0-3]):[0-5][0-9]"
        private const val at = "(?: +(?:[-—–] *)?|[-—–] *)(?:в )?"
        private const val pair = "(?:Божественная )?Литургия в будни$at($time) *, *в субботу и воскресен(?:ье|ие)$at($time)"
        private val weekly = Regex("(?iu)$pair")
        private val field = Regex("(?iu)Расписание богослужений *\\(общее кратко\\) *: *" +
            "(?:Богослужения в храме совершаются ежедневно\\. *)?" +
            "(?:Вечернее богослужение начинается в $time\\. *)?" +
            "($pair)\\. *(Храм открыт ежедневно с ($time) до ($time))" +
            "(?:\\. *Начало исповеди$at$time)?\\.?")

        private fun clock(value: String) = LocalTime.parse(value.padStart(5, '0'))

        fun read(line: String): BriefParishOrder? {
            if (line.length !in 50..RegularScheduleSnapshot.MAX_EXCERPT_LENGTH ||
                !line.startsWith("Расписание", ignoreCase = true)) return null
            val parts = field.matchEntire(line)?.groupValues ?: return null
            val weekdays = clock(parts[2])
            val weekend = clock(parts[3])
            val open = clock(parts[5])
            val close = clock(parts[6])
            if (listOf(weekdays, weekend).any { it < open || it >= close }) return null
            return BriefParishOrder(parts[1], parts[4], "В будни в $weekdays, в выходные в $weekend")
        }

        fun rules(line: String): List<RegularScheduleText.Rule>? {
            val parts = weekly.matchEntire(line)?.groupValues ?: return null
            return listOf(
                RegularScheduleText.Rule((1..5).toSet(), clock(parts[1]), "Литургия", false, line),
                RegularScheduleText.Rule(setOf(6, 7), clock(parts[2]), "Литургия", false, line)
            )
        }
    }
}
