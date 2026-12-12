package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import ru.liturgyguide.service.ServiceWords

/** Explain the expression in place. The underlying sheet keeps its step, scroll and reading position. */
@Composable
internal fun ServiceText(
    text: String, modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified
) {
    val words = remember(text) { ServiceWords.inText(text) }
    if (words.isEmpty()) {
        Text(text, modifier, style = style, color = color)
        return
    }
    var selected by rememberSaveable(text) { mutableStateOf<String?>(null) }
    val ink = MaterialTheme.colorScheme.primary
    val focused = MaterialTheme.colorScheme.primaryContainer
    val annotated = remember(text, words, ink, focused) {
        buildAnnotatedString {
            append(text)
            val styles = TextLinkStyles(
                style = SpanStyle(color = ink, textDecoration = TextDecoration.Underline),
                focusedStyle = SpanStyle(background = focused),
                pressedStyle = SpanStyle(background = focused)
            )
            for (word in words) {
                addLink(LinkAnnotation.Clickable(word.label, styles) { selected = word.label },
                    word.range.first, word.range.last + 1)
            }
        }
    }
    Text(annotated, modifier, style = style, color = color)
    words.firstOrNull { it.label == selected }?.let { word ->
        val density = LocalDensity.current
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { CompositionLocalProvider(LocalDensity provides density) {
                Text(word.label, Modifier.testTag("word_title").semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall)
            } },
            text = { CompositionLocalProvider(LocalDensity provides density) {
                Text(word.meaning, Modifier.verticalScroll(rememberScrollState()).testTag("word_meaning"),
                    style = MaterialTheme.typography.bodyLarge)
            } },
            confirmButton = {
                TextButton(onClick = { selected = null }, modifier = Modifier.heightIn(min = 48.dp).testTag("word_close")) {
                    CompositionLocalProvider(LocalDensity provides density) { Text("К тексту") }
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}
