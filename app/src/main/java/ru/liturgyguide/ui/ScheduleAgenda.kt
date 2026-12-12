package ru.liturgyguide.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.service.ScheduleTime
import ru.liturgyguide.service.schedule.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class AgendaDay(val date: LocalDate, val entries: List<ParishService>)
internal data class ScheduleAgenda(val owner: String, val publication: SchedulePublication,
    val sourceUrl: String, val today: LocalDate, val saved: Boolean, val days: List<AgendaDay>) {
    fun sameEdition(other: ScheduleAgenda?) = other != null && owner == other.owner && publication == other.publication &&
        today == other.today && saved == other.saved
    fun permits(other: ScheduleAgenda?, service: ParishService) = sameEdition(other) &&
        other!!.days.any { service in it.entries } && days.any { service in it.entries }
}

/** One publication for the entire list. Never fill a new edition's gaps from Parish.schedule. */
internal fun scheduleAgenda(church: Parish?, state: InternetScheduleState?, now: Instant?): ScheduleAgenda? {
    if (church == null || now == null || state == null || state.parishId != church.id ||
        state.publicationRejected || state.sourceNeedsVerification) return null
    val publication = state.publication?.takeIf { it.parishId == church.id && it.timezone == church.timezone &&
        it.hasCurrentParserRevision && it.sourceUrl == state.sourceUrl } ?: return null
    val source = ScheduleUrl.publicSource(publication.sourceUrl) ?: return null
    val zone = runCatching { ZoneId.of(church.timezone) }.getOrNull() ?: return null
    if (runCatching { Instant.parse(publication.fetchedAt).atZone(zone) }.isFailure) return null
    val owner = ScheduleEntityIdentity.fingerprint(church)
    if (state.siteBinding?.let { it.selectedIdentity != owner } == true) return null
    val today = now.atZone(zone).toLocalDate()
    val grouped = sortedMapOf<LocalDate, LinkedHashMap<ParishService, java.time.LocalTime>>()
    for (event in publication.events) {
        val date = ScheduleTime.date(event.date)?.takeIf { it >= today } ?: continue
        val time = ScheduleTime.publishedTime(event.time) ?: continue
        if (event.title.isBlank() || event.title.any(Char::isISOControl) || event.kind.isBlank() ||
            ScheduleTime.instant(date, time, zone) == null) continue
        val entry = ParishService(event.date, event.time, event.title, event.kind)
        grouped.getOrPut(date) { linkedMapOf() }[entry] = time
    }
    val days = grouped.map { (date, entries) ->
        AgendaDay(date, entries.entries.sortedBy { it.value }.map { it.key })
    }
    if (days.isEmpty()) return null
    // Detach from a caller-owned mutable list before retaining the edition while the modal is open.
    return ScheduleAgenda(owner, publication.copy(events = publication.events.toList()),
        source, today, state.status != InternetScheduleStatus.READY || !publication.isFresh(now), days)
}

/** Retains the displayed edition; revocation immediately disables its actions until dismissal. */
@Composable
internal fun ScheduleAgendaEntry(church: Parish, state: InternetScheduleState?, now: Instant?,
    onOpenService: (ParishService) -> Unit, onOpenUrl: (String) -> Unit, onInteraction: () -> Boolean) {
    // The app clock ticks even with the sheet closed. Date rollover and freshness
    // are the only clock-dependent inputs. Never bucket time at the 24-hour boundary.
    val zone = remember(church.timezone) { runCatching { ZoneId.of(church.timezone) }.getOrNull() }
    val day = zone?.let { now?.atZone(it)?.toLocalDate() }
    val fresh = now?.let { state?.publication?.isFresh(it) }
    // Snapshot the keys too. A publication handed to us with a mutable event list
    // must not compare equal to itself after an in-place withdrawal.
    val entries = state?.publication?.events?.toList()
    val agenda = remember(church, state, day, fresh, entries) { scheduleAgenda(church, state, now) }
    val current by rememberUpdatedState(agenda)
    val currentOpen by rememberUpdatedState(onOpenService)
    val currentUrl by rememberUpdatedState(onOpenUrl)
    val currentInteraction by rememberUpdatedState(onInteraction)
    var opened by remember(church.id) { mutableStateOf<ScheduleAgenda?>(null) }
    if (agenda != null) TextButton(onClick = {
        // Each opening gets its own identity, even when the publication is unchanged.
        if (opened == null && currentInteraction()) opened = current?.copy()
    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("church_agenda_open")) {
        Text("Службы по датам")
    }
    opened?.let { displayed ->
        val valid = displayed.sameEdition(agenda)
        fun close() { if (opened === displayed) opened = null }
        DisposableEffect(displayed) { onDispose { close() } }
        ScheduleAgendaSheet(church.shortName.ifBlank { church.name }, displayed, valid, onDismiss = ::close,
            onOpenService = { service ->
                fun permitted() = opened === displayed && displayed.permits(current, service)
                if (permitted() && currentInteraction() && permitted()) {
                    opened = null
                    currentOpen(service)
                }
            }, onOpenSource = {
                // The opening already stopped automatic search. Expiring it again here would
                // invalidate Main's current URL callback before recomposition.
                if (opened === displayed && displayed.sameEdition(current)) currentUrl(displayed.sourceUrl)
            })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleAgendaSheet(churchName: String, agenda: ScheduleAgenda, valid: Boolean,
    onDismiss: () -> Unit, onOpenService: (ParishService) -> Unit, onOpenSource: () -> Unit) {
    val locale = Locale.forLanguageTag("ru")
    val dateFormat = remember { DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru")) }
    GuideModalSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().testTag("schedule_agenda")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                // Revocation must remain visible even if the source block has scrolled away.
                Text(if (valid) "Расписание храма" else "Расписание изменилось",
                    style = if (LocalDensity.current.fontScale >= 1.5f) MaterialTheme.typography.titleMedium
                        else MaterialTheme.typography.headlineSmall,
                    color = if (valid) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite })
                Spacer(Modifier.width(12.dp))
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).testTag("schedule_agenda_close")) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть расписание")
                }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("schedule_agenda_list"),
                contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item(key = "source") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(churchName, style = MaterialTheme.typography.titleSmall)
                        if (!valid || agenda.saved || agenda.publication.yearInferred || agenda.publication.knownPartial) {
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (!valid) Text("Закройте список и откройте его снова.", style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.testTag("schedule_agenda_changed"))
                                    if (agenda.saved) Text("Сохраненное расписание - проверьте изменения", style = MaterialTheme.typography.bodyMedium)
                                    if (agenda.publication.yearInferred) Text("Год не указан - проверьте дату в расписании", style = MaterialTheme.typography.bodyMedium)
                                    if (agenda.publication.knownPartial) Text("Не все записи удалось прочитать", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        val fetched = runCatching { Instant.parse(agenda.publication.fetchedAt).atZone(ZoneId.of(agenda.publication.timezone))
                            .format(DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm", locale)) }.getOrNull()
                        fetched?.let { Text("Загружено: $it", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        TextButton(onClick = onOpenSource, enabled = valid,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("schedule_agenda_source")) {
                            Text("Открыть источник расписания")
                        }
                    }
                }
                agenda.days.forEach { day ->
                    item(key = "day:${day.date}") {
                        val prefix = when (day.date) {
                            agenda.today -> "Сегодня"
                            agenda.today.plusDays(1) -> "Завтра"
                            else -> day.date.format(DateTimeFormatter.ofPattern("EEEE", locale)).replaceFirstChar { it.titlecase(locale) }
                        }
                        Text(prefix + ", " + day.date.format(dateFormat) +
                            if (day.date.year != agenda.today.year) " ${day.date.year}" else "",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    }
                    items(day.entries, key = { agendaServiceTag(it) }) { service ->
                        ScheduleServiceRow(service, agendaServiceTag(service), valid, onOpenService)
                    }
                }
            }
        }
    }
}

internal fun agendaServiceTag(service: ParishService) = "schedule_agenda_${service.date}_${service.time}_${service.kind.length}:${service.kind}_${service.title.length}:${service.title}"

/** One civil start for the whole source line. A display title never replaces the occurrence. */
@Composable
internal fun ScheduleServiceRow(service: ParishService, tag: String, valid: Boolean,
    onOpenService: ((ParishService) -> Unit)?) {
    val large = LocalDensity.current.fontScale >= 1.3f || service.time.length > 5
    val enabled = valid && onOpenService != null
    val colors = MaterialTheme.colorScheme
    val action = if (onOpenService == null) Modifier else
        Modifier.clickable(enabled = enabled, role = Role.Button, onClickLabel = "Перейти к тексту") { onOpenService(service) }
    Surface(color = if (valid) colors.surface else colors.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().testTag(tag).then(action).heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            @Composable fun start() {
                Text(service.time, style = MaterialTheme.typography.titleMedium,
                    color = if (valid) colors.primary else colors.onSurfaceVariant)
            }
            @Composable fun openIcon() {
                if (enabled) Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp).testTag("${tag}_open"),
                    tint = colors.primary)
            }
            if (!large) start()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Keep the affordance even at 200%, without narrowing the source title.
                if (large) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    start()
                    openIcon()
                }
                Text(serviceKindTitle(service.title) ?: service.title, style = MaterialTheme.typography.titleSmall)
                serviceSourceTitle(service.title)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
            if (!large) openIcon()
        }
    }
}
