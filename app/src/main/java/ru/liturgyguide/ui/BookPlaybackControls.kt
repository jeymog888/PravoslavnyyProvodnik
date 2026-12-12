package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.liturgyguide.service.book.BookAutoScroll

/** Compact mode drops the explanatory footer, never the tempo controls. */
internal fun useCompactPlayback(height: Dp, fontScale: Float) =
    height < 540.dp || (fontScale >= 1.5f && height < 680.dp)

/** Leave a custom slider setting intact except for the step the reader actually asked for. */
internal fun bookTempoStep(rate: Int, faster: Boolean) =
    (rate.coerceIn(BookAutoScroll.MIN_RATE, BookAutoScroll.MAX_RATE) + if (faster) 10 else -10)
        .coerceIn(BookAutoScroll.MIN_RATE, BookAutoScroll.MAX_RATE)

/** Do not offer a jump for a tremor or a tap. Compare with the original viewport so
 * the affordance's own height cannot toggle it on and off at the threshold. */
internal data class BookPausePoint(val index: Int, val offset: Int, val viewportHeight: Int) {
    fun movedTo(nextIndex: Int, nextOffset: Int): Boolean =
        nextIndex != index || kotlin.math.abs(nextOffset - offset) >= (viewportHeight / 3).coerceAtLeast(1)
}

@Composable
internal fun BookPauseReturn(onReturn: () -> Unit, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onReturn, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            .testTag("book_pause_return")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("К месту паузы")
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).testTag("book_pause_forget")) {
            Icon(Icons.Default.Close, "Скрыть возврат к паузе")
        }
    }
}

/** Kept above the controls so the pause target stays exactly where the thumb started. */
@Composable
internal fun BookPlaybackTempo(rate: Int, compact: Boolean, onStep: (Boolean) -> Unit) {
    val largeType = LocalDensity.current.fontScale >= 1.5f
    val inset = if (compact || largeType) 8.dp else 16.dp
    Row(Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(horizontal = inset),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalIconButton(onClick = { onStep(false) }, enabled = rate > BookAutoScroll.MIN_RATE,
            modifier = Modifier.size(48.dp).testTag("book_slower")) {
            Icon(Icons.Default.Remove, "Медленнее")
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$rate слов/мин", textAlign = TextAlign.Center, letterSpacing = 0.sp,
                style = if (largeType) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                modifier = Modifier.fillMaxWidth().testTag("book_tempo")
                    .semantics { stateDescription = "Темп прокрутки, $rate слов в минуту" })
            if (!compact && !largeType) Text("Касание текста ставит на паузу",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalIconButton(onClick = { onStep(true) }, enabled = rate < BookAutoScroll.MAX_RATE,
            modifier = Modifier.size(48.dp).testTag("book_faster")) {
            Icon(Icons.Default.Add, "Быстрее")
        }
    }
}
