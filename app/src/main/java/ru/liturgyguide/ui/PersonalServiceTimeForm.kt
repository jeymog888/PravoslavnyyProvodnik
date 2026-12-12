package ru.liturgyguide.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.Parish
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.service.PersonalReading
import ru.liturgyguide.service.UserServiceStart
import ru.liturgyguide.service.UserServiceStartCodec
import ru.liturgyguide.service.personalReadingTime
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

private val personalDateFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)

// PersonalReading.validFor has a narrower range than the calendar and UserServiceStartCodec.
private val personalYears = 1900..2199

private const val fieldLimit = 32

// Show an overflow marker rather than retaining the previous value. The marker also
// prevents a valid prefix followed by whitespace from being parsed as a usable time.
private fun boundedField(value: String): String =
    if (value.length > fieldLimit) value.take(fieldLimit) + "…" else value

/** No normalization: an impossible date or ambiguous local time must remain visible for correction. */
internal fun parsePersonalDate(value: String): LocalDate? =
    if (Regex("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}").matches(value))
        runCatching { LocalDate.parse(value, personalDateFormat).takeIf { it.year in 1..9999 } }.getOrNull()
    else null

internal fun personalStartForDate(starts: List<UserServiceStart>, church: Parish, date: LocalDate?): UserServiceStart? =
    starts.filter { it.parishId == church.id && it.date == date?.toString() }
        .mapNotNull { UserServiceStartCodec.validatedFor(it, church) }.distinct().singleOrNull()

/** An offset is shown only for the exact, unambiguous local start, never guessed at noon. */
internal fun parishTimeZoneLabel(church: Parish, date: LocalDate, time: String? = null): String {
    val zone = runCatching { ZoneId.of(church.timezone) }.getOrNull() ?: return "Часовой пояс храма не указан"
    val localTime = time?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
    val offset = localTime?.let { zone.rules.getValidOffsets(date.atTime(it)).singleOrNull() }
        ?.id?.let { if (it == "Z") "+00:00" else it }
    return if (offset != null) "Местное время храма · UTC$offset" else "Часовой пояс храма: ${zone.id}"
}

@Composable
internal fun TimeFormError(message: String, tag: String) {
    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag(tag).semantics { liveRegion = LiveRegionMode.Polite })
}

/** Both a lookup and an edit accept a phone number pad. IME Done never writes a record.
 * A failed write belongs to the form, not to the field's validation state. */
@Composable
internal fun ServiceTimeField(
    input: String, update: (String) -> Unit, tag: String, errorTag: String,
    label: String, hint: String, localTime: String? = null,
    optional: Boolean = false, localIssue: String? = null
) {
    val focus = LocalFocusManager.current
    val normalized = personalReadingTime(input)
    var editing by remember { mutableStateOf(false) }
    var finished by rememberSaveable(input) { mutableStateOf(false) }
    val issue = when {
        input.length > fieldLimit -> "Слишком длинная запись. Введите время, например 09:30."
        localIssue != null -> localIssue
        normalized != null || optional && input.isBlank() -> null
        finished || input.trim().length >= 4 -> "Введите время от 00:00 до 23:59."
        else -> null
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(input, { update(boundedField(it)) }, label = { Text(label) },
            singleLine = true, isError = issue != null, shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (normalized != null && localIssue == null && normalized != input) update(normalized)
                finished = true
                focus.clearFocus()
            }),
            trailingIcon = if (input.isEmpty()) null else ({ IconButton(onClick = { update("") }) {
                Icon(Icons.Default.Close, "Очистить время")
            } }),
            modifier = Modifier.fillMaxWidth().testTag(tag).onFocusChanged {
                if (editing && !it.isFocused && input.isNotEmpty()) finished = true
                editing = it.isFocused
            }.semantics { if (issue != null) error(issue) })
        // The personal form already names the time zone below. Preview short input
        // there only until Done, while a standalone lookup still needs its locality.
        val help = when {
            normalized == null -> hint
            localTime != null -> "$localTime · $normalized"
            input != normalized -> "Начало · $normalized"
            else -> null
        }
        if (issue != null) TimeFormError(issue, errorTag)
        else if (help != null) Text(help, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun TimeChoice(label: String, active: Boolean, tag: String, onSelect: () -> Unit) {
    Surface(selected = active, onClick = onSelect, shape = MaterialTheme.shapes.small,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        border = if (active) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.heightIn(min = 48.dp).testTag(tag).semantics { role = Role.RadioButton }) {
        // Keep the label's total width unchanged when the check appears in a wrapping row.
        Row(Modifier.padding(horizontal = if (active) 6.dp else 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (active) Icon(Icons.Default.Check, null, Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalServiceTimeForm(
    church: Parish,
    currentDate: LocalDate,
    initialDate: LocalDate = currentDate,
    userStarts: List<UserServiceStart>,
    personalReadings: List<PersonalReading> = emptyList(),
    onSave: (UserServiceStart) -> Boolean,
    onRemove: ((LocalDate) -> Boolean)? = null,
    onCancel: () -> Unit
) {
    // The absolute date stays fixed if midnight arrives while this sheet is open.
    var dateInput by rememberSaveable(church.id, initialDate.toString()) { mutableStateOf(initialDate.format(personalDateFormat)) }
    var customDate by rememberSaveable(church.id, initialDate.toString()) {
        mutableStateOf(initialDate != currentDate && initialDate != currentDate.plusDays(1))
    }
    var timeInput by rememberSaveable(church.id, initialDate.toString()) {
        mutableStateOf(personalStartForDate(userStarts, church, initialDate)?.time.orEmpty())
    }
    var storageError by rememberSaveable(church.id, initialDate.toString()) { mutableStateOf<String?>(null) }
    var dateFinished by rememberSaveable(dateInput) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val date = parsePersonalDate(dateInput)
    val existing = personalStartForDate(userStarts, church, date)
    val normalized = personalReadingTime(timeInput)
    val dateError = when {
        dateInput.length > fieldLimit -> "Слишком длинная запись. Введите дату в формате ДД.ММ.ГГГГ."
        date == null && (dateFinished || dateInput.length >= 10) -> "Введите существующую дату в формате ДД.ММ.ГГГГ."
        date != null && date.year !in personalYears -> "Укажите год от ${personalYears.first} до ${personalYears.last}."
        else -> null
    }
    // Saving a start replaces the entire parish/day selection. A different service is
    // absent from userStarts, and the day may have changed since the sheet opened.
    val replacement = if (date != null && dateError == null) personalReadings.firstOrNull {
        it.parishId == church.id && it.date == date.toString() && it.kind != WorshipKind.LITURGY
    } else null
    val record = if (date != null && dateError == null && normalized != null)
        UserServiceStart(church.id, date.toString(), normalized) else null
    val timeError = if (record != null && UserServiceStartCodec.validatedFor(record, church) == null)
        "Это время нельзя однозначно определить в часовом поясе храма. Проверьте дату и время." else null
    fun changeDate(value: String, custom: Boolean) {
        val newDate = parsePersonalDate(value)
        if (newDate != date) timeInput = personalStartForDate(userStarts, church, newDate)?.time.orEmpty()
        dateInput = value
        customDate = custom
        storageError = null
    }
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp).padding(bottom = 24.dp).testTag("personal_time_form")
        .semantics { paneTitle = "Время литургии" },
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Время литургии", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                IconButton(onClick = onCancel, modifier = Modifier.size(48.dp).testTag("personal_time_close")) {
                    Icon(Icons.Default.Close, "Закрыть без сохранения")
                }
            }
            Text(church.shortName, style = MaterialTheme.typography.titleSmall)
            Text("Только на выбранный день и только на этом телефоне. Расписание храма не изменится.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TimeChoice("Сегодня", !customDate && date == currentDate, "personal_date_today") {
                changeDate(currentDate.format(personalDateFormat), false)
            }
            TimeChoice("Завтра", !customDate && date == currentDate.plusDays(1), "personal_date_tomorrow") {
                changeDate(currentDate.plusDays(1).format(personalDateFormat), false)
            }
            TimeChoice("Другая дата", customDate, "personal_date_other") { customDate = true; storageError = null }
        }
        if (customDate) {
            var editingDate by remember { mutableStateOf(false) }
            OutlinedTextField(dateInput, { changeDate(boundedField(it), true) },
                label = { Text("Дата") }, placeholder = { Text("ДД.ММ.ГГГГ") },
                singleLine = true, isError = dateError != null, shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = {
                    if (date == null || dateError != null) dateFinished = true else focus.moveFocus(FocusDirection.Next)
                }),
                modifier = Modifier.fillMaxWidth().testTag("personal_date_input")
                    .onFocusChanged {
                        if (editingDate && !it.isFocused) dateFinished = true
                        editingDate = it.isFocused
                    }
                    .semantics { if (dateError != null) error(dateError) })
        }
        if (dateError != null) TimeFormError(dateError, "personal_time_error")
        else if (date != null) Text(date.format(DateTimeFormatter.ofPattern("d MMMM uuuu, EEEE", Locale.forLanguageTag("ru"))),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("personal_date_preview"))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ServiceTimeField(timeInput, { timeInput = it; storageError = null },
                "personal_time_input", if (dateError == null && storageError == null) "personal_time_error" else "personal_time_field_error",
                "Начало литургии", "Например, 930 или 09:30.", localIssue = timeError)
            Text(parishTimeZoneLabel(church, date ?: initialDate, normalized.takeIf { date != null }),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("personal_time_zone"))
        }
        if (replacement != null && date != null) {
            val period = when {
                replacement.time != null -> " в ${replacement.time}"
                replacement.kind != WorshipKind.MATINS -> ""
                replacement.eveningMatins -> " вечером"
                else -> " утром"
            }
            Text("Ваш выбор на ${date.format(readingDateFormat)} — «${replacement.kind.title}»$period.",
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.testTag("personal_time_replacing").semantics { liveRegion = LiveRegionMode.Polite })
        }
        storageError?.let { TimeFormError(it, "personal_time_error") }
        Button(enabled = record != null && timeError == null, onClick = {
            if (record != null && timeError == null && !onSave(record))
                storageError = "Не удалось сохранить время. Проверьте свободное место. Можно хранить до 100 дат."
        }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("personal_time_save")) {
            Text(if (replacement == null) "Сохранить время" else "Заменить на литургию")
        }
        if (existing != null && onRemove != null && date != null && replacement == null) {
            TextButton(onClick = {
                if (!onRemove(date)) storageError = "Не удалось убрать время. Попробуйте ещё раз."
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("personal_time_remove")) { Text("Убрать моё время на эту дату") }
        }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("personal_time_cancel")) { Text("Отмена") }
    }
}
