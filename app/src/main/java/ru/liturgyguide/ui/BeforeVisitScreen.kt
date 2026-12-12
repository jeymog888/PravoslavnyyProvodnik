package ru.liturgyguide.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.liturgyguide.model.*
import ru.liturgyguide.service.BeforeVisit
import ru.liturgyguide.service.ScheduleTime
import ru.liturgyguide.service.book.ServiceBookSelection
import ru.liturgyguide.service.schedule.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class VisitPlan(
    val service: ParishService, val kind: WorshipKind, val startsAt: Instant,
    val parishIdentity: String, val sourceUrl: String
) {
    // Keep only the identity of the offered occurrence across recreation. A refreshed
    // timetable may confirm it again, but must never substitute another liturgy.
    fun identity(day: LocalDate) = listOf(day.toString(), parishIdentity, sourceUrl,
        service.date, service.time, service.title, service.kind, kind.name, startsAt.toString())
}

/** A preview may illustrate a kind of service without promising it will take place.
 * Show a date only for the very next unambiguous entry from a current edition. */
internal fun nextVisit(church: Parish?, state: InternetScheduleState?, now: Instant,
    forDate: LocalDate? = null): VisitPlan? {
    if (church == null || state == null || state.loading || state.sourceHasWithdrawals ||
        state.sourceChangeBlock != ScheduleSourceChangeBlock.NONE) return null
    val agenda = scheduleAgenda(church, state, now) ?: return null
    if (agenda.saved || agenda.publication.yearInferred || agenda.publication.knownPartial ||
        Instant.parse(agenda.publication.fetchedAt) > now) return null
    val zone = ZoneId.of(church.timezone)
    for (day in agenda.days) {
        if (forDate != null && day.date != forDate) continue
        val future = day.entries.mapNotNull { event ->
            val start = ScheduleTime.publishedTime(event.time) ?: return@mapNotNull null
            ScheduleTime.instant(day.date, start, zone)?.takeIf { it > now }?.let { it to event }
        }
        val time = future.firstOrNull()?.first ?: continue
        val row = future.singleOrNull { it.first == time }?.second ?: return null
        if (ServiceBookSelection.readingScope(row.title) != null || ServiceBookSelection.isCombinedEvening(row.title)) return null
        val route = ServiceBookSelection.resolve(row, church) ?: return null
        if (route.journeyContext != null) return null
        return VisitPlan(row, route.activeKey.worship, time, agenda.owner, agenda.sourceUrl)
    }
    return null
}

/** Recheck with the parish clock at the tap, including the interval between UI ticks. */
internal fun VisitPlan.confirmedAt(church: Parish?, state: InternetScheduleState?, now: Instant,
    selectedDay: LocalDate, displayedToday: LocalDate): Boolean {
    if (church == null || startsAt <= now) return false
    val zone = runCatching { ZoneId.of(church.timezone) }.getOrNull() ?: return false
    if (now.atZone(zone).toLocalDate() != displayedToday) return false
    return this == nextVisit(church, state, now, selectedDay.takeUnless { it == displayedToday })
}

private fun VisitPlan.caption(): String = LocalDate.parse(service.date)
    .format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))) + " · " + service.time

/** The local image is read once off the UI thread. The reserved space does not move nearby controls. */
@Composable
private fun VisitArt() {
    val context = LocalContext.current.applicationContext
    var picture by remember(context) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(context) {
        picture = withContext(Dispatchers.IO) {
            try {
                context.assets.open("guide/path.webp").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            } catch (_: java.io.IOException) { null }
        }
    }
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    Box(Modifier.fillMaxWidth().aspectRatio(2.5f).background(MaterialTheme.colorScheme.primaryContainer)) {
        picture?.let {
            Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                alpha = if (dark) .65f else 1f)
        }
    }
}

@Composable
internal fun VisitCard(plan: VisitPlan?, onOpen: () -> Unit) {
    Surface(onClick = onOpen, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("visit_preview").semantics { role = Role.Button }) {
        Column {
            VisitArt()
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Перед службой", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                    Text(plan?.let { it.kind.title + " · " + it.caption() } ?: "Что я услышу в храме?",
                        style = MaterialTheme.typography.titleLarge)
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private enum class VisitPage { INTRO, CHOOSE, PREPARE, WALK }

@Composable
private fun PublishedVisitLink(book: VisitPlan, churchName: String?, onOpen: () -> Unit) {
    Surface(onClick = onOpen, shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("visit_open_text")
            .semantics { role = Role.Button }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Открыть текст службы", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary)
                Text(listOfNotNull(book.caption(), churchName).joinToString(" · "),
                    Modifier.testTag("visit_published"), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisitSheet(initial: WorshipKind, plan: VisitPlan?, churchName: String?, scheduleDay: LocalDate,
    onClose: () -> Unit, onFindChurch: () -> Unit, onVisitSchedule: () -> Unit,
    onPublished: ((ParishService) -> Unit)?) {
    var kind by rememberSaveable { mutableStateOf(initial) }
    var page by rememberSaveable { mutableStateOf(VisitPage.INTRO) }
    val reading = BeforeVisit.reading(kind)
    val book = plan?.takeIf { it.kind == kind }
    val intro = page == VisitPage.INTRO
    val home = { page = VisitPage.INTRO }
    fun openText(from: VisitPage) {
        if (page == from && book != null && kind == book.kind) onPublished?.invoke(book.service)
    }
    GuideModalSheet(onClose) {
        androidx.activity.compose.BackHandler(enabled = !intro, onBack = home)
        if (page == VisitPage.WALK) {
            GuideMomentPages(kind, visit = reading, onDismiss = home)
        } else key(page, kind) {
            val label = when (page) {
                VisitPage.CHOOSE -> "О какой службе узнать?"
                VisitPage.PREPARE -> "Где что в храме"
                else -> if (book == null) "Пример службы" else "По расписанию храма"
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 22.dp).testTag("visit_sheet")
                .semantics { paneTitle = label }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!intro) IconButton(onClick = home, modifier = Modifier.testTag("visit_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
                    }
                    Text(label, Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                        style = if (intro) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge,
                        color = if (intro) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface)
                    IconButton(onClick = onClose, modifier = Modifier.testTag("visit_close")) { Icon(Icons.Default.Close,"Закрыть") }
                }
                when (page) {
                    VisitPage.INTRO -> {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Surface(onClick = { page = VisitPage.CHOOSE },
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.testTag("visit_switch").heightIn(min = 48.dp)
                                        .semantics { role = Role.Button; onClick(label = "Выбрать другую службу", action = null) }) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(kind.title, Modifier.weight(1f, fill = false).testTag("visit_title"),
                                            style = MaterialTheme.typography.headlineLarge)
                                        Icon(Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(start = 6.dp))
                                    }
                                }
                            }
                            if (LocalDensity.current.fontScale < 1.3f && kind.title.length < 14)
                                VisitVignette(Modifier.size(88.dp))
                        }
                        if (book != null) {
                            if (onPublished != null) PublishedVisitLink(book, churchName) { openText(VisitPage.INTRO) }
                            else Text(listOfNotNull(book.caption(), churchName).joinToString(" · "),
                                Modifier.testTag("visit_published"), style = MaterialTheme.typography.bodyMedium)
                        }
                        ServiceText(reading.purpose, Modifier.testTag("visit_purpose"))
                        Spacer(Modifier.height(2.dp))
                        Button(onClick = { page = VisitPage.WALK }, shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("visit_walk")) {
                            Text("Пройти по шагам")
                            Spacer(Modifier.width(10.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(20.dp))
                        }
                        TextButton(onClick = { page = VisitPage.PREPARE }, modifier = Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp).testTag("visit_prepare")) {
                            Icon(Icons.Default.Church, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Где что в храме")
                        }
                    }
                    VisitPage.CHOOSE -> {
                        val choices = (listOf(initial) + listOf(WorshipKind.LITURGY, WorshipKind.VESPERS,
                            WorshipKind.MATINS, WorshipKind.VIGIL)).distinct()
                        for (option in choices) {
                            Surface(selected = option == kind, onClick = { kind = option; home() },
                                color = if (option == kind) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()
                                    .testTag("visit_pick_${option.name}")) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(option.title, style = MaterialTheme.typography.titleMedium)
                                        Text(guideServiceHint(option), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (option == kind) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    VisitPage.PREPARE -> {
                        TempleOrientation()
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(if (churchName != null && (book == null || onPublished == null))
                            "Можно прийти чуть раньше, чтобы спокойно осмотреться."
                        else "Перед выходом сверьте время с храмом. Можно прийти чуть раньше и осмотреться.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (book != null && onPublished != null) {
                            Text(book.service.title, style = MaterialTheme.typography.titleSmall)
                            Button(onClick = { openText(VisitPage.PREPARE) }, modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 52.dp).testTag("visit_open_text")) { Text("Открыть текст на " + book.caption()) }
                        } else if (churchName == null) {
                            TextButton(onClick = onFindChurch, modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp).testTag("visit_find")) { Text("Найти храм и расписание") }
                        } else {
                            Surface(onClick = onVisitSchedule, shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                    .testTag("visit_church").semantics { role = Role.Button }) {
                                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.CalendarMonth, null)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Сверить время на " + scheduleDay.format(readingDateFormat),
                                            style = MaterialTheme.typography.titleSmall)
                                        Text(churchName, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
                                }
                            }
                        }
                    }
                    VisitPage.WALK -> Unit
                }
            }
        }
    }
}

@Composable
internal fun TempleOrientation() {
    var objects by rememberSaveable { mutableStateOf(false) }
    var point by rememberSaveable { mutableIntStateOf(0) }
    var picked by rememberSaveable { mutableStateOf(TempleObject.CHALICE) }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium)
        .padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(false, true).forEach { tab ->
            Surface(selected = objects == tab, onClick = { objects = tab },
                color = if (objects == tab) colors.primary else colors.surfaceContainerHigh,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .testTag(if (tab) "temple_objects" else "temple_places").semantics { role = Role.Tab }) {
                Box(Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
                    Text(if (tab) "Предметы" else "Места", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
    if (objects) TempleObjects(picked) { picked = it } else {
        Text("Нажмите на цифру, чтобы узнать об этом месте.",
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        TempleDiagram(point) { point = it }
    }
}
