package ru.liturgyguide.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.ParishService
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.book.BookText
import ru.liturgyguide.service.book.ServiceBookSelection
import ru.liturgyguide.service.PublishedSchedule
import ru.liturgyguide.service.ScheduleTime
import ru.liturgyguide.service.schedule.InternetScheduleState
import ru.liturgyguide.service.schedule.InternetScheduleStatus
import ru.liturgyguide.service.schedule.ScheduleImportPhase
import ru.liturgyguide.service.schedule.SchedulePublication
import ru.liturgyguide.service.schedule.ScheduleSourceChangeBlock
import ru.liturgyguide.service.schedule.ScheduleUrl
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.collect

/** Keep the group a person has reached in place when a schedule arrives asynchronously. */
@Composable
internal fun rememberReadingBeforeSchedule(
    listState: LazyListState, parishId: String?, date: LocalDate, hasPublishedService: Boolean,
    readingKey: String, personalKey: String, pressingReading: Boolean = false
): Boolean {
    val owner = parishId.orEmpty() + "\u0000" + date.toString()
    // Save the owner too: rememberSaveable inputs alone are not checked against
    // a value restored after process death, which may happen on a different day.
    var reachedOwner by rememberSaveable(parishId, date.toString()) { mutableStateOf<String?>(null) }
    val currentHasPublishedService by rememberUpdatedState(hasPublishedService)
    LaunchedEffect(listState, parishId, date, readingKey, personalKey) {
        snapshotFlow {
            val firstKey = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key
            listState.isScrollInProgress && !currentHasPublishedService &&
                (firstKey == readingKey || firstKey == personalKey)
        }.collect { reached ->
            if (reached) reachedOwner = owner
        }
    }
    // Moving an already visible reading item behind a publication can make its old
    // offset impossible at the end of the list. Stable keys alone cannot prevent that clamp.
    // A first touch can start before any scroll. Commit the position only if a
    // publication actually arrives during that gesture. Idle visitors still see it first.
    if (pressingReading && hasPublishedService && reachedOwner != owner) {
        SideEffect { reachedOwner = owner }
    }
    return !hasPublishedService || pressingReading || reachedOwner == owner
}

/** A selected day stays a selected day. A future occurrence never silently replaces its date. */
internal data class ArrivalSchedule(
    val entries: List<ParishService>, val featured: ParishService?, val relation: String?,
    val saved: Boolean, val publication: SchedulePublication?, val next: ArrivalScheduleOffer? = null,
    val knownPartial: Boolean = false, val sourceUrl: String? = null, val yearInferred: Boolean = false
)

// Only the featured card already names the saved copy in its heading.
// Standalone offers and the agenda still need their complete provenance label.
internal val ArrivalSchedule.cardNote: String
    get() = if (saved) "Время могло измениться. Сверьтесь с храмом." else relation.orEmpty()

internal data class ArrivalScheduleOffer(val service: ParishService, val saved: Boolean, val yearInferred: Boolean,
    val knownPartial: Boolean = false, val sourceUrl: String? = null)

internal fun arrivalSchedule(church: Parish, date: LocalDate, now: Instant?, state: InternetScheduleState?): ArrivalSchedule {
    val ownState = state?.takeIf { it.parishId == church.id }
    // A rejection can arrive before the parish projection drops its old rows.
    // Neither those times nor their partial-edition link belong on the new day.
    if (ownState?.publicationRejected == true || ownState?.sourceNeedsVerification == true)
        return ArrivalSchedule(emptyList(), null, null, false, null)
    val currentSource = ownState?.sourceUrl.orEmpty()
    val publication = ownState?.publication?.takeIf {
        it.hasCurrentParserRevision && it.parishId == church.id && it.timezone == church.timezone &&
            (currentSource.isBlank() || currentSource == it.sourceUrl)
    }
    val published = PublishedSchedule.forDate(church, date)
    val cached = publication?.forDate(date).orEmpty().filter { it.title.isNotBlank() && runCatching { LocalTime.parse(it.time) }.isSuccess }
        .map { ParishService(it.date, it.time, it.title, it.kind) }
    val entries = published.ifEmpty { cached }.distinctBy { "${it.date}|${it.time}|${it.title}" }.sortedBy { it.time }
    val saved = published.isEmpty() && cached.isNotEmpty()
    val knownPartial = if (published.isNotEmpty()) church.scheduleKnownPartial else cached.isNotEmpty() && publication?.knownPartial == true
    val sourceUrl = ScheduleUrl.publicSource(if (published.isNotEmpty()) church.sourceUrl else publication?.sourceUrl.orEmpty()).takeIf { knownPartial }
    val localNow = now?.let { runCatching { it.atZone(ZoneId.of(church.timezone)) }.getOrNull() }
    val today = localNow?.toLocalDate() == date
    val recent = if (today && !saved) entries.lastOrNull { service ->
        runCatching {
            val elapsed = Duration.between(LocalTime.parse(service.time), localNow!!.toLocalTime())
            !elapsed.isNegative && elapsed <= Duration.ofHours(2)
        }.getOrDefault(false)
    } else null
    val upcoming = if (today) entries.firstOrNull { service ->
        runCatching { LocalTime.parse(service.time) > localNow!!.toLocalTime() }.getOrDefault(false)
    } else null
    val featured = recent ?: upcoming ?: if (today) entries.lastOrNull() else entries.firstOrNull()
    val inferredYear = publication?.yearInferred == true && (saved || publication.sourceUrl == church.sourceUrl)
    val relation = featured?.let {
        when {
            saved -> "Сохраненное расписание - проверьте изменения"
            knownPartial -> "Служба из опубликованного расписания"
            inferredYear -> "Время из расписания храма"
            localNow == null -> "По расписанию храма"
            recent != null -> "Судя по времени начала, служба может ещё идти"
            today && upcoming == null -> "Начало уже прошло"
            localNow != null && date < localNow.toLocalDate() -> "Служба на выбранную дату"
            else -> "Ближайшая служба по расписанию"
        }
    }
    val next = if (entries.isEmpty()) nextScheduleOffer(church, date, now, publication) else null
    val emptyKnownPartial = next?.knownPartial ?: if (church.schedule.isNotEmpty()) church.scheduleKnownPartial else publication?.knownPartial == true
    val emptySourceUrl = (next?.sourceUrl ?: ScheduleUrl.publicSource(if (church.schedule.isNotEmpty()) church.sourceUrl else publication?.sourceUrl.orEmpty())).takeIf { emptyKnownPartial }
    val emptyInferredYear = next?.yearInferred ?: (publication?.yearInferred == true &&
        (church.schedule.isEmpty() || publication.sourceUrl == church.sourceUrl))
    return ArrivalSchedule(entries, featured, relation, saved, publication, next,
        knownPartial = if (entries.isNotEmpty()) knownPartial else emptyKnownPartial,
        sourceUrl = if (entries.isNotEmpty()) sourceUrl else emptySourceUrl,
        yearInferred = if (entries.isNotEmpty()) inferredYear else emptyInferredYear)
}

/** Inspect only known dates, retaining the same per-day source priority and validity checks. */
private fun nextScheduleOffer(church: Parish, selectedDate: LocalDate, now: Instant?,
    publication: SchedulePublication?): ArrivalScheduleOffer? {
    val zone = runCatching { ZoneId.of(church.timezone) }.getOrNull() ?: return null
    val dates = (church.schedule.map { it.date } + publication?.events.orEmpty().map { it.date })
        .mapNotNull(ScheduleTime::date)
        .filter { it > selectedDate }.distinct().sorted()
    for (date in dates) {
        val published = PublishedSchedule.forDate(church, date)
        val cached = publication?.forDate(date).orEmpty()
            .filter { it.title.isNotBlank() && runCatching { LocalTime.parse(it.time) }.isSuccess }
            .map { ParishService(it.date, it.time, it.title, it.kind) }
        val service = published.ifEmpty { cached }.sortedBy { LocalTime.parse(it.time) }.firstOrNull {
            val start = ScheduleTime.instant(date, LocalTime.parse(it.time), zone)
            start != null && (now == null || start > now)
        } ?: continue
        val saved = published.isEmpty()
        val partial = if (saved) publication?.knownPartial == true else church.scheduleKnownPartial
        return ArrivalScheduleOffer(service, saved,
            publication?.yearInferred == true && (saved || publication.sourceUrl == church.sourceUrl),
            knownPartial = partial,
            sourceUrl = ScheduleUrl.publicSource(if (saved) publication?.sourceUrl.orEmpty() else church.sourceUrl).takeIf { partial })
    }
    return null
}

@Composable
internal fun UpcomingScheduleOffer(offer: ArrivalScheduleOffer, tagPrefix: String,
    onOpen: ((ParishService) -> Unit)?, onOpenSource: ((String) -> Unit)? = null,
    partialDescription: String = "Часть расписания не удалось прочитать - проверьте сайт храма") {
    val service = offer.service
    val date = LocalDate.parse(service.date).format(DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru")))
    Column(Modifier.fillMaxWidth().testTag("${tagPrefix}_next_service"), verticalArrangement = Arrangement.spacedBy(if (offer.knownPartial) 12.dp else 8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(if (offer.knownPartial) "Одна из опубликованных служб" else "Ближайшая служба", style = MaterialTheme.typography.titleMedium)
        Text("$date · ${service.time}", style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.testTag("${tagPrefix}_next_date_time"))
        Text(service.title, style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag("${tagPrefix}_next_title"))
        if (offer.saved) Text("Сохраненное расписание - проверьте изменения", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("${tagPrefix}_next_saved"))
        if (offer.yearInferred) Text("Год не указан - проверьте дату в расписании", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("${tagPrefix}_next_inferred_year"))
        PublishedServiceScopeNote(service.title, "${tagPrefix}_next")
        onOpen?.let { open ->
            OutlinedButton(onClick = { open(service) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .testTag("${tagPrefix}_open_next_service")) {
                Text(if (ServiceBookSelection.readingScope(service.title) != null) ServiceBookSelection.readingAction(service.title)
                    else if (ServiceBookSelection.kindFor(service.title) == null) "Выбрать текст службы" else "Открыть службу")
            }
        }
        if (offer.knownPartial) PartialScheduleNotice(offer.sourceUrl, onOpenSource, "${tagPrefix}_next", partialDescription)
    }
}

/** A compact note and the exact publication link stay with the occurrence they describe. */
@Composable
internal fun PartialScheduleNotice(sourceUrl: String?, onOpenSource: ((String) -> Unit)?, tagPrefix: String,
    description: String = "Часть расписания не удалось прочитать - проверьте сайт храма") {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(description, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("${tagPrefix}_partial_schedule"))
        if (sourceUrl != null && onOpenSource != null) TextButton(onClick = { onOpenSource(sourceUrl) },
            modifier = Modifier.align(Alignment.Start).heightIn(min = 48.dp).testTag("${tagPrefix}_partial_source")) {
            Text("Проверить расписание")
        }
    }
}

internal fun scheduleProgressLabel(phase: ScheduleImportPhase?): String = when (phase) {
    ScheduleImportPhase.FINDING_SITE -> "Ищем сайт храма"
    ScheduleImportPhase.READING_DOCUMENT -> "Читаем расписание из документа"
    ScheduleImportPhase.LOADING_PAGE -> "Проверяем страницу храма"
    else -> "Обновляем расписание"
}

/** No data is not the same thing as no services. Keep the distinction visible beside the date. */
internal fun scheduleEmptyDescription(state: InternetScheduleState?, hasWebsite: Boolean = true, church: Parish? = null,
    knownPartial: Boolean = false): String = when {
    state?.sourceNeedsVerification == true && state.loading -> "Проверяем, относится ли расписание к выбранному храму. Тексты службы уже можно читать"
    state?.loading == true -> "Проверяем сайт храма. Тексты службы уже можно читать"
    state?.publicationRejected == true -> "Прежнее расписание больше не подтверждено. Перед поездкой свяжитесь с храмом."
    state?.sourceHasWithdrawals == true -> "В прежнем источнике есть отмены или изменения. Обновите его перед сменой сайта"
    state?.sourceNeedsVerification == true -> if (hasWebsite)
        "Пока не удалось подтвердить, что расписание относится к этому храму. Можно проверить на сайте или повторить поиск"
        else "Пока не удалось подтвердить, что расписание относится к этому храму. Можно повторить поиск. Тексты службы уже можно читать"
    knownPartial -> "Не все записи удалось прочитать. Проверьте выбранную дату на сайте храма"
    state?.candidateSearchUnavailable == true && !hasWebsite && state.website.isBlank() && state.sourceUrl.isBlank() &&
        state.configuredWebsite.isBlank() && state.customSource.isBlank() && state.publication == null ->
        "Не удалось проверить источники расписания. Повторите поиск"
    state?.status == InternetScheduleStatus.UNAVAILABLE -> if (hasWebsite)
        "Не удалось обновить расписание. Попробуйте ещё раз или посмотрите его на сайте."
        else "Не удалось обновить расписание. Попробуйте ещё раз. Тексты службы уже можно читать."
    state?.status == InternetScheduleStatus.UNSUPPORTED -> if (hasWebsite)
        "Не удалось автоматически прочитать даты и время. Откройте источник по кнопке ниже"
        else "Не удалось прочитать расписание. Можно повторить поиск или перейти к текстам службы"
    state?.publication?.hasCurrentParserRevision == false -> "Обновите расписание, чтобы снова показать даты и время"
    pendingSitesAreOnlyResult(state, church) -> "Пока не удалось подтвердить, какой сайт принадлежит храму."
    state?.status == InternetScheduleStatus.NO_WEBSITE -> if (hasWebsite && church != null && scheduleSourceFor(church, state) != null)
        "На указанном сайте пока не нашли расписание. Можно повторить поиск или проверить сайт самостоятельно."
        else "Пока не нашли источник расписания. Если знаете сайт храма, укажите его"
    else -> "Пока нет подтвержденных записей на эту дату. Это не означает, что служб не будет"
}

/** Source identity from the accepted/requested parish, not the map's place-evidence URL. */
internal fun scheduleSourceFor(church: Parish, state: InternetScheduleState?): String? {
    val own = state?.takeIf { it.parishId == church.id }
    return listOfNotNull(own?.sourceUrl, own?.website, church.website,
        church.sourceUrl.takeIf { church.schedule.isNotEmpty() })
        .firstNotNullOfOrNull(ScheduleUrl::publicSource)
}

/** Only an unresolved identity gets this shortcut; source rejection remains a separate state. */
internal fun canChooseUnverifiedScheduleSource(church: Parish, state: InternetScheduleState?): Boolean {
    val own = state?.takeIf { it.parishId == church.id } ?: return false
    val editorWebsite = own.website.ifBlank { church.website }
    return own.sourceNeedsVerification && !own.loading && !own.publicationRejected && !own.sourceHasWithdrawals &&
        own.sourceChangeBlock == ScheduleSourceChangeBlock.NONE &&
        ScheduleUrl.publicSource(editorWebsite) != null
}

internal fun scheduleEmptyTitle(state: InternetScheduleState?, hasPublication: Boolean, church: Parish? = null,
    knownPartial: Boolean = false): String = when {
    state?.sourceNeedsVerification == true && state.loading -> "Проверяем источник расписания"
    state?.loading == true -> "Ищем расписание"
    state?.publicationRejected == true -> "Время служб нужно уточнить"
    state?.sourceHasWithdrawals == true -> "В расписании есть изменения"
    state?.sourceNeedsVerification == true -> "Нужно уточнить расписание"
    state?.publication?.hasCurrentParserRevision == false -> "Обновите расписание"
    knownPartial -> "Расписание прочитано не полностью"
    hasPublication -> "Нет записей на эту дату"
    pendingSitesAreOnlyResult(state, church) -> "Время служб пока неизвестно"
    else -> "Расписание пока не найдено"
}

/** A completed retry must remain visible even when it produced the same empty result. */
internal fun scheduleCheckReceipt(state: InternetScheduleState?, timezone: String, church: Parish? = null): String? {
    if (state == null || state.loading || state.status == InternetScheduleStatus.IDLE) return null
    val checked = runCatching {
        Instant.parse(state.checkedAt).atZone(ZoneId.of(timezone))
            .format(DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm:ss", Locale.forLanguageTag("ru")))
    }.getOrNull() ?: return null
    val result = when {
        state.publicationRejected -> "Расписание не подтверждено источником"
        state.sourceHasWithdrawals -> "В источнике есть отмены или изменения"
        state.sourceNeedsVerification -> "Источник требует проверки"
        state.status == InternetScheduleStatus.READY && state.publication?.hasCurrentParserRevision == false -> "Обновите расписание"
        state.status == InternetScheduleStatus.READY && state.publication != null -> "Расписание получено"
        pendingSitesAreOnlyResult(state, church) -> "Найдены сайты, ожидается проверка"
        else -> when (state.status) {
        InternetScheduleStatus.READY -> if (state.publication != null) "Расписание получено" else "Расписание не получено"
        InternetScheduleStatus.NO_WEBSITE -> "Источник расписания не найден"
        InternetScheduleStatus.UNSUPPORTED -> "Не удалось прочитать даты и время"
        InternetScheduleStatus.UNAVAILABLE -> "Обновление не удалось"
        InternetScheduleStatus.IDLE -> return null
        }
    }
    return "$result\nПопытка обновления: $checked"
}

/** A fresh displayed event must belong to the same admissible source and full publication. */
internal fun isFreshPublishedService(church: Parish?, state: InternetScheduleState?, service: ParishService?, now: Instant?): Boolean {
    if (church == null || state == null || service == null || now == null) return false
    val publication = state.publication ?: return false
    return state.status == InternetScheduleStatus.READY && !state.publicationRejected &&
        !state.sourceNeedsVerification && !state.sourceHasWithdrawals && state.parishId == church.id &&
        publication.parishId == church.id && publication.timezone == church.timezone && publication.isFresh(now) &&
        publication.sourceUrl == state.sourceUrl && publication.sourceUrl == church.sourceUrl &&
        ScheduleUrl.publicSource(publication.sourceUrl) != null && publication.events.any {
            it.date == service.date && it.time == service.time && it.title == service.title && it.kind == service.kind
        }
}

/** Keep detailed feedback unless this exact fresh event is displayed on the current surface. */
internal fun visibleScheduleCheckReceipt(state: InternetScheduleState?, timezone: String, church: Parish?,
    service: ParishService?, now: Instant?): String? {
    val full = scheduleCheckReceipt(state, timezone, church) ?: return null
    if (!isFreshPublishedService(church, state, service, now)) return full
    val zone = runCatching { ZoneId.of(timezone) }.getOrNull() ?: return full
    val checked = runCatching { Instant.parse(requireNotNull(state).checkedAt).atZone(zone) }.getOrNull() ?: return full
    val today = requireNotNull(now).atZone(zone).toLocalDate()
    return if (checked.toLocalDate() == today) "Проверено сегодня в " + checked.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
    else "Проверено: " + checked.format(DateTimeFormatter.ofPattern(
        if (checked.year == today.year) "d MMMM, HH:mm:ss" else "d MMMM uuuu, HH:mm:ss", Locale.forLanguageTag("ru")))
}

@Composable
internal fun ScheduleCheckReceipt(state: InternetScheduleState?, timezone: String, modifier: Modifier = Modifier, church: Parish? = null,
    visibleService: ParishService? = null, now: Instant? = null, statusAlreadyShown: Boolean = false) {
    val result = visibleScheduleCheckReceipt(state, timezone, church, visibleService, now) ?: return
    // The day already explains the failed verification. Preserve the exact time of the attempt.
    val redundant = state?.publicationRejected == true || pendingSitesAreOnlyResult(state, church) ||
        state?.sourceChangeBlock == ScheduleSourceChangeBlock.CONFLICT && state.sourceNeedsVerification && !state.sourceHasWithdrawals
    val receipt = if (statusAlreadyShown && redundant) result.substringAfter('\n') else result
    Text(receipt, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
internal fun ArrivalCard(modifier: Modifier = Modifier, accent: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), color = if (accent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(if (accent) 8.dp else 12.dp), content = content)
    }
}

@Composable
internal fun ArrivalAction(title: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, subtitle: String? = null) {
    val enlargedText = LocalDensity.current.fontScale >= 1.3f
    Surface(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp)
        .semantics { role = Role.Button },
        shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!enlargedText) Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
                Icon(icon, null, Modifier.padding(8.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (!enlargedText) Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TypicalScheduleContent(date: LocalDate) {
    var expanded by rememberSaveable(date.toString()) { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
        Column {
            Surface(onClick = { expanded = !expanded }, color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("typical_schedule")
                    .semantics { role = Role.Button; stateDescription = if (expanded) "Развернуто" else "Свернуто" }) {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Как обычно проходят службы", style = MaterialTheme.typography.titleMedium)
                        Text("Это типовой порядок, не расписание храма", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
            }
            if (expanded) Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Суббота вечером", style = MaterialTheme.typography.labelLarge)
                    Text("Вечернее богослужение", style = MaterialTheme.typography.bodyLarge)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Воскресенье утром", style = MaterialTheme.typography.labelLarge)
                    Text("Литургия", style = MaterialTheme.typography.bodyLarge)
                }
                Text("Службы в будни и точное время зависят от прихода", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A reading kind is a visual heading only; the original occurrence still owns navigation. */
internal fun serviceKindTitle(title: String): String? {
    val words = BookText.normalized(title).split(' ')
    return when (val kind = ServiceBookSelection.kindFor(title)) {
        WorshipKind.LITURGY -> if (words.any { it == "часы" || it == "час" || it == "часов" }) "Часы и литургия" else "Литургия"
        WorshipKind.VESPERS -> if (words.any { it.startsWith("утрен") }) "Вечерня и утреня" else "Вечерня"
        null -> null
        else -> kind.title
    }
}

internal fun serviceSourceTitle(title: String): String? = serviceKindTitle(title)?.let { heading ->
    // When the source says exactly the same two things separated by a full stop,
    // keep the original title once. Any qualifier still needs its own source line.
    val original = BookText.normalized(title)
    val label = BookText.normalized(heading)
    title.takeUnless { original == label ||
        (label == "часы и литургия" && original == "часы литургия") ||
        (label == "вечерня и утреня" && original == "вечерня утреня") }
}

internal fun serviceActionSubtitle(title: String, detail: String): String =
    listOfNotNull(detail, serviceSourceTitle(title)?.let { "В расписании храма: " + it }).joinToString("\n")

@Composable
internal fun ArrivalServiceTitle(title: String, tagPrefix: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ArrivalServiceHeading(title, tagPrefix)
        ArrivalServiceSourceTitle(title, tagPrefix)
    }
}

@Composable
internal fun ArrivalServiceHeading(title: String, tagPrefix: String) {
    val heading = serviceKindTitle(title)
    val original = serviceSourceTitle(title)
    if (heading != null && original != null) {
        Text(heading, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag(tagPrefix + "_kind"))
    } else {
        // A short source title is shown once. Unknown kinds keep their own wording.
        Box(if (heading != null) Modifier.testTag(tagPrefix + "_kind") else Modifier) {
            Text(title, style = if (heading != null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(tagPrefix + "_title"))
        }
    }
}

@Composable
internal fun ArrivalServiceSourceTitle(title: String, tagPrefix: String) {
    serviceSourceTitle(title)?.let { original ->
        Column(Modifier.testTag(tagPrefix + "_source"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("В расписании храма", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(original, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag(tagPrefix + "_title"))
        }
    }
}

/** One short boundary beside an opening action, separate from the published title. */
@Composable
internal fun PublishedServiceScopeNote(title: String, tagPrefix: String) {
    ServiceBookSelection.readingScope(title)?.let { note ->
        Text(note, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("${tagPrefix}_scope"))
    }
}
