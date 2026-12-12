package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.liturgyguide.service.book.BookMeaningContent
import ru.liturgyguide.service.book.BookMeaningCueKind

/** The modal's scroll is independent of the mounted book, including its inter-paragraph gaps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookMeaningSheet(content: BookMeaningContent, textSize: Int,
    onDismiss: () -> Unit, onOpenUrl: (String) -> Unit) {
    GuideModalSheet(onDismiss) {
        BookMeaningPanel(content, textSize, onDismiss, onOpenUrl)
    }
}

@Composable
internal fun BookMeaningPanel(content: BookMeaningContent, textSize: Int,
    onDismiss: () -> Unit, onOpenUrl: (String) -> Unit) {
    var expanded by rememberSaveable(content.position) { mutableStateOf(false) }
    var fullExcerpt by rememberSaveable(content.position) { mutableStateOf(false) }
    val body = MaterialTheme.typography.bodyLarge.copy(fontSize = (19 + textSize * 2).sp,
        lineHeight = (29 + textSize * 3).sp)
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().heightIn(max = LocalConfiguration.current.screenHeightDp.dp * .9f)
        .testTag("book_meaning_sheet").semantics { paneTitle = "Об этой части службы" }) {
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scroll)
            .padding(horizontal = 24.dp).padding(bottom = 24.dp).testTag("book_meaning_content"),
            verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (content.privateText) Text("О тихой молитве",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(content.chapterTitle, style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.testTag("book_meaning_title").semantics { heading() })
                Text("Объяснение Феории", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content.brief?.let { brief ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Что происходит", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    ServiceText(brief.whatHappens, style = body, modifier = Modifier.testTag("book_meaning_what"))
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Зачем", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    ServiceText(brief.why, style = body, modifier = Modifier.testTag("book_meaning_why"))
                }
                brief.cue?.let { cue ->
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(when (cue.kind) {
                            BookMeaningCueKind.HEAR -> "Можно услышать"
                            BookMeaningCueKind.SEE -> "Можно увидеть"
                            BookMeaningCueKind.QUIET -> "Может звучать тихо"
                        }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                        ServiceText(cue.text, style = body, modifier = Modifier.testTag("book_meaning_cue"))
                    }
                }
                OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .testTag("book_meaning_more").semantics { stateDescription = if (expanded) "Развернуто" else "Свернуто" }) {
                    Text(if (expanded) "Свернуть" else "Подробнее", Modifier.weight(1f))
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
            }
            if (content.brief == null || expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ServiceText(content.detail.takeIf { it.isNotBlank() } ?: "Для этой части пока нет пояснения",
                    style = body, modifier = Modifier.testTag("book_meaning_detail"))
                content.brief?.let { brief ->
                    TextButton(onClick = { onOpenUrl(brief.sourceUrl) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("book_meaning_source")) { Text("Источник пояснения") }
                }
            }
            content.excerpt?.let { excerpt ->
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface) {
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
                        // Measure the collapsed excerpt at its actual width and font scale, including
                        // when expanded. Reflow can make the toggle unnecessary in either direction.
                        val style = MaterialTheme.typography.bodyMedium
                        val more = rememberTextMeasurer().measure(AnnotatedString(excerpt), style = style,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, constraints = constraints).hasVisualOverflow
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Из открытого текста", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })
                            if (fullExcerpt || !more) ServiceText(excerpt, Modifier.testTag("book_meaning_excerpt"),
                                style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else Text(excerpt, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("book_meaning_excerpt"))
                            if (more) TextButton(onClick = { fullExcerpt = !fullExcerpt },
                                modifier = Modifier.heightIn(min = GuideMetrics.target)
                                    .testTag("book_meaning_excerpt_toggle").semantics {
                                        stateDescription = if (fullExcerpt) "Развернуто" else "Свернуто"
                                    }) { Text(if (fullExcerpt) "Свернуть фрагмент" else "Показать весь фрагмент") }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)
            .heightIn(min = 48.dp).testTag("book_meaning_close")) { Text("К тексту") }
    }
}
