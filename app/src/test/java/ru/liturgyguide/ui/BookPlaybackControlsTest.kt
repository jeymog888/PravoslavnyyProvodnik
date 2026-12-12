package ru.liturgyguide.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test
import ru.liturgyguide.service.book.BookAutoScroll

class BookPlaybackControlsTest {
    @Test fun compactPlaybackUsesTheActualWindowHeightAndTextScale() {
        assertTrue(useCompactPlayback(419.dp, 1f))
        assertTrue(useCompactPlayback(420.dp, 2f))
        assertTrue(useCompactPlayback(539.dp, 1f))
        assertFalse(useCompactPlayback(540.dp, 1f))
        assertTrue(useCompactPlayback(540.dp, 1.5f))
        assertTrue(useCompactPlayback(679.dp, 2f))
        assertFalse(useCompactPlayback(680.dp, 2f))
    }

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
