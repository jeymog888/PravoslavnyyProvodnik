package ru.liturgyguide.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.PersonalReading
import ru.liturgyguide.service.schedule.ScheduleEntityIdentity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val posterDate = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru"))
private val localPosterPicker = object : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

/** The launcher and the sheet belong to the screen, never to a recycled list row.
 * A web refresh or closing the source-review strip may replace that row during the picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberPosterImport(
    church: Parish, today: LocalDate, onSelect: (LocalDate, PersonalReading) -> Boolean,
    onInteraction: () -> Boolean, onManual: (() -> Unit)? = null,
    personalReadings: List<PersonalReading> = emptyList(), activeDay: LocalDate = today,
    onManualForDay: ((LocalDate) -> Unit)? = null,
    onRead: ((LocalDate, WorshipKind, Boolean) -> Unit)? = null,
    onPick: () -> Unit = {}
): @Composable () -> Unit {
    val owner = remember(church) { ScheduleEntityIdentity.fingerprint(church) }
    return key(owner, today) {
        val context = LocalContext.current.applicationContext
        var waitingForFile by rememberSaveable { mutableStateOf(false) }
        var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
        var poster by remember { mutableStateOf<PersonalPoster?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var selected by remember { mutableStateOf<PosterChoice?>(null) }
        var saveError by remember { mutableStateOf(false) }
        var receipt by rememberSaveable { mutableStateOf<String?>(null) }
        val pick = rememberLauncherForActivityResult(localPosterPicker) { result ->
            if (waitingForFile) {
                waitingForFile = false
                uri = result
            }
        }
        fun close() {
            uri = null
            poster = null
            selected = null
            error = null
            saveError = false
        }
        fun chooseFile() {
            if (waitingForFile || !onInteraction()) return
            close()
            onPick()
            receipt = null
            waitingForFile = true
            try { pick.launch(arrayOf("application/pdf", "image/jpeg", "image/png", "image/webp")) }
            catch (_: RuntimeException) {
                waitingForFile = false
                error = "Не удалось открыть выбор файлов на телефоне."
            }
        }
        LaunchedEffect(uri) {
            val file = uri ?: return@LaunchedEffect
            try {
                poster = withTimeout(150_000) { readPersonalPoster(context, file, church, today) }
            } catch (_: TimeoutCancellationException) {
                error = "Не удалось прочитать файл за две с половиной минуты."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                error = "Не удалось прочитать файл. Подойдут фото JPG, PNG, WebP или PDF до 12 МБ и 12 страниц."
            }
        }
        if (uri != null || error != null) {
            val loaded = poster
            val row = selected
            val manualDay = row?.reading?.date?.let(LocalDate::parse) ?: activeDay
            val manual = onManualForDay?.let { select -> { select(manualDay) } } ?: onManual
            ModalBottomSheet(onDismissRequest = ::close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                GuideSheetSystemBars()
                key(row) {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("poster_sheet"),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (row == null) "Расписание из файла" else "Сверьте с оригиналом",
                                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
                                IconButton(onClick = ::close) { Icon(Icons.Default.Close, "Закрыть") }
                            }
                            Text(listOf(church.name, churchAddressLine(church)).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        when {
                            error != null -> item { Text(error.orEmpty(), color = MaterialTheme.colorScheme.error) }
                            loaded == null -> item {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text("Распознаём на телефоне. Файл остаётся у вас.", style = MaterialTheme.typography.bodyMedium)
                            }
                            row != null -> item {
                                val date = LocalDate.parse(row.reading.date)
                                val existing = personalReadings.firstOrNull { it.date == row.reading.date && it.validFor(church) }
                                PosterConfirmation(context, loaded, row, church, existing, saveError, onRead = onRead?.let { read ->
                                    {
                                        if (selected == row && row.reading.validFor(church) && onInteraction()) {
                                            close()
                                            read(date, row.reading.kind, row.reading.eveningMatins)
                                        }
                                    }
                                }) {
                                    if (selected == row && row.reading.validFor(church) && onInteraction()) {
                                        if (onSelect(date, row.reading)) {
                                            receipt = row.reading.date
                                            close()
                                        } else saveError = true
                                    } else saveError = true
                                }
                            }
                            loaded.choices.isEmpty() -> item {
                                Text("Не удалось уверенно разобрать службы на сегодня и следующие дни. Проверьте, видны ли храм, год, дата и время.",
                                    modifier = Modifier.testTag("poster_no_rows"))
                            }
                            else -> {
                                item { Text("Выберите службу и сверьте её с оригиналом. Некоторые строки могли остаться нераспознанными.",
                                    style = MaterialTheme.typography.bodyMedium) }
                                items(posterRowsForDay(loaded.choices, activeDay)) { choice ->
                                    val day = LocalDate.parse(choice.reading.date)
                                    OutlinedButton(onClick = { selected = choice; saveError = false },
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("poster_row")) {
                                        Column(Modifier.fillMaxWidth()) {
                                            Text("${day.format(posterDate)} · ${choice.reading.time}", style = MaterialTheme.typography.labelLarge)
                                            Text(choice.title, style = MaterialTheme.typography.titleMedium)
                                        }
                                    }
                                }
                            }
                        }
                        if (row != null) item {
                            TextButton(onClick = { selected = null; saveError = false }) { Text("Выбрать другую строку") }
                        }
                        if (manual != null) item {
                            TextButton(onClick = { if (onInteraction()) { close(); manual() } },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("poster_manual")) {
                                Text("Указать вручную · ${manualDay.format(readingDateFormat)}")
                            }
                        }
                        if (error != null || loaded != null && loaded.choices.isEmpty()) item {
                            OutlinedButton(onClick = ::chooseFile, shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("poster_retry")) {
                                Text("Выбрать другой файл")
                            }
                        }
                    }
                }
            }
        }
        val entry: @Composable () -> Unit = {
            OutlinedButton(onClick = ::chooseFile, enabled = !waitingForFile, shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("church_local_schedule_import")) {
                Icon(Icons.Default.AttachFile, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Расписание с фото или PDF")
            }
            if (receipt == activeDay.toString() && personalReadings.any { it.date == receipt && it.validFor(church) }) {
                Text("Служба сохранена для вас на этом телефоне", style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("poster_saved").semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        entry
    }
}

/** Prioritise the viewed day while keeping every other dated choice explicit. */
internal fun posterRowsForDay(choices: List<PosterChoice>, day: LocalDate): List<PosterChoice> =
    choices.sortedWith(compareBy<PosterChoice> { it.reading.date != day.toString() }
        .thenBy { it.reading.date }.thenBy { it.reading.time })

@Composable
private fun PosterConfirmation(context: Context, poster: PersonalPoster, choice: PosterChoice, church: Parish,
    existing: PersonalReading?, saveError: Boolean, onRead: (() -> Unit)?, onSave: () -> Unit) {
    var image by remember(poster, choice.page) { mutableStateOf<Bitmap?>(null) }
    var finished by remember(poster, choice.page) { mutableStateOf(false) }
    var enlarged by remember(poster, choice) { mutableStateOf(false) }
    LaunchedEffect(poster, choice.page) {
        image = posterPageBitmap(context, poster, choice.page)
        finished = true
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val row = choice.reading
        val date = LocalDate.parse(row.date)
        Text("${date.format(posterDate)}, ${row.time} · ${row.kind.title}",
            style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("poster_selected"))
        Text("Проверьте храм, дату и строку «${choice.title}» на странице ${choice.page + 1}.",
            style = MaterialTheme.typography.bodyMedium)
        Text(parishTimeZoneLabel(church, date, row.time), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        val bitmap = image
        if (bitmap != null) {
            val zoom = if (enlarged) "Уменьшить страницу" else "Увеличить страницу"
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val width = if (enlarged) maxWidth * 2.5f else maxWidth
                Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    Image(bitmap.asImageBitmap(), contentDescription = "Афиша, страница ${choice.page + 1}",
                        modifier = Modifier.width(width).height((width * (bitmap.height.toFloat() / bitmap.width)).coerceIn(1.dp, 1600.dp))
                            .clickable(onClickLabel = zoom) { enlarged = !enlarged })
                }
            }
            TextButton(onClick = { enlarged = !enlarged }) { Text(zoom) }
        } else if (finished) Text("Страницу не удалось показать для сверки. Можно указать службу вручную.")
        else LinearProgressIndicator(Modifier.fillMaxWidth())
        if (onRead != null) Button(onClick = onRead, enabled = bitmap != null, shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("poster_read")) {
            Text("Открыть текст без сохранения")
        }
        val replacing = existing != null && existing != row
        Text(when {
            existing == row -> "Эта служба уже сохранена."
            replacing -> "У вас уже сохранено на этот день · " +
                listOfNotNull(existing?.time, existing?.kind?.title).joinToString(" · ")
            else -> "Выбор сохранится только у вас. Расписание прихода останется прежним."
        }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("poster_existing"))
        if (saveError) Text("Не удалось сохранить отметку на телефоне.", color = MaterialTheme.colorScheme.error)
        if (existing != row) OutlinedButton(onClick = onSave, enabled = bitmap != null, shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("poster_confirm")) {
            Text(if (replacing) "Заменить мой выбор" else "Сохранить для себя")
        }
    }
}
