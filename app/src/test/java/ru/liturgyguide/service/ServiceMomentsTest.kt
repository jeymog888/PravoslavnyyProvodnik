package ru.liturgyguide.service

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.model.WorshipKind.*

class ServiceMomentsTest {
    @Test fun everyServiceHasAReadableOutlineAndSafeFallback() {
        for (kind in WorshipKind.entries) {
            val steps = ServiceMoments.forService(kind)
            assertTrue(steps.size >= 2)
            assertEquals(steps.size, steps.map { it.name }.distinct().size)
            assertTrue(steps.all { it.cue.isNotBlank() && it.meaning.isNotBlank() })
            assertEquals(0, ServiceMoments.start(kind, null))
        }
        assertEquals(0, ServiceMoments.start(VESPERS, ReadingClue.COMMUNION))
    }

    @Test fun explicitCluesLeadToTheCorrectPartEvenInTheMiddleOfAVigil() {
        for ((kind, clue) in listOf(LITURGY to ReadingClue.COMMUNION, LITURGY to ReadingClue.CHERUBIC,
            LITURGY to ReadingClue.CREED, VESPERS to ReadingClue.QUIET_LIGHT, MATINS to ReadingClue.SIX_PSALMS,
            VIGIL to ReadingClue.SIX_PSALMS, VIGIL to ReadingClue.QUIET_LIGHT)) {
            val steps = ServiceMoments.forService(kind)
            assertEquals(steps.single { it.clue == clue }, steps[ServiceMoments.start(kind, clue)])
        }
        assertEquals("Великий вход", ServiceMoments.forService(LITURGY)[ServiceMoments.start(LITURGY, ReadingClue.CHERUBIC) + 1].name)
    }
}
