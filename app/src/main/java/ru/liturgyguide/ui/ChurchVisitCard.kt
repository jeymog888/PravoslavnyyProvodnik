package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.ParishStories
import ru.liturgyguide.service.ParishStory
import ru.liturgyguide.service.discovery.MapContacts
import ru.liturgyguide.service.schedule.*
import java.time.LocalDate

@Composable
internal fun ChurchVisitCard(church: Parish, onChange: () -> Unit, onVisit: () -> Unit) {
    val wideText = LocalDensity.current.fontScale >= 1.4f
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("church_identity_card")) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(church.shortName.ifBlank { church.name }, style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() })
                    val address = churchAddressLine(church)
                    if (address.isNotBlank()) Text(address, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!wideText) ChurchDoorArt(Modifier.padding(start = 6.dp).size(70.dp, 89.dp))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = .16f))
            @Composable fun actions(modifier: Modifier) {
                TextButton(onClick = onVisit, modifier = modifier.heightIn(min = 48.dp).testTag("church_visit")) {
                    if (!wideText) {
                        Icon(Icons.Default.Place, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("О храме")
                }
                TextButton(onClick = onChange, modifier = modifier.heightIn(min = 48.dp).testTag("change_church")) {
                    Text("Сменить храм")
                }
            }
            if (wideText) Column { actions(Modifier.fillMaxWidth()) }
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { actions(Modifier) }
        }
    }
}

internal fun parishPhone(value: String): String? =
    MapContacts.phone(value).takeIf { it.isNotBlank() }?.filter { it.isDigit() || it == '+' }

@Composable
private fun SheetTitle(text: String, onClose: () -> Unit, tag: String, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("visit_back")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
        }
        Text(text, style = if (LocalDensity.current.fontScale >= 1.5f) MaterialTheme.typography.titleMedium
            else MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp).testTag(tag)) { Icon(Icons.Default.Close, "Закрыть") }
    }
}

private enum class VisitTarget { INSIDE, OUTSIDE, DIAL, FAVORITE }
private enum class ParishSection { CONTACTS, STORY, SITE }

@Composable
private fun VisitRow(label: String, icon: ImageVector, tag: String, note: String? = null,
    target: VisitTarget = VisitTarget.INSIDE, status: String? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag).semantics {
            role = Role.Button
            if (status != null) stateDescription = status
            when (target) {
                VisitTarget.OUTSIDE -> this.onClick(label = "Открыть в другом приложении", action = null)
                VisitTarget.DIAL -> this.onClick(label = "Открыть набор номера", action = null)
                else -> Unit
            }
        }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (LocalDensity.current.fontScale < 1.5f)
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when (target) {
                VisitTarget.OUTSIDE -> Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp))
                VisitTarget.INSIDE -> Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp))
                else -> Unit
            }
        }
    }
}

@Composable
private fun VisitGroup(body: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.outlineVariant, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(1.dp), content = body)
    }
}

@Composable
internal fun VisitSheet(church: Parish, phone: String, vk: String?, favorite: Boolean, toggle: () -> Unit,
    source: VisitSource?, transport: ScheduleTransport?, open: (String) -> Unit, onClose: () -> Unit) {
    val link = remember(church.website, source) { churchSourceLink(source?.url ?: church.website, source?.url) }
    val map = parishMapUri(church)
    val dial = parishPhone(phone)
    var request by remember(source) { mutableIntStateOf(0) }
    var finished by remember(source) { mutableIntStateOf(0) }
    var result by remember(source) { mutableStateOf<VisitReport?>(null) }
    val story = remember(church) { ParishStories.forChurch(church) }
    var section by remember(source, church.id, story) { mutableStateOf(ParishSection.CONTACTS) }
    val loading = request > finished
    LaunchedEffect(source, request) {
        if (source == null || request == 0) return@LaunchedEffect
        val current = request
        result = try {
            val client = transport ?: UrlConnectionScheduleTransport(timeoutMillis = 4_000, limitBytes = 1_500_000)
            ParishVisitLookup(client).find(church, source)
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (_: Exception) { null }
        finished = current
    }
    val goBack: (() -> Unit)? = if (section == ParishSection.CONTACTS) null else ({ section = ParishSection.CONTACTS })
    val scroll = rememberScrollState()
    val moreScroll = rememberScrollState()
    val storyScroll = rememberScrollState()
    val content: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp)) {
            val title = when (section) {
                ParishSection.CONTACTS -> "О храме"
                ParishSection.SITE -> "На сайте прихода"
                ParishSection.STORY -> when (story.scope) {
                    ParishStory.Scope.BUILDING -> "Из истории храма"
                    ParishStory.Scope.NAME -> "О названии"
                    ParishStory.Scope.GENERAL -> "У входа"
                }
            }
            val pageScroll = when (section) {
                ParishSection.CONTACTS -> scroll
                ParishSection.SITE -> moreScroll
                ParishSection.STORY -> storyScroll
            }
            SheetTitle(title, onClose, "visit_close", goBack)
            Column(Modifier.fillMaxWidth().weight(1f, fill = false)
                .verticalScroll(pageScroll).testTag("visit_scroll").padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (section == ParishSection.STORY) {
                    ParishStoryText(story)
                    VisitGroup {
                        story.sources.forEachIndexed { index, reference ->
                            VisitRow(reference.label, Icons.Default.MenuBook, "visit_story_source_$index",
                                target = VisitTarget.OUTSIDE) { open(reference.url) }
                        }
                    }
                } else if (section == ParishSection.SITE && source != null && link != null) {
                    Text(link.host, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (loading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Ищем сведения для посетителей…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    } else {
                        val report = result
                        if (report != null && report.hasFacts) VisitFacts(report, open)
                        if (report != null && report.links.isNotEmpty()) {
                            VisitGroup {
                                report.links.toSortedMap().forEach { (topic, page) ->
                                    val icon = when (topic) {
                                        VisitTopic.HISTORY, VisitTopic.FIRST_VISIT -> Icons.Default.MenuBook
                                        VisitTopic.SHRINES -> Icons.Default.Church
                                        VisitTopic.SCHEDULE -> Icons.Default.Schedule
                                        VisitTopic.CONTACTS -> Icons.Default.Phone
                                        else -> Icons.Default.Place
                                    }
                                    VisitRow(topic.title, icon, "visit_link_${topic.name}", target = VisitTarget.OUTSIDE) { open(page) }
                                }
                            }
                        }
                        if (report == null || (!report.hasFacts && report.links.isEmpty()) || report.incomplete) {
                            Text(when {
                                report == null -> "Не удалось проверить сайт. Можно открыть его самостоятельно или повторить поиск."
                                report.closureNotice -> "В новостях есть сообщение, которое может касаться посещения. Уточните время и вход у прихода."
                                report.incomplete -> "Не все страницы удалось проверить. Уточните сведения на сайте."
                                else -> "Для этого храма не удалось выделить сведения о посещении. Можно посмотреть сайт целиком."
                            }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("visit_incomplete")
                                .semantics { liveRegion = LiveRegionMode.Polite })
                            OutlinedButton(onClick = { request++ }, modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp).testTag("visit_retry")) { Text("Проверить ещё раз") }
                        }
                    }
                    TextButton(onClick = { open(source.url) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("visit_open_source")) {
                        Text(if (link.kind == ChurchLinkKind.SITE) "Открыть сайт прихода"
                            else "Открыть страницу прихода", Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    }
                } else {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(church.name.ifBlank { church.shortName }, style = MaterialTheme.typography.titleLarge)
                            churchAddressLine(church).takeIf(String::isNotBlank)?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    VisitGroup {
                        if (map != null) VisitRow("Показать на карте", Icons.Default.Place, "visit_map",
                            target = VisitTarget.OUTSIDE) { open(map) }
                        if (dial != null) VisitRow("Позвонить в храм", Icons.Default.Phone, "visit_call", phone,
                            VisitTarget.DIAL) { open("tel:$dial") }
                        if (link != null) VisitRow(when (link.kind) {
                            ChurchLinkKind.PAGE -> "Страница прихода"
                            ChurchLinkKind.SOURCE -> "Ссылка из карточки храма"
                            else -> link.kind.label
                        }, Icons.Default.Language, "visit_website", link.host, VisitTarget.OUTSIDE) { open(link.url) }
                        MapContacts.vk(vk)?.let { page ->
                            VisitRow("Страница во ВКонтакте", Icons.Default.People, "visit_vk",
                                target = VisitTarget.OUTSIDE) { open(page) }
                        }
                        VisitRow(if (favorite) "Убрать из избранного" else "Добавить в избранное",
                            if (favorite) Icons.Default.Star else Icons.Default.StarBorder, "visit_favorite",
                            target = VisitTarget.FAVORITE, status = if (favorite) "В избранном" else "Не в избранном",
                            onClick = toggle)
                    }
                    if (story.scope != ParishStory.Scope.GENERAL) {
                        ParishStoryEntry(story) { section = ParishSection.STORY }
                    }
                    if (source != null && link?.parishPage == true) {
                        ArrivalAction(if (finished > 0) "Сведения с сайта" else "Перед визитом",
                            Icons.Default.Language, { section = ParishSection.SITE; if (request == 0) request++ },
                            Modifier.testTag("visit_find"), subtitle = if (finished > 0) "Вернуться к результатам"
                                else "Найти на сайте часы работы, как войти и что посмотреть")
                    }
                    if (story.scope == ParishStory.Scope.GENERAL) {
                        ArrivalAction("Как узнать, кому посвящён храм?", Icons.Default.Info,
                            { section = ParishSection.STORY }, Modifier.testTag("visit_story"))
                    }
                }
            }
        }
    }
    // Material has already hidden this sheet on a swipe or system Back. Reopen just the
    // parent level, keeping scroll anchors and the request outside the modal's lifetime.
    // The title arrow changes content in place and the close button always leaves both levels.
    var presentation by remember { mutableIntStateOf(0) }
    key(presentation) {
        GuideModalSheet(onDismiss = {
            if (section != ParishSection.CONTACTS) {
                section = ParishSection.CONTACTS
                presentation++
            } else onClose()
        }, modifier = Modifier.testTag("church_visit_sheet"), content = content)
    }
}

@Composable
private fun VisitFacts(report: VisitReport, open: (String) -> Unit) {
    val fields = listOf("Когда открыт храм" to report.hours, "Обычное время литургии" to report.usual,
        "Где вход" to report.entrance, "Доступность" to report.access)
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            fields.forEach { (name, evidence) ->
                if (evidence != null) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                    Text(evidence.value, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (report.usual != null)
                Text("На выбранный день время лучше уточнить у прихода.", style = MaterialTheme.typography.bodySmall)
            else if (report.hours != null) Text("Начало служб смотрите в расписании.", style = MaterialTheme.typography.bodySmall)
            report.phone?.let { number ->
                val phone = number.value
                val formatted = if (phone.length != 12) phone else "+7 (${phone.substring(2, 5)}) " +
                    "${phone.substring(5, 8)}-${phone.substring(8, 10)}-${phone.takeLast(2)}"
                VisitGroup {
                    VisitRow("Уточнить расписание", Icons.Default.Phone, "visit_schedule_phone", formatted,
                        VisitTarget.DIAL) { open("tel:$phone") }
                }
            }
            val sources = (fields.mapNotNull { it.second } + listOfNotNull(report.phone)).map { it.source }.distinct()
            sources.forEachIndexed { index, page ->
                TextButton(onClick = { open(page) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .testTag("visit_proof_$index")) {
                    Text(if (sources.size == 1) "Сверить с оригиналом" else "Источник ${index + 1} из ${sources.size}",
                        Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
internal fun ChurchObservationAction(tag: String, onHere: () -> Unit) {
    ArrivalAction("Я уже в храме", Icons.Default.Hearing, onHere, Modifier.testTag(tag),
        subtitle = "Найти текст по словам или рисунку")
}

@Composable
internal fun ClarifyScheduleSheet(date: LocalDate, phone: String, links: List<ChurchSourceLink>, poster: (@Composable () -> Unit)?,
    open: (String) -> Unit, onClose: () -> Unit, onKnown: (() -> Unit)?, onHere: (() -> Unit)?,
    onWebsite: (() -> Unit)?, onVisit: (() -> Unit)?) {
    GuideModalSheet(onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
            .padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetTitle("Уточнить время", onClose, "clarify_close")
            Text(friendlyDate(date), style = MaterialTheme.typography.titleMedium)
            if (onHere != null) ChurchObservationAction("clarify_now", onHere)
            VisitGroup {
                parishPhone(phone)?.let { dial ->
                    VisitRow("Позвонить в храм", Icons.Default.Phone, "clarify_phone", phone, VisitTarget.DIAL) { open("tel:$dial") }
                }
                links.forEachIndexed { index, link ->
                    val icon = when (link.kind) {
                        ChurchLinkKind.IMAGE -> Icons.Default.Image
                        ChurchLinkKind.PDF, ChurchLinkKind.FILE -> Icons.Default.Description
                        else -> Icons.Default.Language
                    }
                    VisitRow(link.kind.label, icon, if (index == 0) "clarify_source" else "clarify_page",
                        link.host, VisitTarget.OUTSIDE) { open(link.url) }
                }
                if (onVisit != null && parishPhone(phone) == null)
                    VisitRow("Найти контакты", Icons.Default.Place, "clarify_visit", onClick = onVisit)
                if (onKnown != null) VisitRow("Знаю время начала", Icons.Default.Schedule, "clarify_time", onClick = onKnown)
                if (onWebsite != null) VisitRow(if (links.isEmpty()) "Указать сайт храма" else "Другая ссылка на расписание",
                    Icons.Default.Edit, "clarify_website", onClick = onWebsite)
            }
            poster?.invoke()
        }
    }
}
