package ru.liturgyguide.service.schedule

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/**
 * Which item should we open in an archive? This is a navigation hint only. The target
 * document still has to publish its own service dates, times and building.
 */
internal data class SchedulePublicationWindow(val first: LocalDate, val last: LocalDate) {
    fun rank(today: LocalDate): Int = when {
        last < today -> -1
        first.dayOfMonth == 1 && last == YearMonth.from(first).atEndOfMonth() ->
            if (first <= today) 2 else if (YearMonth.from(first) == YearMonth.from(today.plusMonths(1))) 1 else 0
        first <= today -> 3
        first <= today.plusDays(7) -> 1
        else -> 0
    }

    companion object {
        private val months = listOf("январ", "феврал", "март", "апрел", "ма", "июн", "июл", "август", "сентябр", "октябр", "ноябр", "декабр")
        private const val month = "((?:январ|феврал|апрел|июн|июл|сентябр|октябр|ноябр|декабр)[ьяе]|март[ае]?|ма[йяе]|август[ае]?)"
        private const val separator = "\\s*(?:[-‐‑–—]|по)\\s*"
        private val period = Regex("(?iu)^(?:на\\s+)?(?:неделю\\s+)?(?:с\\s+)?")
        private val suffix = Regex("(?iu)\\s*(?:г(?:ода)?\\.?)?\\s*(?:\\(pdf\\)|pdf)?$")
        private val named = Regex("(?iu)(?:(\\d{1,2})(?:\\s+$month(?:\\s+(20\\d{2}))?)?$separator)?(\\d{1,2})\\s+$month\\s+(20\\d{2})")
        private val numeric = Regex("(?iu)(?:(\\d{1,2})[./](\\d{1,2})(?:[./](20\\d{2}))?$separator)?(\\d{1,2})[./](\\d{1,2})[./](20\\d{2})")
        private val monthly = Regex("(?iu)$month\\s+(20\\d{2})")
        private fun monthNumber(name: String) = name.toIntOrNull() ?:
            (months.indexOfFirst { name.lowercase(Locale.ROOT).startsWith(it) } + 1)

        /** A complete, explicit period may stand alone as a link under a service timetable heading. */
        fun read(label: String): SchedulePublicationWindow? {
            if (label.length !in 4..100) return null
            val text = label.trim().replaceFirst(period, "").replace(suffix, "")
            return runCatching {
                monthly.matchEntire(text)?.let {
                    val date = YearMonth.of(it.groupValues[2].toInt(), monthNumber(it.groupValues[1]))
                    return SchedulePublicationWindow(date.atDay(1), date.atEndOfMonth())
                }
                val parts = (named.matchEntire(text) ?: numeric.matchEntire(text) ?: return null).groupValues
                val to = LocalDate.of(parts[6].toInt(), monthNumber(parts[5]), parts[4].toInt())
                val from = if (parts[1].isEmpty()) to else LocalDate.of(parts[3].toIntOrNull() ?: to.year,
                    if (parts[2].isEmpty()) to.monthValue else monthNumber(parts[2]), parts[1].toInt())
                require(from <= to && to <= from.plusDays(31))
                SchedulePublicationWindow(from, to)
            }.getOrNull()
        }
    }
}
