package ru.liturgyguide.service

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.WorshipKind

class ServiceWordsTest {
    @Test fun accentedWordsAndPhrasesRetainTheOriginalUtf16Offsets() {
        val text = "🕯 «Во́нмем!» Диа́кон и хор. «Го́споди,\u00A0поми́луй». Во́нмем."
        val result = ServiceWords.inText(text)
        assertEquals(listOf("Вонмем", "Диакон", "Господи, помилуй", "Вонмем"), result.map { it.label })
        assertEquals(listOf("Во́нмем", "Диа́кон", "Го́споди,\u00A0поми́луй", "Во́нмем"), result.map { text.substring(it.range) })
        assertTrue(result.zipWithNext().all { (first, second) -> first.range.last < second.range.first })
    }

    @Test fun forgivenessAndSeparateSentencesAreNotCallsToStandStraight() {
        assertTrue(ServiceWords.inText("Прости меня. Премудрость. Прости! Господи. Помилуй.").isEmpty())
        val cue = "«Прему́дрость, про́сти», затем «Прости нас»"
        val found = ServiceWords.inText(cue).single()
        assertEquals("Премудрость, прости", found.label)
        assertEquals("Прему́дрость, про́сти", cue.substring(found.range))
    }

    @Test fun standaloneInflectionsAreDistinctFromLongerWords() {
        val text = "В алтаре с Евангелием, к Чаше, ектению, псалмов, о Причастии, Евхаристии. Све́те ти́хий!"
        assertEquals(listOf("Алтарь", "Евангелие", "Чаша", "Ектения", "Псалом", "Причащение", "Евхаристия", "Свете тихий"),
            ServiceWords.inText(text).map { it.label })
        assertTrue(ServiceWords.inText("причастный, алтарник, евангелист, чашечка, псаломщик, диаконский, литургия2, аминь_1").isEmpty())
        assertTrue(ServiceWords.inText(" \n\t").isEmpty())
    }

    @Test fun objectsAndPlacesUseTheirInflectedNames() {
        val text = "С амвона перед Ца́рскими врата́ми. За иконостасом. Из кадила пахнет ладаном. После первого часа."
        assertEquals(listOf("Амвон", "Царские врата", "Иконостас", "Кадило", "Ладан", "Первый час"),
            ServiceWords.inText(text).map { it.label })
        assertTrue(ServiceWords.inText("Врата города. Из первого ряда.").isEmpty())
    }

    @Test fun atTheEntranceTheCallAndTheObjectAreDifferentHints() {
        val message = "За ма́лым вхо́дом слышно «Прииди́те, поклони́мся». При каждении из кадила поднимается дым."
        assertEquals(listOf("Малый вход", "Приидите, поклонимся", "Каждение", "Кадило"),
            ServiceWords.inText(message).map { it.label })
        assertTrue(ServiceWords.inText("На входе говорят. Приидите. Поклонимся.").isEmpty())
    }

    @Test fun hintsPointToActualWordsInTheGuide() {
        val found = WorshipKind.entries.flatMap { kind ->
            val intro = BeforeVisit.reading(kind)
            val texts = listOf(intro.purpose, intro.invitation, intro.question, intro.meaning) +
                ServiceMoments.forService(kind).flatMap { listOf(it.name, it.cue, it.meaning) }
            texts.flatMap { text ->
                ServiceWords.inText(text).onEach {
                    assertTrue(it.meaning.isNotBlank())
                    assertTrue(text.substring(it.range).isNotBlank())
                }
            }
        }
        assertTrue(found.map { it.label }.containsAll(listOf("Господи, помилуй", "Псалом", "Евангелие", "Свете тихий")))
    }
}
