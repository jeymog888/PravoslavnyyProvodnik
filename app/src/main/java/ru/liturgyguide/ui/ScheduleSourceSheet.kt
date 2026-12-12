package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.liturgyguide.service.schedule.ScheduleUrl

internal const val CHURCH_LINK_LIMIT = 2_048
internal const val CHURCH_LINK_TOO_LONG =
    "Ссылка длиннее $CHURCH_LINK_LIMIT символов. Вставьте короткую ссылку на сайт храма."

// Keep one overflow character so a pasted URL cannot silently become a valid shorter URL.
// Check the draft length before ScheduleUrl trims whitespace, including after state restoration.
internal fun String.churchLinkDraft(): String = take(CHURCH_LINK_LIMIT + 1)

@Composable
internal fun ClearChurchLink(onClear: () -> Unit) {
    IconButton(onClick = onClear, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Default.Close, "Очистить ссылку")
    }
}

private class ScheduleSourceSession {
    var active by mutableStateOf(true)
    fun close() { active = false }
}

/** One short editor for both entry screens. Its draft belongs to the displayed church. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleSourceSheet(churchId: String, churchName: String, initialUrl: String,
    loading: Boolean, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var input by rememberSaveable(churchId) { mutableStateOf(initialUrl.churchLinkDraft()) }
    var invalid by rememberSaveable(churchId) { mutableStateOf(false) }
    val tooLong = input.length > CHURCH_LINK_LIMIT
    val hasError = tooLong || invalid
    // This permission belongs to this mounted editor, not to the saved draft or church ID.
    // Cancel, disposal and a valid submission all consume it before invoking the parent.
    val session = remember(churchId) { ScheduleSourceSession() }
    DisposableEffect(session) { onDispose { session.close() } }
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberLazyListState()
    // At 200% the action and the field can be several viewports apart.
    // Keep an invalid paste or rejected submission next to its explanation.
    LaunchedEffect(hasError) {
        if (hasError) {
            val layout = list.layoutInfo
            val field = layout.visibleItemsInfo.firstOrNull { it.key == "link" }
            if (field == null || field.offset < layout.viewportStartOffset ||
                field.offset + field.size > layout.viewportEndOffset) list.scrollToItem(2)
        }
    }
    val submit = {
        if (session.active) {
            val normalized = input.takeIf { it.length <= CHURCH_LINK_LIMIT }?.let(ScheduleUrl::publicSource)
            if (normalized == null) invalid = true else {
                session.close()
                keyboard?.hide()
                onSubmit(normalized)
            }
        }
    }
    val dismiss = {
        if (session.active) {
            session.close()
            keyboard?.hide()
            onDismiss()
        }
    }
    GuideModalSheet(dismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp).imePadding().testTag("schedule_source_content"), state = list,
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item { Text("Сайт храма", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() }) }
            item { Text(churchName, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag("schedule_source_church")) }
            item(key = "link") {
                OutlinedTextField(value = input, onValueChange = { input = it.churchLinkDraft(); invalid = false },
                    label = { Text("Ссылка") }, placeholder = { Text("https://") }, singleLine = true,
                    shape = MaterialTheme.shapes.medium, isError = hasError,
                    trailingIcon = if (tooLong) {
                        { ClearChurchLink { input = ""; invalid = false } }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    supportingText = {
                        if (hasError) Text(if (tooLong) CHURCH_LINK_TOO_LONG else "Укажите открытый адрес сайта с https:// или http://",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        else Text(if (loading) "Проверим эту ссылку вместо автоматического поиска"
                            else "Вставьте ссылку на сайт или расписание этого храма.")
                    },
                    modifier = Modifier.fillMaxWidth().testTag("schedule_website_input"))
            }
            item {
                Button(onClick = submit, enabled = session.active && !hasError, shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save_schedule_website")) {
                    Text("Проверить расписание")
                }
            }
            item {
                TextButton(onClick = dismiss,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cancel_schedule_website")) {
                    Text("Отмена")
                }
            }
        }
    }
}
