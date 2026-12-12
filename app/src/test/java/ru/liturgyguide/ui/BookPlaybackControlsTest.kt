package ru.liturgyguide.ui

import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.service.book.BookAutoScroll

class BookPlaybackControlsTest {
    @Test fun liveTempoChangesPreserveFineTuningAndStayInsideThePlaybackRange() {
        val min = BookAutoScroll.MIN_RATE
        val max = BookAutoScroll.MAX_RATE
        for (rate in min..max) {
            assertEquals((rate - 10).coerceAtLeast(min), bookTempoStep(rate, false))
            assertEquals((rate + 10).coerceAtMost(max), bookTempoStep(rate, true))
        }
        assertEquals(167, bookTempoStep(bookTempoStep(167, true), false))
        assertEquals(max, bookTempoStep(Int.MAX_VALUE, true))
        assertEquals(min, bookTempoStep(Int.MIN_VALUE, false))
    }

    @Test fun pauseIsAvailableAfterLeavingTheParagraphOrMovingThroughALongPrayer() {
        val paused = BookPausePoint(3, 900, 600)
        assertFalse(paused.movedTo(3, 900))
        assertFalse(paused.movedTo(3, 1099))
        assertTrue(paused.movedTo(3, 1100))
        assertTrue(paused.movedTo(3, 700))
        assertTrue(paused.movedTo(2, 900))
        assertTrue(paused.movedTo(4, 900))
        assertFalse(BookPausePoint(0, 0, 0).movedTo(0, 0))
    }
}
