package ru.liturgyguide.service

import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.book.BookText

/** Only a sequence written in full, in order. Never an occasion, independent start or clock. */
internal data class MorningSequence(val first: WorshipKind, val hasHours: Boolean) {
    companion object {
        private val order = Regex(
            """(часы(?: исповедь)?|(?:полиелейная )?утреня(?: помазание)?(?: часы(?: исповедь)?)?) (?:божественная )?литургия""" +
                """(?: (?:(?:водосвятный |праздничный )?молебен|панихида|заупокойная лития|исповедь))*"""
        )

        fun parse(title: String): MorningSequence? {
            if (title.length > 280 || title.any(Char::isISOControl)) return null
            val opening = order.matchEntire(BookText.normalized(title))?.groupValues?.get(1) ?: return null
            val first = if (opening.startsWith("часы")) WorshipKind.HOUR3 else WorshipKind.MATINS
            return MorningSequence(first, "часы" in opening)
        }
    }
}
