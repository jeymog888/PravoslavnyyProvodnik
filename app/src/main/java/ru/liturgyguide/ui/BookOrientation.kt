package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.BookBlockKind
import ru.liturgyguide.model.BookChapter
import ru.liturgyguide.model.ServiceBook
import ru.liturgyguide.service.ReadingClue
import ru.liturgyguide.service.book.*

private val sourceWord = Regex("[\\p{L}\\p{N}\\p{M}]+")

/** UTF-16 bounds stay in the edition itself, including accents. Ellipses belong to the label only. */
internal fun bookOpeningWords(text: String, start: Int = 0): IntRange? {
    if (start !in text.indices) return null
    val words = sourceWord.findAll(text, start).take(7).takeWhile { it.range.last - start < 58 }.toList()
    if (words.size < 3) return null
    return words.first().range.first..words.last().range.last
}

private fun quotedOpening(text: String, words: IntRange): String {
    val more = sourceWord.find(text, words.last + 1) != null
    return "«" + text.substring(words).replace(Regex("\\s+"), " ") + if (more) "…»" else "»"
}

/** An explicit tap can open only a verified public place, never an approximate time in the book. */
internal data class BookWordShortcut(val clue: ReadingClue, val words: String, val location: BookLocatedSearchHit)

/** The same observable actions are used on arrival and inside a verified book. */
internal data class TempleSight(val clue: ReadingClue, val title: String, val icon: ImageVector)

internal val templeSights = listOf(
    TempleSight(ReadingClue.COMMUNION, "К Чаше подходят по одному", Icons.Default.Groups),
    TempleSight(ReadingClue.GREAT_ENTRANCE, "Несут Чашу и называют имена", Icons.AutoMirrored.Filled.DirectionsWalk),
    TempleSight(ReadingClue.MATINS_GOSPEL, "После чтения люди целуют книгу", Icons.Default.AutoStories),
    TempleSight(ReadingClue.SIX_PSALMS, "Стало темнее, один человек долго читает в тишине", Icons.Default.DarkMode),
    TempleSight(ReadingClue.GOSPEL, "Пели «Аллилуия», теперь читают из большой книги", Icons.Default.AutoStories),
    TempleSight(ReadingClue.LITTLE_ENTRANCE, "Закрытую книгу поднимают у центральных дверей", Icons.AutoMirrored.Filled.MenuBook)
)

/** The open edition must contain a single verified public target for the selected action. */
internal data class BookSight(val sight: TempleSight, val shortcut: BookWordShortcut)

internal fun bookSights(shortcuts: List<BookWordShortcut>): List<BookSight> = templeSights.mapNotNull { sight ->
    shortcuts.singleOrNull { it.clue == sight.clue }?.let { BookSight(sight, it) }
}

@Composable
internal fun BookSightChoices(service: String, choices: List<BookSight>, enabled: Boolean,
    onBack: () -> Unit, onSelect: (BookLocatedSearchHit) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("book_sights")
        .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("book_sights_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "К поиску по словам")
            }
            Text("Что вы видите?", Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall)
        }
        Text("В тексте службы «$service»",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        choices.forEach { (sight, link) ->
            ArrivalAction(sight.title, sight.icon, { onSelect(link.location) },
                modifier = Modifier.testTag("book_sight_${link.clue.name}").semantics { role = Role.Button },
                enabled = enabled, subtitle = link.location.hit.chapterTitle)
        }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .testTag("book_sights_words")) { Text("Вернуться к поиску по словам") }
    }
}

/** Both the arrival hint and in-book search must use offsets from the same public original. */
internal fun bookClueShortcut(book: ServiceBook, visibility: BookVisibilityScope, clue: ReadingClue,
    target: BookClueTarget): BookWordShortcut? {
    val chapter = book.chapters.singleOrNull { it.id == target.chapterId } ?: return null
    val block = chapter.blocks.singleOrNull { it.id == target.blockId } ?: return null
    if (visibility.isPrivate(block)) return null
    val span = bookOpeningWords(block.original, target.openingStart) ?: return null
    val hit = BookSearchHit(chapter.id, chapter.title, block.id, block.original.substring(span),
        BookReadingMode.ORIGINAL, span.first, span.last + 1)
    val location = BookLocatedSearchHit(book.key, book.contentHash, hit).validatedFor(book) ?: return null
    return BookWordShortcut(clue, quotedOpening(block.original, span), location)
}

internal fun bookWordShortcuts(book: ServiceBook): List<BookWordShortcut> {
    val visibility = BookVisibilityScope.of(book)
    val targets = ReadingClue.entries.mapNotNull { clue ->
        BookClueTarget.find(book, clue)?.let { bookClueShortcut(book, visibility, clue, it) }
    }.associateBy { it.location.hit.blockId }
    if (targets.isEmpty()) return emptyList()
    return buildList {
        for (chapter in book.chapters) for (block in chapter.blocks) {
            targets[block.id]?.let { add(it) }
        }
    }
}

@Composable
internal fun BookWordShortcutRow(item: BookWordShortcut, enabled: Boolean, onSelect: () -> Unit) {
    Surface(onClick = onSelect, enabled = enabled, shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("book_shortcut_${item.clue.name}").semantics { role = Role.Button }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.words, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif))
                Text(item.location.hit.chapterTitle, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp))
        }
    }
}

/** A worshipper can recognise the words even without knowing the name of the section. */
@Composable
internal fun BookOrderEntry(chapter: BookChapter, title: String, index: Int, isCurrent: Boolean,
    visibility: BookVisibilityScope, clue: BookClueTarget?, onSelect: () -> Unit) {
    val opening = remember(chapter, visibility) {
        chapter.blocks.firstNotNullOfOrNull { block ->
            if (visibility.isPrivate(block) ||
                (block.kind != BookBlockKind.PRAYER && block.kind != BookBlockKind.SCRIPTURE)) null
            else bookOpeningWords(block.original)?.let { quotedOpening(block.original, it) }
        }
    }
    val hint = when {
        chapter.id == clue?.chapterId -> clue.explanation
        opening != null -> opening
        chapter.blocks.all(visibility::isPrivate) -> "Алтарный текст"
        else -> null
    }
    Surface(onClick = onSelect, modifier = Modifier.fillMaxWidth().testTag("book_order_item_${chapter.id}")
        .semantics { selected = isCurrent }, shape = MaterialTheme.shapes.medium,
        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else Color.Transparent) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isCurrent) Icon(Icons.Default.Check, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            else Text("${index + 1}", Modifier.widthIn(min = 24.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isCurrent) Text("${index + 1} · Вы здесь", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                Text(title, Modifier.testTag("book_order_title_${chapter.id}"), style = MaterialTheme.typography.titleSmall)
                if (hint != null) Text(hint, modifier = Modifier.testTag("book_order_cue_${chapter.id}"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun BookReturnToPlace(enabled: Boolean, compact: Boolean, onReturn: () -> Unit, onDismiss: () -> Unit) {
    Surface(Modifier.widthIn(max = GuideMetrics.readingWidth).fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onReturn, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                .testTag("book_jump_return"), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, if (compact) "К прежнему месту в тексте" else null,
                    Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (compact) "Вернуться" else "К прежнему месту", Modifier.weight(1f))
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).testTag("book_jump_dismiss")) {
                Icon(Icons.Default.Close, "Скрыть возврат к прежнему месту",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
