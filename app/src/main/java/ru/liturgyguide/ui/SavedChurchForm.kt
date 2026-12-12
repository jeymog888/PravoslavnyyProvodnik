package ru.liturgyguide.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import ru.liturgyguide.service.ChurchLocator
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.SavedChurchRecord
import ru.liturgyguide.service.SavedChurchCodec
import ru.liturgyguide.service.SavedChurchOrigin
import ru.liturgyguide.service.discovery.ChurchTimeZone
import ru.liturgyguide.service.discovery.GeoPoint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val russianZones = listOf(
    "Europe/Kaliningrad" to "Калининград", "Europe/Moscow" to "Москва", "Europe/Samara" to "Самара",
    "Asia/Yekaterinburg" to "Екатеринбург", "Asia/Omsk" to "Омск", "Asia/Krasnoyarsk" to "Красноярск",
    "Asia/Irkutsk" to "Иркутск", "Asia/Yakutsk" to "Якутск", "Asia/Vladivostok" to "Владивосток",
    "Asia/Magadan" to "Магадан", "Asia/Kamchatka" to "Камчатка"
)

// The field and its explanation travel together when focus returns from Save.
// Keep the explanation a separate accessible node, including at a large text scale.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChurchField(problem: String?, content: @Composable () -> Unit) {
    val reveal = remember { BringIntoViewRequester() }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(reveal), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        content()
        if (problem != null) {
            ChurchFormError(problem)
            LaunchedEffect(problem) {
                withFrameNanos { }
                reveal.bringIntoView()
            }
        }
    }
}

@Composable
private fun ChurchFormError(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.testTag("new_church_error").semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
internal fun SavedChurchForm(onCancel: () -> Unit, onSave: (SavedChurchRecord) -> ChurchSelectionResult,
    initialRecord: SavedChurchRecord? = null, suggestedCity: String = "") {
    // A failed selection can follow a successful directory save. Retrying must update that same record.
    val draftId = rememberSaveable(initialRecord?.id) { initialRecord?.id ?: "custom:${UUID.randomUUID()}" }
    var name by rememberSaveable(initialRecord?.id) { mutableStateOf(initialRecord?.name.orEmpty()) }
    var city by rememberSaveable(initialRecord?.id) { mutableStateOf(initialRecord?.city ?: suggestedCity) }
    var address by rememberSaveable(initialRecord?.id) { mutableStateOf(initialRecord?.address.orEmpty()) }
    var website by rememberSaveable(initialRecord?.id) { mutableStateOf(initialRecord?.website.orEmpty().churchLinkDraft()) }
    var showWebsite by rememberSaveable(initialRecord?.id) { mutableStateOf(website.isNotEmpty()) }
    var timezone by rememberSaveable(initialRecord?.id) { mutableStateOf(initialRecord?.timezone ?: ZoneId.systemDefault().id) }
    var otherZone by rememberSaveable(initialRecord?.id) { mutableStateOf(false) }
    var zoneMenu by remember(initialRecord?.id) { mutableStateOf(false) }
    var latitude by rememberSaveable(initialRecord?.id) { mutableStateOf(initialRecord?.latitude) }
    var longitude by rememberSaveable(initialRecord?.id) { mutableStateOf(initialRecord?.longitude) }
    var accuracy by rememberSaveable(initialRecord?.id) { mutableStateOf(initialRecord?.locationAccuracyMeters) }
    var error by rememberSaveable(initialRecord?.id) { mutableStateOf<String?>(null) }
    val imported = initialRecord?.origin == SavedChurchOrigin.OPEN_STREET_MAP
    var editDetails by rememberSaveable(initialRecord?.id) { mutableStateOf(!imported) }
    val coordinateZone = remember(latitude, longitude) {
        val lat = latitude
        val lon = longitude
        if (lat != null && lon != null) ChurchTimeZone.at(GeoPoint(lat, lon)) else null
    }
    var pickerZone by rememberSaveable(initialRecord?.id) { mutableStateOf<String?>(null) }
    var zoneConfirmed by rememberSaveable(initialRecord?.id) { mutableStateOf(false) }
    val zone = runCatching { ZoneId.of(timezone.trim()) }.getOrNull()
    val fromCoordinates = coordinateZone != null && zone?.id == coordinateZone
    val needsZoneConfirmation = imported && !fromCoordinates && pickerZone != zone?.id
    val cityRequired = initialRecord?.origin != SavedChurchOrigin.OPEN_STREET_MAP
    val focus = LocalFocusManager.current
    val nameFocus = remember { FocusRequester() }
    val cityFocus = remember { FocusRequester() }
    val websiteFocus = remember { FocusRequester() }
    val done = KeyboardActions(onDone = { focus.clearFocus() })
    val tooLong = !imported && website.length > CHURCH_LINK_LIMIT
    val invalidWebsite = website.isNotBlank() && !tooLong && !SavedChurchCodec.isSafeWebsite(website.trim())
    val nameError = error?.takeIf { editDetails && name.isBlank() }
    val cityError = error?.takeIf { editDetails && name.isNotBlank() && cityRequired && city.isBlank() }
    val websiteError = if (tooLong) CHURCH_LINK_TOO_LONG else
        error?.takeIf { nameError == null && cityError == null && !imported && showWebsite && invalidWebsite }

    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
        .padding(bottom = 32.dp).testTag("add_church_form"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(if (imported) "Проверьте храм" else "Добавить храм", style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() })
        Text(if (imported) "Карточка сохранится на этом телефоне."
            else "Достаточно названия и города или села. Карточка сохранится на телефоне.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (imported && !editDetails) {
            Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("import_church_name"))
            churchAddressLabel(city, address).takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("import_church_address"))
            }
            TextButton(onClick = { editDetails = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("edit_import_details")) {
                Text("Изменить название или адрес")
            }
        }
        if (editDetails) {
            val nextField = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next)
            ChurchField(nameError) {
                OutlinedTextField(name, { if (it.length <= SavedChurchCodec.MAX_NAME_LENGTH) name = it; error = null },
                    label = { Text("Название храма") }, isError = nameError != null,
                    modifier = Modifier.fillMaxWidth().focusRequester(nameFocus).testTag("new_church_name"), singleLine = true,
                    shape = MaterialTheme.shapes.medium, keyboardOptions = nextField)
            }
            ChurchField(cityError) {
                OutlinedTextField(city, { if (it.length <= SavedChurchCodec.MAX_CITY_LENGTH) city = it; error = null },
                    label = { Text(if (cityRequired) "Город или село" else "Город, если знаете") }, isError = cityError != null,
                    modifier = Modifier.fillMaxWidth().focusRequester(cityFocus).testTag("new_church_city"), singleLine = true,
                    shape = MaterialTheme.shapes.medium, keyboardOptions = nextField)
            }
            OutlinedTextField(address, { if (it.length <= SavedChurchCodec.MAX_ADDRESS_LENGTH) address = it; error = null }, label = { Text("Адрес, если знаете") },
                modifier = Modifier.fillMaxWidth().testTag("new_church_address"), singleLine = true,
                shape = MaterialTheme.shapes.medium, keyboardOptions = if (showWebsite && !imported) nextField else nextField.copy(imeAction = ImeAction.Done),
                keyboardActions = done)
        }
        if (!imported) {
            if (!showWebsite) TextButton(onClick = { showWebsite = true },
                modifier = Modifier.heightIn(min = 48.dp).testTag("new_church_add_site")) {
                Icon(Icons.Default.AddLink, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Знаю сайт прихода")
            } else {
                ChurchField(websiteError) {
                    OutlinedTextField(website, { value ->
                        website = value.churchLinkDraft()
                        error = null
                    }, singleLine = true, label = { Text("Ссылка на расписание") },
                        placeholder = { Text("https://") }, isError = websiteError != null,
                        trailingIcon = if (tooLong) {
                            { ClearChurchLink { website = ""; error = null } }
                        } else null,
                        supportingText = if (websiteError != null) null else {
                            { Text("Можно оставить пустым. Сайт проверим после выбора храма.") }
                        },
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = done, modifier = Modifier.fillMaxWidth().focusRequester(websiteFocus).testTag("new_church_site"))
                }
                if (initialRecord == null && website.isEmpty()) LaunchedEffect(Unit) { websiteFocus.requestFocus() }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Местное время храма", style = MaterialTheme.typography.titleMedium)
                }
                Text(if (fromCoordinates) "Часовой пояс определён по месту храма."
                    else if (imported) "Проверьте часовой пояс выбранного храма."
                    else "Если храм в другом часовом поясе, выберите его из списка.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box {
                    OutlinedButton(onClick = { focus.clearFocus(); zoneMenu = true }, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("church_timezone_picker")) {
                        Text(russianZones.firstOrNull { it.first == timezone }?.second ?: timezone, Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = zoneMenu, onDismissRequest = { zoneMenu = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                        russianZones.forEach { (id, label) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { timezone = id; pickerZone = id; otherZone = false; zoneMenu = false; error = null; zoneConfirmed = false },
                                modifier = Modifier.testTag("zone_$id"))
                        }
                        DropdownMenuItem(text = { Text("Другой часовой пояс") }, onClick = { otherZone = true; zoneMenu = false })
                    }
                }
                if (otherZone) OutlinedTextField(timezone, { timezone = it.take(80); pickerZone = null; error = null; zoneConfirmed = false },
                    label = { Text("Например, Europe/Paris") }, singleLine = true,
                    isError = zone == null, modifier = Modifier.fillMaxWidth().testTag("new_church_timezone"))
                if (zone != null) {
                    val local = Instant.now().atZone(zone)
                    val offset = local.offset.id.let { if (it == "Z") "+00:00" else it }
                    Text("Сейчас ${local.format(DateTimeFormatter.ofPattern("HH:mm"))} · UTC$offset", Modifier.testTag("church_timezone_preview"),
                        style = MaterialTheme.typography.bodySmall)
                }
                if (needsZoneConfirmation) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = zoneConfirmed, role = Role.Checkbox, onValueChange = { zoneConfirmed = it; error = null })
                    .testTag("confirm_import_timezone"), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Checkbox(checked = zoneConfirmed, onCheckedChange = null)
                    Text("Часовой пояс указан верно", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!imported) ChurchLocationPin(hasLocation = latitude != null,
            onLocation = { lat, lon, meters ->
                latitude = lat; longitude = lon; accuracy = meters
                if (pickerZone == null && !otherZone) ChurchTimeZone.at(GeoPoint(lat, lon))?.let { timezone = it }
            }, onClear = { latitude = null; longitude = null; accuracy = null })
        if (nameError == null && cityError == null && websiteError == null) error?.let { ChurchFormError(it) }
        Button(onClick = {
            when {
                !imported && website.length > CHURCH_LINK_LIMIT -> websiteFocus.requestFocus()
                name.isBlank() -> { error = "Введите название храма"; if (editDetails) nameFocus.requestFocus() }
                cityRequired && city.isBlank() -> { error = "Укажите город или населенный пункт"; cityFocus.requestFocus() }
                !imported && invalidWebsite -> {
                    error = "Укажите полный адрес сайта с https:// или http:// либо оставьте поле пустым"
                    websiteFocus.requestFocus()
                }
                zone == null -> error = "Проверьте часовой пояс или выберите его из списка"
                needsZoneConfirmation && !zoneConfirmed -> error = "Проверьте и подтвердите часовой пояс этого места"
                else -> {
                    focus.clearFocus()
                    val draft = initialRecord ?: SavedChurchRecord(draftId, name, city, address, timezone)
                    val record = SavedChurchCodec.validated(draft.copy(name = name, city = city, address = address, timezone = timezone,
                        latitude = latitude, longitude = longitude, locationAccuracyMeters = accuracy, website = website))
                    if (record == null) error = "Уберите переносы строк и необычные символы в названии и адресе"
                    else error = when (onSave(record)) {
                        ChurchSelectionResult.SELECTED, ChurchSelectionResult.PENDING -> null
                        ChurchSelectionResult.FAILED -> "Не удалось сохранить или выбрать храм. Проверьте свободное место. Можно хранить до 100 своих храмов"
                        ChurchSelectionResult.STALE -> "Чтение или список храмов изменились. Выберите храм еще раз"
                    }
                }
            }
        }, enabled = !tooLong, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()
            .heightIn(min = 52.dp).testTag("save_new_church")) {
            Text(if (imported) "Выбрать этот храм" else "Сохранить и выбрать")
        }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cancel_new_church")) { Text("Отмена") }
    }
}

@Composable
private fun ChurchLocationPin(hasLocation: Boolean, onLocation: (Double, Double, Float) -> Unit, onClear: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val locator = remember(context) { ChurchLocator(context) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    fun locate() {
        busy = true; message = null
        locator.locate(maxAccuracyMeters = 500f, maxLocationAgeMillis = 5_000L) { location, error ->
            busy = false
            if (location != null) onLocation(location.latitude, location.longitude, location.accuracy)
            else message = error
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) locate()
        else message = "Для привязки места нужен точный доступ. Храм можно сохранить без местоположения"
    }
    DisposableEffect(locator, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) { locator.stop(); busy = false } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); locator.stop() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hasLocation) {
            Text("Местоположение добавлено", Modifier.testTag("new_church_location_saved"))
            TextButton(onClick = { onClear(); message = null }) { Text("Убрать местоположение") }
        } else TextButton(onClick = {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
            else permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).testTag("pin_new_church")) {
            Icon(Icons.Outlined.LocationOn, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (busy) "Определяем место" else "Я в храме · добавить геометку")
        }
        if (busy) TextButton(onClick = { locator.stop(); busy = false }) { Text("Отменить определение") }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
