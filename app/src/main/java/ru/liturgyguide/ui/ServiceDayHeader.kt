package ru.liturgyguide.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Church
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.service.schedule.InternetScheduleState
import ru.liturgyguide.service.schedule.ScheduleEntityIdentity
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun ServiceMasthead(today: LocalDate, onToggleDark: (() -> Unit)? = null) {
    val ink = MaterialTheme.colorScheme.primary
    val accent = MaterialTheme.colorScheme.secondary
    val enlarged = LocalDensity.current.fontScale >= 1.65f
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!enlarged) Canvas(Modifier.size(24.dp, 32.dp)) {
            drawOval(ink, topLeft = Offset(1.dp.toPx(), 2.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(size.width - 2.dp.toPx(), size.height - 4.dp.toPx()),
                style = Stroke(2.2.dp.toPx()))
            drawLine(accent, center.copy(x = 7.dp.toPx()), center.copy(x = size.width - 7.dp.toPx()),
                strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
        }
        Text("Феория", modifier = Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
            color = ink)
        if (LocalDensity.current.fontScale < 1.25f &&
            androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 360) {
            Text(today.format(DateTimeFormatter.ofPattern("EEE, d MMMM", Locale.forLanguageTag("ru"))),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (onToggleDark != null) {
            val night = MaterialTheme.colorScheme.background.luminance() < .5f
            IconButton(onClick = onToggleDark, modifier = Modifier.testTag("today_toggle_dark")) {
                Icon(if (night) Icons.Default.LightMode else Icons.Default.DarkMode,
                    if (night) "Включить светлый экран" else "Включить тёмный экран", tint = ink)
            }
        }
    }
}

@Composable
internal fun SelectedChurchRow(church: Parish, tag: String, onChange: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth().testTag(tag), color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium) {
        Surface(onClick = onChange, color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).testTag("change_church")
                .semantics { onClick(label = "Сменить храм", action = null) }) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (LocalDensity.current.fontScale < 1.4f &&
                    androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 360) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = CircleShape) {
                        Icon(Icons.Outlined.Church, null, Modifier.padding(10.dp).size(22.dp),
                            tint = MaterialTheme.colorScheme.secondary)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(church.shortName.ifBlank { church.name }, style = MaterialTheme.typography.titleSmall)
                    churchAddressLine(church).takeIf { it.isNotBlank() }?.let {
                        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Icon(Icons.Default.SwapHoriz, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ServiceDays(today: LocalDate, selected: LocalDate, tag: String, interact: () -> Boolean,
    church: Parish? = null, state: InternetScheduleState? = null, now: Instant? = null,
    onOpenService: ((ParishService) -> Unit)? = null, choose: (LocalDate) -> Unit) {
    val identity = remember(church) { church?.let(ScheduleEntityIdentity::fingerprint) }
    val owner = "$identity|$selected"
    var openedBy by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    val activeOwner by rememberUpdatedState(owner)
    val currentChoose by rememberUpdatedState(choose)
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val scale = LocalDensity.current.fontScale
    val showLabel = church != null
    val spaceForIcon = config.screenWidthDp >= 360 && scale <= 1.1f
    val tomorrow = today.plusDays(1)
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(today, tomorrow).forEach { day ->
            val active = day == selected
            GuideTab(active, { if (interact()) choose(day) },
                Modifier.testTag(tag + if (day == today) "_today" else "_tomorrow")) {
                Box(Modifier.padding(horizontal = if (showLabel) 12.dp else 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(if (day == today) "Сегодня" else "Завтра", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        val custom = selected != today && selected != tomorrow
        Surface(onClick = { if (activeOwner == owner && interact()) openedBy = owner }, shape = MaterialTheme.shapes.small,
            color = if (custom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
            contentColor = if (custom) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
            modifier = Modifier.sizeIn(minWidth = GuideMetrics.target, minHeight = GuideMetrics.target)
                .semantics {
                    this.selected = custom
                    if (custom || showLabel) onClick(label = "Выбрать дату", action = null)
                }.testTag("${tag}_calendar")) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (custom || !showLabel || spaceForIcon)
                    Icon(Icons.Default.CalendarMonth, if (custom || showLabel) null else "Выбрать дату", Modifier.size(22.dp))
                if (custom) {
                    val format = if (selected.year == today.year) readingDateFormat
                        else DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru"))
                    Text(selected.format(format), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
                } else if (showLabel) Text("Календарь", Modifier.padding(start = if (spaceForIcon) 8.dp else 0.dp),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (openedBy == owner) {
        val dismiss = { openedBy = null }
        val confirm: (LocalDate) -> Unit = { date ->
            if (openedBy == owner && activeOwner == owner) {
                dismiss()
                currentChoose(date)
            }
        }
        if (church != null && now != null) {
            ParishCalendarSheet(church, state, now, selected, interact, onOpenService, dismiss, confirm)
        } else ManualDatePicker(selected, dismiss, choose = confirm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManualDatePicker(selected: LocalDate, dismiss: () -> Unit, confirmText: String = "Выбрать",
    choose: (LocalDate) -> Unit) {
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = selected.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = parishCalendarYears,
        initialDisplayMode = if (LocalDensity.current.fontScale >= 1.4f) DisplayMode.Input else DisplayMode.Picker)
    DatePickerDialog(onDismissRequest = dismiss,
        confirmButton = {
            TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                picker.selectedDateMillis?.let { millis ->
                    choose(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                }
            }, modifier = Modifier.testTag("calendar_manual_confirm")) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = dismiss, modifier = Modifier.testTag("calendar_manual_cancel")) { Text("Отмена") }
        }) {
        DatePicker(picker, title = null, headline = null)
    }
}
