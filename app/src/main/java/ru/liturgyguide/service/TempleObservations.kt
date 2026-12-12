package ru.liturgyguide.service

import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.ReadingClue.*

/** A broad observation only selects the next question. A concrete answer can override the clock.
 * No microphone, transcripts, account or writes. Common prayers require a second, independent cue. */
internal enum class TempleScene(val question: String, val hint: String? = null) {
    START("Что вы видите или слышите?"),
    CUP("Что происходит с Чашей?", "Чаша похожа на высокий бокал на ножке. Её выносят несколько раз."),
    VOICE("Как звучит чтение?"),
    MORNING("Какие слова вы уловили?", "Утром перед литургией часто читают короткие молитвы. Их называют часами. Если чтение сменилось пением, прислушайтесь к ответам хора."),
    SONG("Что вы узнали в пении?"),
    GOSPEL_BOOK("Что было до или после чтения?", "Евангелие читают на разных службах. Вспомните один момент рядом с чтением."),
    PRAYER("Что было перед «Отче наш»?", "Эту молитву Христос дал ученикам. Она звучит на разных службах."),
    MERCY("Что ещё вы заметили?", "«Господи, помилуй» часто поют в ответ на просьбы о мире, о больных и о близких. Эти слова звучат на разных службах."),
    STILL("Что замечаете в тишине?", "Можно просто послушать. Не обязательно разбирать каждое слово."),
    PROCESSION("На что это похоже?"),
    CENSER("Кадило", "Внутри тлеет ладан. Дым поднимается вверх, напоминая о молитве. Это называется каждением."),
    CARRIED_BOOK("Что делают с книгой?", "Возможно, это Евангелие. Книгу могут торжественно нести, читать из неё или дать людям поцеловать."),
    READER("Тихое чтение", "Когда свет приглушают и один человек долго читает, это могут быть шесть псалмов в начале утрени. Можно просто послушать."),
    WAIT_CUP("Прислушайтесь к следующим словам", "«Со страхом Божиим и верою приступите» — приглашение к Причащению. Если поминают людей и продолжают петь, Чашу пока переносят в алтарь.")
}

internal data class TempleAnswer(
    val label: String,
    val next: TempleScene? = null,
    val clue: ReadingClue? = null,
    val direct: Boolean = false
) {
    init { require((next == null) != (clue == null)) }
    val tag get() = next?.let { "observe_${it.name}" } ?: (if (direct) "clue_" else "observed_") + requireNotNull(clue).name
}

internal object TempleObservations {
    private fun ask(label: String, scene: TempleScene) = TempleAnswer(label, next = scene)
    private fun answer(label: String, clue: ReadingClue) = TempleAnswer(label, clue = clue)
    private val cup = ask("Вижу Чашу у священника", TempleScene.CUP)
    private val voice = ask("Один человек читает вслух", TempleScene.VOICE)
    private val singing = ask("Поют хором или все вместе", TempleScene.SONG)
    private val quiet = ask("Стало темнее и тише", TempleScene.STILL)
    private val procession = ask("Узнать предмет по рисунку", TempleScene.PROCESSION)
    private val book = ask("Читают из большой книги", TempleScene.GOSPEL_BOOK)
    private val communion = answer("К Чаше подходят по одному", COMMUNION)
    private val entrance = answer("Несут Чашу и называют имена", GREAT_ENTRANCE)
    private val evening = answer("Слышу «Свете тихий…»", QUIET_LIGHT)

    // The open book already identifies the service. In a new visit the same sight may
    // have several meanings, so ask about the adjacent event before choosing any text.
    fun withoutWords(clue: ReadingClue, title: String): TempleAnswer = when (clue) {
        SIX_PSALMS -> ask(title, TempleScene.READER)
        GOSPEL -> book
        LITTLE_ENTRANCE -> ask("Поднимают большую книгу", TempleScene.CARRIED_BOOK)
        else -> answer(title, clue)
    }

    fun choices(scene: TempleScene, likely: WorshipKind?): List<TempleAnswer> {
        val later = likely in setOf(WorshipKind.VESPERS, WorshipKind.VIGIL, WorshipKind.MATINS, WorshipKind.HOUR1)
        return when (scene) {
            TempleScene.START -> if (later) listOf(quiet, singing, voice, cup, procession)
                else listOf(cup, voice, singing, procession, quiet)
            TempleScene.CUP -> listOf(communion, entrance, ask("Пока не вижу, что дальше", TempleScene.WAIT_CUP))
            TempleScene.WAIT_CUP -> listOf(answer("Приглашают подойти", COMMUNION), entrance)
            TempleScene.VOICE -> {
                val prayers = ask("Тихо и быстро читают, люди ещё собираются", TempleScene.MORNING)
                val response = ask("В ответ поют «Господи, помилуй»", TempleScene.MERCY)
                if (later) listOf(quiet, book, response, prayers) else listOf(prayers, book, response, quiet)
            }
            TempleScene.MORNING -> listOf(
                answer(THIRD_PSALM.label, THIRD_PSALM), answer(SIXTH_PSALM.label, SIXTH_PSALM),
                answer(OPENING.label, OPENING), answer("Сказали, что сейчас читают часы перед литургией", BEFORE_LITURGY))
            TempleScene.SONG -> {
                val songs = listOf(answer("«Иже Херувимы…»", CHERUBIC), answer("«Верую во единаго Бога…»", CREED),
                    ask("«Отче наш…»", TempleScene.PRAYER), ask("«Господи, помилуй»", TempleScene.MERCY))
                if (later) listOf(evening) + songs else songs + evening
            }
            TempleScene.GOSPEL_BOOK -> listOf(
                answer("Сначала читал другой человек, потом пели «Аллилуия»", GOSPEL),
                answer("После чтения люди подходят и целуют книгу", MATINS_GOSPEL))
            TempleScene.PRAYER -> listOf(answer("Несли Чашу, затем все вместе пели «Верую»", LORDS_PRAYER),
                answer("Незадолго до этого звучало «Ныне отпущаеши»", VESPERS_PRAYER))
            TempleScene.MERCY -> listOf(answer(OPENING.label, OPENING), cup, book, quiet, evening)
            TempleScene.STILL -> listOf(ask("Долго читает один человек, хор молчит", TempleScene.READER),
                answer("Священник вновь вышел с Чашей, люди подходят", COMMUNION))
            TempleScene.READER -> listOf(
                answer("В начале звучало «Господи, что ся умножиша…»", SIX_PSALMS),
                ask("Люди ещё собираются, читают быстро", TempleScene.MORNING))
            TempleScene.PROCESSION -> listOf(
                ask("Высокая чаша на ножке", TempleScene.CUP),
                ask("Большая украшенная книга", TempleScene.CARRIED_BOOK),
                ask("Сосуд на цепочках с дымом", TempleScene.CENSER))
            TempleScene.CARRIED_BOOK -> listOf(
                answer("Подняли книгу у дверей и запели «Приидите, поклонимся…»", LITTLE_ENTRANCE),
                book, answer("После чтения люди целуют книгу", MATINS_GOSPEL))
            TempleScene.CENSER -> listOf(
                answer("Поют «Иже Херувимы…»", CHERUBIC),
                book, cup, evening)
        }
    }
}
