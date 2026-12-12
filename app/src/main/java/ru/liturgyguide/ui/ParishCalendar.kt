package ru.liturgyguide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.service.ScheduleTime
import ru.liturgyguide.service.schedule.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val parishCalendarYears = 1900..2199
private val russian = Locale.forLanguageTag("ru")
private val monthFormat = DateTimeFormatter.ofPattern("LLLL uuuu", russian)
private val dateFormat = DateTimeFormatter.ofPattern("d MMMM uuuu", russian)
private val shortDateFormat = DateTimeFormatter.ofPattern("d MMMM", russian)
private val dayFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", russian)
private val spokenDateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu", russian)
private val savedFormat = DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm", russian)
private fun String.caption() = replaceFirstChar { it.titlecase(russian) }
private fun LocalDate.label(today: LocalDate) = format(if (year == today.year) shortDateFormat else dateFormat)

/** The first column is Monday. Padding cells have no semantics or action. */
internal fun calendarWeeks(month: YearMonth): List<List<LocalDate?>> {
    val offset = month.atDay(1).dayOfWeek.value - 1
    val slots = ((offset + month.lengthOfMonth() + 6) / 7) * 7
    return List(slots) { index ->
        (index - offset + 1).takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
    }.chunked(7)
}

/** A date marker and its rows both come from a single immutable edition. No predictions,
 * unverified weekly times, personal choices or neighbouring publications enter this index. */
internal data class ParishCalendar(
    val owner: String, val today: LocalDate, val edition: ScheduleAgenda?,
    val days: List<AgendaDay>, val note: String?, val bundledSource: String? = null
) {
    val byDate = days.associateBy { it.date }
    fun nearest(day: LocalDate): AgendaDay? = days.firstOrNull { it.date > day } ?: days.lastOrNull { it.date < day }
    fun permits(current: ParishCalendar, day: LocalDate, service: ParishService): Boolean =
        this == current && byDate[day]?.entries?.contains(service) == true &&
            (edition == null || edition.permits(current.edition, service))
}

internal fun parishCalendar(church: Parish, state: InternetScheduleState?, now: Instant): ParishCalendar {
    val zone = runCatching { ZoneId.of(church.timezone) }.getOrNull()
    val today = now.atZone(zone ?: ZoneOffset.UTC).toLocalDate()
    val owner = ScheduleEntityIdentity.fingerprint(church)
    fun empty(note: String) = ParishCalendar(owner, today, null, emptyList(), note)
    if (zone == null || (state != null && state.parishId != church.id) ||
        state?.publicationRejected == true || state?.sourceNeedsVerification == true ||
        state?.siteBinding?.let { it.selectedIdentity != owner } == true)
        return empty("Уточните время в храме. Прежние данные пока нельзя подтвердить.")
    if (state?.publication != null) {
        val edition = scheduleAgenda(church, state, now)
            ?: return empty("Нет подтверждённых записей на ближайшие дни.")
        val note = listOfNotNull(
            if (edition.saved) {
                val fetched = Instant.parse(edition.publication.fetchedAt).atZone(zone).format(savedFormat)
                "Сохранено $fetched. Проверьте изменения."
            } else null,
            "В расписании есть изменения.".takeIf { state.sourceHasWithdrawals },
            "Год не указан. Сверьте дату с храмом.".takeIf { edition.publication.yearInferred },
            "Часть записей не удалось прочитать.".takeIf { edition.publication.knownPartial }
        ).joinToString(" ").ifBlank { null }
        return ParishCalendar(owner, today, edition, edition.days.filter { it.date.year in parishCalendarYears }, note)
    }
    // A built-in dated schedule is a separate, limited edition. Never use it to plug gaps
    // in the online edition or to restore an entry that the publisher may have withdrawn.
    if (state?.sourceHasWithdrawals == true || state != null && state.sourceChangeBlock != ScheduleSourceChangeBlock.NONE)
        return empty("В расписании есть изменения. Уточните время в храме.")
    val from = ScheduleTime.date(church.scheduleValidFrom)
    val until = ScheduleTime.date(church.scheduleValidUntil)
    val days = if (from == null || until == null) emptyList() else church.schedule.mapNotNull { service ->
        val date = ScheduleTime.date(service.date)?.takeIf { it.year in parishCalendarYears &&
            it >= today && it in from..until } ?: return@mapNotNull null
        val time = ScheduleTime.publishedTime(service.time) ?: return@mapNotNull null
        if (service.title.isBlank() || service.title.any(Char::isISOControl) || service.kind.isBlank() ||
            ScheduleTime.instant(date, time, zone) == null) return@mapNotNull null
        date to service
    }.groupBy({ it.first }, { it.second }).toSortedMap().map { (date, entries) ->
        AgendaDay(date, entries.distinct().sortedBy { ScheduleTime.publishedTime(it.time) })
    }
    if (days.isEmpty()) return empty(if (state?.loading == true) "Ищем расписание храма." else
        "Расписание пока не найдено. Время можно уточнить в храме.")
    return ParishCalendar(owner, today, null, days,
        church.scheduleNote.ifBlank { "Сохранённое расписание. Перед поездкой уточните время в храме." }, church.sourceUrl)
}

private fun entryCount(count: Int): String = when {
    count % 100 in 11..14 -> "$count записей"
    count % 10 == 1 -> "$count запись"
    count % 10 in 2..4 -> "$count записи"
    else -> "$count записей"
}

@Composable
internal fun ParishCalendarSheet(church: Parish, state: InternetScheduleState?, now: Instant, selected: LocalDate,
    interact: () -> Boolean, onOpenService: ((ParishService) -> Unit)?, dismiss: () -> Unit, choose: (LocalDate) -> Unit) {
    val zone = remember(church.timezone) { runCatching { ZoneId.of(church.timezone) }.getOrNull() }
    val today = zone?.let { now.atZone(it).toLocalDate() }
    val current = remember(church, state, today, state?.publication?.isFresh(now),
        state?.publication?.events?.toList(), church.schedule.toList()) { parishCalendar(church, state, now) }
    var shown by remember(current.owner) { mutableStateOf(current) }
    val displayed = shown
    val changed = displayed != current
    var manual by rememberSaveable { mutableStateOf(false) }
    var preview by rememberSaveable { mutableStateOf(selected.toString()) }
    val day = ScheduleTime.date(preview)?.takeIf { it.year in parishCalendarYears } ?: selected
    val list = rememberLazyListState()
    var accepting by remember { mutableStateOf(true) }
    // Returning to the same date must not revive an old press. Change the token on each
    // preview, including picker round-trips, before Compose can deliver the next event.
    var revision by remember { mutableIntStateOf(0) }
    val view = revision
    val latest by rememberUpdatedState(current)
    fun activePreview() = accepting && view == revision && !manual && preview == day.toString() &&
        displayed == shown && displayed == latest
    DisposableEffect(Unit) { onDispose { accepting = false } }
    // Disposal is a frame too late for two queued taps. Revoke the sheet before calling
    // the parent, including Back, swipe dismissal, date selection and opening a book.
    fun finish(action: () -> Unit) {
        if (!accepting) return
        accepting = false
        action()
    }
    fun close() = finish(dismiss)
    fun inspect(date: LocalDate) {
        if (activePreview() && date.year in parishCalendarYears) {
            revision++
            preview = date.toString()
            list.requestScrollToItem(0)
        }
    }
    fun showPicker() {
        if (activePreview()) {
            revision++
            manual = true
        }
    }
    fun leavePicker(date: LocalDate?) {
        if (!accepting || !manual || view != revision) return
        manual = false
        if (date != null) inspect(date)
        else revision++
    }
    // Invoking interact can expire the automatic source-search callbacks. Recheck both the
    // occurrence and the viewed date before handing off the original service to the reader.
    val actual by rememberUpdatedState(newValue = { parishCalendar(church, state, now) })
    val currentInteraction by rememberUpdatedState(interact)
    val currentOpen by rememberUpdatedState(onOpenService)
    val open: ((ParishService) -> Unit)? = if (onOpenService == null) null else { event ->
        fun permitted() = activePreview() && displayed.permits(actual(), day, event)
        if (permitted() && currentInteraction() && permitted()) currentOpen?.let { read ->
            finish {
                dismiss()
                read(event)
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val large = LocalDensity.current.fontScale >= 1.4f
    GuideModalSheet(::close) {
        BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(.94f).testTag("parish_calendar")
            .semantics { paneTitle = "Календарь служб" }) {
            // Reserve a physical 48 dp for each day, plus margins. In a short or narrow
            // window, the same dates are available as rows and day-by-day controls.
            val grid = !large && maxWidth >= 360.dp && maxHeight >= 560.dp
            val inset = if (grid && maxWidth < 376.dp) 8.dp else 16.dp
            val entries = displayed.byDate[day]?.entries.orEmpty()
            val adjacent = if (entries.isEmpty()) displayed.nearest(day) else null
            val otherDays = if (grid) emptyList() else displayed.days.filterNot {
                it.date == day || it.date == adjacent?.date
            }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Календарь", Modifier.weight(1f).semantics { heading() },
                        style = if (large) MaterialTheme.typography.titleSmall else MaterialTheme.typography.headlineSmall)
                    if (large) IconButton(onClick = { inspect(displayed.today) }, enabled = !changed,
                        modifier = Modifier.testTag("calendar_today")) {
                        Icon(Icons.Default.Today, "Сегодня")
                    } else TextButton(onClick = { inspect(displayed.today) }, enabled = !changed,
                        modifier = Modifier.testTag("calendar_today")) {
                        Text("Сегодня")
                    }
                    IconButton(onClick = ::close, modifier = Modifier.size(48.dp).testTag("calendar_close")) {
                        Icon(Icons.Default.Close, "Закрыть календарь")
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("calendar_content"), state = list,
                    contentPadding = PaddingValues(start = inset, end = inset, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item("parish") {
                        Text(church.shortName.ifBlank { church.name }, Modifier.padding(horizontal = 4.dp),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    if (changed) {
                        item("changed") {
                            Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Расписание изменилось", style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.testTag("calendar_changed").semantics { liveRegion = LiveRegionMode.Polite })
                                Button(onClick = {
                                    if (accepting && !manual && view == revision && current == latest) {
                                        revision++
                                        shown = current
                                        list.requestScrollToItem(0)
                                    }
                                },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("calendar_reload")) {
                                    Text("Показать изменения")
                                }
                            }
                        }
                    } else {
                        if (grid) item("month") {
                            CalendarMonth(displayed, day, ::inspect, onManual = ::showPicker)
                        }
                        item("day") {
                            CalendarNavigator(day, month = false, onChange = ::inspect,
                                onManual = ::showPicker, standaloneDay = !grid)
                        }
                        if (displayed.note != null) item("notice") {
                            Surface(color = colors.secondaryContainer, shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().testTag("calendar_notice")) {
                                Text(displayed.note, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (entries.isNotEmpty()) {
                            item("zone") {
                                Text("По местному времени храма", style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant)
                            }
                            items(entries, key = { agendaServiceTag(it) }) { service ->
                                key(view) { ScheduleServiceRow(service, "calendar_" + agendaServiceTag(service), true, open) }
                            }
                        } else {
                            if (displayed.days.isNotEmpty()) item("gap") {
                                Text("На эту дату нет записей. Это не значит, что служб не будет.",
                                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("calendar_gap"))
                            }
                            adjacent?.let { next ->
                                item("nearest") {
                                    val entry = if (next.date > day) next.entries.first() else next.entries.last()
                                    // A partial publication proves this row, not that it is the next service.
                                    key(view) {
                                        CalendarPreviewLink("Посмотреть " + next.date.label(displayed.today),
                                            entry.time + " · " + (serviceKindTitle(entry.title) ?: entry.title),
                                            Modifier.testTag("calendar_nearest")) {
                                            if (activePreview() && displayed.permits(actual(), next.date, entry))
                                                inspect(next.date)
                                        }
                                    }
                                }
                            }
                        }
                        item("select") {
                            key(view) {
                                OutlinedButton(onClick = {
                                    if (activePreview() && displayed == actual()) finish { choose(day) }
                                }, shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("calendar_apply")) {
                                    Text("Выбрать " + day.label(displayed.today), textAlign = TextAlign.Center)
                                }
                            }
                        }
                        if (otherDays.isNotEmpty()) {
                            item("listTitle") {
                                Text("Другие дни с расписанием", style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(top = 8.dp).semantics { heading() })
                            }
                            items(otherDays, key = { it.date.toString() }) { entry ->
                                CalendarPreviewLink(entry.date.format(dayFormat).caption() +
                                    if (entry.date.year != displayed.today.year) " ${entry.date.year}" else "",
                                    entryCount(entry.entries.size), Modifier.testTag("calendar_day_${entry.date}")) {
                                    inspect(entry.date)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (manual) ManualDatePicker(day, { leavePicker(null) }, confirmText = "Посмотреть") { leavePicker(it) }
    }
}

@Composable
private fun CalendarPreviewLink(title: String, detail: String, modifier: Modifier, inspect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = inspect, shape = MaterialTheme.shapes.small, color = colors.surface,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).semantics {
            role = Role.Button
            onClick(label = "Посмотреть день в календаре", action = null)
        }) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.primary)
                // Only the preview may be abbreviated. The target day has the full source line.
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = colors.primary)
        }
    }
}

@Composable
private fun CalendarNavigator(day: LocalDate, month: Boolean, onChange: (LocalDate) -> Unit,
    onManual: () -> Unit, standaloneDay: Boolean = false) {
    val previous = if (month) day.minusMonths(1) else day.minusDays(1)
    val next = if (month) day.plusMonths(1) else day.plusDays(1)
    val unit = if (month) "месяц" else "день"
    val tag = if (month) "month" else "day"
    val large = LocalDensity.current.fontScale >= 1.4f
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(previous) }, enabled = previous.year in parishCalendarYears,
            modifier = Modifier.size(48.dp).testTag("calendar_prev_$tag")) {
            Icon(Icons.Default.ChevronLeft, "Предыдущий $unit")
        }
        Surface(onClick = onManual, shape = MaterialTheme.shapes.small,
            color = if (month) Color.Transparent else MaterialTheme.colorScheme.primaryContainer,
            contentColor = if (month) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("calendar_$tag")
                .semantics { onClick(label = "Ввести дату для просмотра", action = null) }) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                val label = when {
                    month -> day.format(monthFormat).caption()
                    large || standaloneDay -> day.format(spokenDateFormat).caption()
                    else -> day.format(dayFormat).caption()
                }
                Text(label, Modifier.weight(1f, fill = false).semantics {
                    heading()
                    if (!month) liveRegion = LiveRegionMode.Polite
                }, textAlign = TextAlign.Center,
                    style = if (large) MaterialTheme.typography.bodyMedium else if (month)
                        MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall)
                Icon(Icons.Default.ArrowDropDown, null, Modifier.size(20.dp))
            }
        }
        IconButton(onClick = { onChange(next) }, enabled = next.year in parishCalendarYears,
            modifier = Modifier.size(48.dp).testTag("calendar_next_$tag")) {
            Icon(Icons.Default.ChevronRight, "Следующий $unit")
        }
    }
}

@Composable
private fun CalendarMonth(calendar: ParishCalendar, selected: LocalDate, onChange: (LocalDate) -> Unit,
    onManual: () -> Unit) {
    val month = YearMonth.from(selected)
    val weeks = remember(month) { calendarWeeks(month) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().testTag("calendar_grid")) {
        CalendarNavigator(selected, month = true, onChange = onChange, onManual = onManual)
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clearAndSetSemantics {}) {
            listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEach { label ->
                Text(label, Modifier.weight(1f), textAlign = TextAlign.Center,
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
        }
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            weeks.forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.forEach { day ->
                        if (day == null) Spacer(Modifier.weight(1f)) else {
                            val count = calendar.byDate[day]?.entries?.size ?: 0
                            val active = day == selected
                            val today = day == calendar.today
                            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                                .testTag("calendar_day_$day")
                                .selectable(selected = active, role = Role.RadioButton, onClick = { onChange(day) })
                                .semantics {
                                    contentDescription = (if (today) "Сегодня, " else "") +
                                        day.format(spokenDateFormat)
                                    stateDescription = if (count > 0) entryCount(count) else "Нет записей"
                                }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(44.dp)
                                    .background(if (active) colors.primary else Color.Transparent, CircleShape)
                                    .then(if (today && !active) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier),
                                    contentAlignment = Alignment.Center) {
                                    Text(day.dayOfMonth.toString(), modifier = Modifier.clearAndSetSemantics {},
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) colors.onPrimary else colors.onSurface)
                                    if (count > 0) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                                        .size(5.dp).background(if (active) colors.onPrimary else colors.secondary, CircleShape))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (calendar.days.isNotEmpty()) Row(Modifier.padding(start = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.size(6.dp).background(colors.secondary, CircleShape))
            Text("Есть записи в расписании", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
