package ru.liturgyguide.service

import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.model.WorshipKind.*

/** A short, undated introduction for home. The question belongs to one stop of the walk. */
internal data class VisitReading(
    val purpose: String, val invitation: String, val question: String, val meaning: String,
    val cue: ReadingClue? = null
)

internal object BeforeVisit {
    fun reading(kind: WorshipKind): VisitReading = when (kind) {
        LITURGY -> VisitReading(
            "Люди вместе слушают Евангелие и благодарят Бога. В центре этой службы — Причащение.",
            "Когда будут молиться о больных или о тех, кто в пути, можно вспомнить кого-то из близких.",
            "Зачем хор повторяет одни и те же слова?",
            "Каждый раз звучит новая просьба. Отвечая «Господи, помилуй», хор молится от лица всех в храме. Эти слова можно повторить про себя.",
            ReadingClue.OPENING)
        VESPERS -> VisitReading(
            "В конце дня благодарят Бога за прожитый день и просят о мирном вечере.",
            "Вспомните, за что вы сегодня благодарны. Можно вернуться к этой мысли, когда запоют «Свете тихий».",
            "Почему эту песнь поют вечером?",
            "Раньше при наступлении темноты в домах зажигали светильники. В вечерней песне Христа называют светом, который остаётся с нами.",
            ReadingClue.QUIET_LIGHT)
        MATINS -> VisitReading(
            "Здесь читают псалмы и поют о празднике или святом. Утреню часто служат ещё с вечера.",
            "Когда останется один голос чтеца, попробуйте уловить, о чём он просит.",
            "Почему в храме становится темнее?",
            "Во время чтения шести псалмов могут приглушить свет. Так легче сосредоточиться на словах молитвы.",
            ReadingClue.SIX_PSALMS)
        VIGIL -> VisitReading(
            "Так встречают воскресенье или праздник. Вечерня переходит в утреню, за ней обычно следует первый час.",
            "Прислушайтесь, как после праздничного пения становится тихо и один человек начинает читать псалмы.",
            "Почему утреня звучит вечером?",
            "Празднование нового церковного дня начинается с вечера. На бдении вечерню и утреню соединяют в одну службу.",
            ReadingClue.SIX_PSALMS)
        HOUR1, HOUR3, HOUR6, HOUR9 -> {
            val opening = ServiceMoments.forService(kind).first()
            VisitReading(opening.meaning, opening.cue, "Почему служба называется часом?",
                "Название связано с древним счётом времени. Это короткая молитва с чтением псалмов. Цифра в названии не говорит, во сколько приходить.", opening.clue)
        }
    }
}
