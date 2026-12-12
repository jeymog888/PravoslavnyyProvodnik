package ru.liturgyguide.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.ChurchLocator
import ru.liturgyguide.service.ForegroundLocationResult
import ru.liturgyguide.service.discovery.GeoPoint
import ru.liturgyguide.service.discovery.NearbyChurchChoice
import ru.liturgyguide.service.discovery.nearbyChurchChoices
import java.util.Locale
import kotlin.math.roundToInt

/** Below the accuracy radius we have no useful basis for a precise distance. */
internal fun nearbyDistanceLabel(distance: Double, accuracy: Float): String {
    if (!distance.isFinite() || distance < 0 || !accuracy.isFinite() || accuracy <= 0f || accuracy > 500f) return ""
    if (distance <= accuracy || distance < 100) return "Рядом"
    if (distance < 950) return "около ${(distance / 100).roundToInt() * 100} м"
    return String.format(Locale.forLanguageTag("ru"), "около %.1f км", distance / 1000)
}

@Composable
fun LocateChurchCard(churches: List<Parish>, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val locator = remember(context) { ChurchLocator(context) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var suggested by remember(churches) { mutableStateOf<List<NearbyChurchChoice>>(emptyList()) }
    var accuracy by remember { mutableFloatStateOf(0f) }
    var precise by remember { mutableStateOf(false) }
    var waitingPermission by remember { mutableStateOf(false) }
    fun locate() {
        busy = true; message = null
        locator.locateNearby { result ->
            busy = false
            if (result is ForegroundLocationResult.Failed) message = result.reason.message
            else if (result is ForegroundLocationResult.Located) {
                val location = result.fix
                accuracy = requireNotNull(location.accuracyMeters)
                precise = locator.hasFinePermission()
                val radius = maxOf(3000, kotlin.math.ceil(accuracy / 1000.0).toInt() * 1000)
                suggested = nearbyChurchChoices(GeoPoint(location.latitude, location.longitude), radius, emptyList(), churches)
                message = if (suggested.isEmpty()) "Среди добавленных храмов поблизости ничего не найдено. Можно добавить свой храм"
                    else if (!precise || accuracy > 100f) "Место определено приблизительно. Проверьте название и адрес храма"
                    else "Проверьте название и адрес, затем выберите храм"
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (waitingPermission) {
            waitingPermission = false
            if (granted) locate() else message = "Выберите храм по названию или адресу."
        }
    }
    val refinePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (waitingPermission) {
            waitingPermission = false
            if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) locate()
            else message = "Точное место не определено. Можно оставить примерное."
        }
    }
    DisposableEffect(locator, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) {
            waitingPermission = false; locator.stop(); busy = false
        } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); locator.stop() }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (churches.none { it.latitude != null && it.longitude != null }) {
                Text("У сохранённых храмов пока нет геометок. Найдите храм по названию или адресу.",
                    style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Text("Сравним ваше примерное местоположение с адресами на телефоне.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilledTonalButton(onClick = {
                if (locator.hasPermission()) locate()
                else { waitingPermission = true; permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
            }, enabled = !busy && !waitingPermission, shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("saved_nearby_locate")) {
                Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(if (busy) "Определяем местоположение" else "Подсказать ближайший храм")
            }
            if (busy) TextButton(onClick = { locator.stop(); busy = false }) { Text("Отмена") }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            if (!busy && !precise && accuracy > 0) TextButton(onClick = {
                waitingPermission = true
                refinePermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }, enabled = !waitingPermission, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .testTag("saved_nearby_refine")) { Text("Уточнить местоположение") }
            suggested.forEach { result ->
                val church = requireNotNull(result.saved)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                TextButton(onClick = { onSelect(church.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                        Text(church.shortName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        val address = churchAddressLabel(church.city, church.address)
                        val detail = listOf(address, if (precise) nearbyDistanceLabel(result.distanceMeters, accuracy) else "")
                            .filter(String::isNotBlank).joinToString(" · ")
                        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp))
                }
            }
        }
    }
}
