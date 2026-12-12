package ru.liturgyguide.service.book

import ru.liturgyguide.model.BookBlock
import ru.liturgyguide.model.BookBlockKind
import ru.liturgyguide.model.ServiceBook
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.ReadingClue

/** A public, audible block in the loaded edition. Resolving a clue never changes a bookmark. */
internal data class BookClueTarget(val chapterId: String, val blockId: String, val action: String, val explanation: String,
    val openingStart: Int = 0) {
    companion object {
        private const val SUNDAY_DIRECTION = "Аще же неделя, певцы поют: "

        private enum class Passage(val clue: ReadingClue, val worship: WorshipKind, val chapter: String, val opening: String,
            val action: String, val explanation: String, val initialPsalm: Int? = null) {
            COMMUNION(ReadingClue.COMMUNION, WorshipKind.LITURGY, "причащение народа в храме", "со страхом божиим и верою приступите",
                "К причащению", "Перед причащением звучит приглашение подойти к Чаше."),
            SIX_PSALMS(ReadingClue.SIX_PSALMS, WorshipKind.MATINS, "шестопсалмие", "господи что ся умножиша стужающии ми мнози востают на мя",
                "К шестопсалмию", "В начале утрени чтец читает шесть псалмов. Первый начинается словами «Господи, что ся умножиша…»."),
            CHERUBIC(ReadingClue.CHERUBIC, WorshipKind.LITURGY, "херувимская песнь", "иже херувимы тайно образующе и животворящей троице",
                "К Херувимской песне", "Хор поёт «Иже Херувимы…» и призывает отложить житейские заботы."),
            CREED(ReadingClue.CREED, WorshipKind.LITURGY, "символ веры", "верую во единаго бога отца вседержителя творца небу и земли",
                "К Символу веры", "Словами «Верую во единаго Бога…» молящиеся вместе исповедуют свою веру."),
            QUIET_LIGHT(ReadingClue.QUIET_LIGHT, WorshipKind.VESPERS, "вечерняя песнь сыну божию",
                "свете тихий святыя славы безсмертнаго отца небеснаго",
                "К песне «Свете тихий»", "На вечерне обращаются ко Христу и называют Его тихим светом славы Отца."),
            GOSPEL(ReadingClue.GOSPEL, WorshipKind.LITURGY, "чтение евангелия", "премудрость прости услышим святаго евангелия",
                "К чтению Евангелия", "Словами «Премудрость, прости…» священник призывает встать прямо и внимательно слушать Евангелие."),
            LITTLE_ENTRANCE(ReadingClue.LITTLE_ENTRANCE, WorshipKind.LITURGY, "малый вход с евангелием",
                "приидите поклонимся и припадем ко христу спаси ны сыне божий",
                "К входу с Евангелием", "Евангелие вносят в алтарь. Читать из книги будут позже."),
            GREAT_ENTRANCE(ReadingClue.GREAT_ENTRANCE, WorshipKind.LITURGY, "великий вход", "великаго господина и отца нашего",
                "К Великому входу", "Священнослужители несут Чашу и хлеб в алтарь и молятся о людях. Причащение будет позже."),
            LORDS_PRAYER(ReadingClue.LORDS_PRAYER, WorshipKind.LITURGY, "отче наш", "отче наш иже еси на небесех да святится имя твое",
                "К молитве «Отче наш»", "Перед причащением все вместе поют молитву, которой Христос научил учеников."),
            MATINS_GOSPEL(ReadingClue.MATINS_GOSPEL, WorshipKind.MATINS, "воскресная песнь после евангелия",
                "воскресение христово видевше поклонимся святому господу иисусу единому безгрешному",
                "К песне после Евангелия", "На воскресной утрене после чтения Евангелия поют о воскресении Христа."),
            THIRD_PSALM(ReadingClue.THIRD_PSALM, WorshipKind.HOUR3, "псалмы",
                "услыши господи правду мою вонми молению моему внуши молитву мою",
                "К 16-му псалму", "На третьем часе первым читают 16-й псалом. В нём просят Бога услышать молитву и защитить от зла.",
                initialPsalm = 16),
            SIXTH_PSALM(ReadingClue.SIXTH_PSALM, WorshipKind.HOUR6, "псалмы",
                "боже во имя твое спаси мя и в силе твоей суди ми",
                "К 53-му псалму", "На шестом часе первым читают 53-й псалом. В нём человек просит Бога о спасении и помощи.",
                initialPsalm = 53);

            // The Sunday edition keeps the direction in the prayer block. Preserve its original
            // UTF-16 offsets for the reader, without quoting the direction as words of the choir.
            fun openingStart(text: String): Int =
                if (this == LITTLE_ENTRANCE && text.startsWith(SUNDAY_DIRECTION)) SUNDAY_DIRECTION.length else 0

            // Check the speaker and the rest of the line only after excluding duplicate openings.
            // The commemorations recur in the Many Years and the Lord's Prayer recurs after Communion.
            fun confirms(block: BookBlock): Boolean = when (this) {
                GREAT_ENTRANCE -> block.kind == BookBlockKind.PRAYER && block.speaker == "Диакон" &&
                    BookText.normalized(block.original).endsWith(" да помянет господь бог во царствии своем всегда ныне и присно и во веки веков")
                LORDS_PRAYER -> block.kind == BookBlockKind.PRAYER && block.speaker == "Народ" &&
                    BookText.normalized(block.original).endsWith(" но избави нас от лукаваго")
                GOSPEL -> block.kind == BookBlockKind.PRAYER && block.speaker == "Священник" &&
                    BookText.normalized(block.original).let { it == opening || it == "$opening таже мир всем" }
                LITTLE_ENTRANCE -> block.kind == BookBlockKind.PRAYER && block.speaker == null &&
                    if (openingStart(block.original) > 0) {
                        BookText.normalized(block.original.removePrefix(SUNDAY_DIRECTION)) ==
                            "$opening воскресый из мертвых поющия ти аллилуиа единожды"
                    } else BookText.normalized(block.original) ==
                        "$opening во святых дивен сый поющия ти аллилуиа единожды"
                MATINS_GOSPEL -> block.kind == BookBlockKind.PRAYER &&
                    BookText.normalized(block.original).endsWith(" смертию смерть разруши")
                else -> true
            }
        }

        fun find(book: ServiceBook, clue: ReadingClue?): BookClueTarget? {
            val passage = Passage.entries.singleOrNull { it.clue == clue && it.worship == book.key.worship } ?: return null
            val chapter = book.chapters.singleOrNull { BookText.normalized(it.title) == passage.chapter } ?: return null
            val visibility = BookVisibilityScope.of(book)
            val block = chapter.blocks.singleOrNull {
                if (visibility.isPrivate(it) || (it.kind != BookBlockKind.PRAYER && it.kind != BookBlockKind.SCRIPTURE)) return@singleOrNull false
                val original = BookText.normalized(it.original.substring(passage.openingStart(it.original)))
                original == passage.opening || (passage != Passage.COMMUNION && original.startsWith(passage.opening + " "))
            } ?: return null
            if (!passage.confirms(block) || chapter.id.isBlank() || block.id.isBlank()) return null
            val openingStart = passage.openingStart(block.original)
            if (passage == Passage.LITTLE_ENTRANCE) {
                val index = chapter.blocks.indexOf(block)
                fun rubric(at: Int, expected: String): Boolean = chapter.blocks.getOrNull(at)?.let {
                    it.kind == BookBlockKind.RUBRIC && !visibility.isPrivate(it) && BookText.normalized(it.original) == expected
                } == true
                if (openingStart > 0) {
                    if (!rubric(index - 1, "входное")) return null
                } else if (!rubric(index - 2, "входное") || !rubric(index - 1, "в будни")) return null
            }
            passage.initialPsalm?.let { number ->
                val heading = chapter.blocks.first()
                if (heading.kind != BookBlockKind.RUBRIC || visibility.isPrivate(heading) ||
                    BookText.normalized(heading.original) != "псалом $number" || chapter.blocks.getOrNull(1) != block) return null
            }
            if (book.chapters.count { it.id == chapter.id } != 1 || book.blocks.count { it.id == block.id } != 1) return null
            return BookClueTarget(chapter.id, block.id, passage.action, passage.explanation, openingStart)
        }
    }
}
