package ru.liturgyguide.service.schedule

/** Both words are usually generic. They identify a church only in this complete dedication. */
internal object AllSaintsDedication {
    private val phrase = Regex("(?iu)(?<![а-яё])всех[\\s\\p{Z}]+святых(?![а-яё])")
    private val spaces = Regex("[\\s\\p{Z}]+")
    private const val place = "[а-яё]+(?:[- ][а-яё]+){0,3}"
    private val heading = Regex("(?iu)(?:храм|церковь|собор) (?:(?:в честь|во имя) )?всех святых" +
        "(?:,? (?:г\\. ?|город )($place)| \\(($place)\\))?")
    private val cityPart = Regex("(?iu)(?:(?:г\\. ?|город )($place)|\\(($place)\\))")
    private val pageCaption = Regex("(?iu)(?:официальный (?:приходской )?сайт|главная|контакты|" +
        "расписание(?: богослужений| служб)?|порядок богослужений|богослужебное расписание)")

    fun mentionedIn(text: String): Boolean = phrase.containsMatchIn(text)

    // Keep locality out of the dedication. Parenthesised cities occur in article names.
    private fun locality(text: String): String? {
        if (text.length !in 1..300 || ScheduleVenue.hasUnsafeSharedInput(text)) return null
        val match = heading.matchEntire(text.trim().replace(spaces, " ")) ?: return null
        return ScheduleEntityIdentity.normalize(match.groups[1]?.value ?: match.groups[2]?.value.orEmpty())
    }

    /** A title separator can detach a city or a longer dedication from the church name.
     * Check every part before the page reader discards parts without a building noun.
     * Passing this check alone never establishes ownership. */
    fun allowsTitle(selected: String, title: String, city: String, isCaption: (String) -> Boolean = { false }): Boolean {
        if (!mentionedIn(selected) || title.isBlank()) return true
        if (title.length > 1000 || ScheduleVenue.hasUnsafeSharedInput(title)) return false
        val dedicated = mentionedIn(title)
        val known = ScheduleEntityIdentity.normalize(city).ifEmpty { locality(selected).orEmpty() }
        return title.split('|', '—', '–').all { raw ->
            val part = raw.trim().replace(spaces, " ")
            val cityMatch = cityPart.matchEntire(part)
            when {
                cityMatch != null -> ScheduleEntityIdentity.normalize(
                    cityMatch.groups[1]?.value ?: cityMatch.groups[2]!!.value) == known
                !dedicated -> true
                mentionedIn(part) -> matches(selected, part, city) == true
                else -> pageCaption.matches(part) || isCaption(part) ||
                    (known.isNotEmpty() && ScheduleEntityIdentity.normalize(part) == known)
            }
        }
    }

    /** Null leaves unrelated names to their existing checks. Never infer ownership from a short alias. */
    fun matches(selected: String, candidate: String, city: String?): Boolean? {
        if (!mentionedIn(selected) && !mentionedIn(candidate)) return null
        val own = locality(selected) ?: return false
        val found = locality(candidate) ?: return false
        // A name-only prefilter has no city field. At the final check a blank city is
        // known to be missing, so an explicit place needs evidence in the selected name.
        val known = ScheduleEntityIdentity.normalize(city.orEmpty())
        if (city != null && known.isEmpty() && own.isEmpty() && found.isNotEmpty()) return false
        return listOf(own, found, known).filter(String::isNotEmpty).distinct().size <= 1
    }
}
