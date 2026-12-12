package ru.liturgyguide.service

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.TempleScene.*
import java.time.LocalDate
import java.time.LocalTime

class TempleObservationsTest {
    @Test fun noBroadObservationClaimsAServiceAndEveryPathCanFinish() {
        for (prior in WorshipKind.entries + listOf(null)) {
            val visited = mutableSetOf<TempleScene>()
            fun walk(scene: TempleScene, previous: Set<TempleScene>) {
                assertFalse("Loop at $scene", scene in previous)
                visited += scene
                val choices = TempleObservations.choices(scene, prior)
                assertTrue(choices.size in 2..5)
                assertEquals(choices.size, choices.map { it.tag }.distinct().size)
                for (choice in choices) {
                    if (scene == START) assertNull(choice.clue)
                    val target = choice.next
                    if (target != null) walk(target, previous + scene) else {
                        val clue = requireNotNull(choice.clue)
                        val readings = ServiceReadingSuggestions.recognize(clue, LocalDate.parse("2026-12-12"), LocalTime.NOON)
                        assertTrue(readings.isNotEmpty())
                        assertTrue(readings.all { it.observedTime == null && it.key.isValid() })
                        if (clue !in listOf(ReadingClue.BEFORE_LITURGY, ReadingClue.EVENING_PRAYER))
                            assertEquals(1, ServiceMoments.forService(readings.first().kind).count { it.clue == clue })
                    }
                }
            }
            walk(START, emptySet())
            assertEquals(TempleScene.entries.toSet(), visited)
        }
    }

    @Test fun objectsRequireContextAndSilenceAloneCannotSelectMatins() {
        for (prior in WorshipKind.entries + listOf(null)) {
            val objects = TempleObservations.choices(PROCESSION, prior)
            assertEquals(listOf(CUP, CARRIED_BOOK, CENSER), objects.map { it.next })
            assertTrue(objects.all { it.clue == null })
            val sources = TempleObservations.choices(CARRIED_BOOK, prior)
            assertTrue(sources.any { it.next == GOSPEL_BOOK })
            assertTrue(sources.single { it.clue == ReadingClue.LITTLE_ENTRANCE }.label.contains("Приидите"))
            assertTrue(TempleObservations.choices(CENSER, prior).none { it.clue == ReadingClue.LITTLE_ENTRANCE })
            assertTrue(TempleObservations.choices(STILL, prior).any { it.next == READER })
        }
        for ((clue, next) in mapOf(ReadingClue.SIX_PSALMS to READER, ReadingClue.GOSPEL to GOSPEL_BOOK,
            ReadingClue.LITTLE_ENTRANCE to CARRIED_BOOK)) {
            assertEquals(next, TempleObservations.withoutWords(clue, "действие").next)
        }
    }

    @Test fun familiarPrayerIsAQuestionNotAnIdentification() {
        for (example in listOf("Отче наш" to PRAYER, "Господи, помилуй" to MERCY)) {
            val option = TempleObservations.choices(SONG, null).single { it.label.contains(example.first) }
            assertEquals(example.second, option.next)
            assertNull(option.clue)
        }
    }

    @Test fun anEveningPriorChangesOrderWithoutHidingTheChaliceOrTheBook() {
        val morning = TempleObservations.choices(START, WorshipKind.LITURGY)
        val evening = TempleObservations.choices(START, WorshipKind.VIGIL)
        assertEquals(morning.toSet(), evening.toSet())
        assertNotEquals(morning.first(), evening.first())
        assertEquals(setOf(ReadingClue.GREAT_ENTRANCE, ReadingClue.COMMUNION),
            TempleObservations.choices(CUP, WorshipKind.VIGIL).mapNotNull { it.clue }.toSet())
        assertEquals(setOf(ReadingClue.GOSPEL, ReadingClue.MATINS_GOSPEL),
            TempleObservations.choices(GOSPEL_BOOK, WorshipKind.LITURGY).mapNotNull { it.clue }.toSet())
    }

    @Test fun noKnowledgeOfServiceNamesIsNeededToDistinguishTheMorningReadings() {
        val prompts = TempleObservations.choices(VOICE, WorshipKind.LITURGY)
        assertEquals(MORNING, prompts.first().next)
        assertNull(prompts.first().clue)
        val answers = TempleObservations.choices(MORNING, WorshipKind.LITURGY)
        for ((words, kind) in listOf("правду мою" to WorshipKind.HOUR3, "спаси мя" to WorshipKind.HOUR6,
            "Благословенно Царство" to WorshipKind.LITURGY)) {
            val clue = requireNotNull(answers.single { it.label.contains(words) }.clue)
            val match = ServiceReadingSuggestions.recognize(clue, LocalDate.parse("2026-12-13"), LocalTime.of(9, 15)).single()
            assertEquals(kind, match.kind)
            assertNull(match.observedTime)
            assertEquals(clue, ServiceMoments.forService(kind).first().clue)
            assertTrue(ServiceMoments.forService(kind).first().cue.contains(words))
        }
    }

    @Test fun anOpeningRequiresContextEvenAfterTheFamiliarResponse() {
        assertNull(TempleObservations.choices(VOICE, null).single { it.next == MERCY }.clue)
        val option = TempleObservations.choices(MERCY, null).single { it.clue == ReadingClue.OPENING }
        assertTrue(option.label.contains("просят о мире"))
        assertTrue(option.label.contains("Благословенно Царство"))
    }
}
