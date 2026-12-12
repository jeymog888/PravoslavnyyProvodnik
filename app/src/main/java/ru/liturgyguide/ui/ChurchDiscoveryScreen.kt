package ru.liturgyguide.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.Church
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Subway
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.liturgyguide.service.ChurchLocator
import ru.liturgyguide.service.ChurchLocationSource
import ru.liturgyguide.service.ForegroundLocationResult
import ru.liturgyguide.service.LocationFailure
import ru.liturgyguide.service.ChurchSelectionResult
import ru.liturgyguide.service.SavedChurchCodec
import ru.liturgyguide.service.SavedChurchOrigin
import ru.liturgyguide.service.SavedChurchRecord
import ru.liturgyguide.service.discovery.*
import ru.liturgyguide.model.Parish
import ru.liturgyguide.service.ChurchDirectory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil

enum class ChurchSearchMode { NAME, CITY }

private enum class DiscoveryGroup(val title: String) {
    FAVORITES("Избранные"), SAVED("Сохранённые храмы"), CATALOG("В каталоге на телефоне")
}

private fun Parish.discoveryGroup(favorites: Set<String>) = when {
    id in favorites -> DiscoveryGroup.FAVORITES
    id.startsWith("custom:") || id.startsWith("osm:") -> DiscoveryGroup.SAVED
    else -> DiscoveryGroup.CATALOG
}

@Composable
private fun DiscoveryGroupTitle(group: DiscoveryGroup) {
    Text(group.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp)
            .testTag("discovery_group_${group.name}").semantics { heading() })
}

private data class NearbyResult(
    val rows: List<NearbyChurchChoice>,
    val map: DiscoveryResult.Success<DiscoveredChurch>?,
    val accuracy: Float,
    val precisePermission: Boolean,
    val radius: Int,
    val previousLocation: Boolean = false
) {
    val approximate get() = !precisePermission || accuracy > 100f
}

/** Owns one foreground request. A request generation also rejects non-cooperative late callbacks. */
@Stable
private class ChurchDiscoveryState(private val discovery: PlaceDiscovery, private val scope: CoroutineScope) {
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null); private set
    var locationFailure by mutableStateOf<LocationFailure?>(null); private set
    var cities by mutableStateOf<DiscoveryResult.Success<DiscoveryCity>?>(null); private set
    var churches by mutableStateOf<DiscoveryResult.Success<DiscoveredChurch>?>(null); private set
    var areaLabel by mutableStateOf(""); private set
    var cityName by mutableStateOf(""); private set
    var nearby by mutableStateOf<NearbyResult?>(null); private set
    var resultVersion by mutableIntStateOf(0); private set
    private var generation = 0
    private var job: Job? = null
    private var lastAttempt: (() -> Unit)? = null
    val canRetry: Boolean get() = lastAttempt != null
    fun retry() { lastAttempt?.invoke() }

    fun cancel(message: String? = null, clearResults: Boolean = false) {
        generation++
        job?.cancel(); job = null; busy = null
        this.message = message
        locationFailure = null
        if (clearResults) { cities = null; churches = null; areaLabel = ""; cityName = ""; nearby = null; lastAttempt = null }
    }
    fun current(token: Int) = token == generation
    private fun begin(label: String): Int {
        cancel(clearResults = true)
        busy = label; resultVersion++
        return generation
    }
    fun beginLocation(onRetry: () -> Unit): Int {
        cancel(clearResults = nearby == null)
        busy = "Определяем местоположение"
        resultVersion++
        lastAttempt = onRetry
        return generation
    }
    fun refinementDeclined(token: Int) {
        if (!current(token)) return
        busy = null
        message = if (nearby?.rows.isNullOrEmpty()) "Можно продолжить без точного местоположения. Найдите храм по названию."
            else "Точное место не определено. Можно выбрать храм из прежнего списка."
        if (nearby != null) lastAttempt = null
        resultVersion++
    }
    fun locationFailed(token: Int, failure: LocationFailure) {
        if (!current(token)) return
        busy = null; message = failure.message; locationFailure = failure; resultVersion++
    }
    fun invalidSelection() {
        message = "Не удалось открыть данные этого храма. Можно выбрать другой или добавить храм вручную"
        resultVersion++
    }
    fun searchCities(query: String) {
        val token = begin("Ищем город")
        lastAttempt = { searchCities(query) }
        job = scope.launch {
            try {
                val response = discovery.searchCities(query)
                if (!current(token)) return@launch
                when (response) {
                    is DiscoveryResult.Success -> cities = response
                    is DiscoveryResult.Failure -> message = discoveryError(response.reason)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current(token)) message = discoveryError(DiscoveryFailure.UNAVAILABLE) }
            finally { if (current(token)) { busy = null; resultVersion++ } }
        }
    }
    fun searchPlaces(query: String) {
        val token = begin(if (LandmarkSearch.parse(query) != null) "Ищем станцию и храмы рядом" else "Ищем по названию")
        lastAttempt = { searchPlaces(query) }
        areaLabel = "По запросу «${query.trim()}»"
        job = scope.launch {
            try {
                val response = discovery.searchPlaces(query)
                if (!current(token)) return@launch
                when (response) {
                    is DiscoveryResult.Success -> {
                        churches = response
                        response.landmark?.let { areaLabel = it.label; cityName = it.city }
                    }
                    is DiscoveryResult.Failure -> message = discoveryError(response.reason)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current(token)) message = discoveryError(DiscoveryFailure.UNAVAILABLE) }
            finally { if (current(token)) { busy = null; resultVersion++ } }
        }
    }
    fun searchNearby(center: GeoPoint, accuracy: Float, precise: Boolean, saved: List<Parish>) {
        val token = ++generation
        val radius = maxOf(3_000, ceil(accuracy / 1_000.0).toInt() * 1_000).coerceAtMost(5_000)
        busy = "Ищем храмы"
        // A new fix makes the previous distances unsafe, even while the map is still loading.
        val previous = nearby?.takeIf { it.rows.isNotEmpty() }?.copy(previousLocation = true)
        nearby = previous
        // Keep beginLocation's retry. A retry must reacquire permission and a new position.
        job = scope.launch {
            try {
                val response = try { discovery.findChurches(center, radius) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { DiscoveryResult.Failure(DiscoveryFailure.UNAVAILABLE) }
                if (!current(token)) return@launch
                val map = when (response) {
                    is DiscoveryResult.Success -> response
                    is DiscoveryResult.Failure -> null
                }
                val rows = nearbyChurchChoices(center, radius, map?.items.orEmpty(), saved)
                if (rows.isEmpty() && previous != null) {
                    message = if (map == null) "Карта недоступна. Среди сохранённых храмов поблизости ничего не нашлось."
                        else "Для нового места не удалось найти храмы."
                } else {
                    nearby = NearbyResult(rows, map, accuracy, precise, radius)
                    if (response is DiscoveryResult.Failure) message = when {
                        rows.isEmpty() -> discoveryError(response.reason)
                        response.reason == DiscoveryFailure.RATE_LIMITED -> "Поиск по карте временно ограничен. Список может быть неполным."
                        else -> "Карта недоступна. Список может быть неполным."
                    }
                }
            } finally {
                if (current(token)) { busy = null; resultVersion++ }
            }
        }
    }
    fun searchChurches(center: GeoPoint, label: String, city: String, radius: Int = 3_000,
        landmark: DiscoveryLandmark? = null, churchQuery: String = "") {
        val token = begin("Ищем храмы")
        lastAttempt = { searchChurches(center, label, city, radius, landmark, churchQuery) }
        areaLabel = label; cityName = city
        job = scope.launch {
            try {
                val response = if (landmark == null) discovery.findChurches(center, radius)
                    else discovery.findChurchesNearLandmark(landmark, churchQuery)
                if (!current(token)) return@launch
                when (response) {
                    is DiscoveryResult.Success -> churches = if (landmark == null) response else response.copy(
                        items = LandmarkSearch.rank(response.items, churchQuery, landmark.center), landmark = landmark,
                        landmarkChurchQuery = churchQuery, notice = "Сверьте название и адрес храма")
                    is DiscoveryResult.Failure -> message = discoveryError(response.reason)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current(token)) message = discoveryError(DiscoveryFailure.UNAVAILABLE) }
            finally { if (current(token)) { busy = null; resultVersion++ } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChurchDiscoveryScreen(discovery: PlaceDiscovery, onBack: () -> Unit,
    onSave: (SavedChurchRecord, onSelected: () -> Unit) -> ChurchSelectionResult, onOpenUrl: (String) -> Unit,
    onSelectionCancelled: () -> Unit = {}, query: String, onQueryChange: (String) -> Unit,
    mode: ChurchSearchMode, onModeChange: (ChurchSearchMode) -> Unit,
    savedChurches: List<Parish> = emptyList(),
    onSelectSaved: ((String, () -> Unit) -> ChurchSelectionResult)? = null,
    favorites: Set<String> = emptySet(), onToggleFavorite: ((String) -> Unit)? = null,
    locationSource: ChurchLocationSource? = null) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val state = remember(discovery, scope) { ChurchDiscoveryState(discovery, scope) }
    val locator = remember(context, locationSource) { locationSource ?: ChurchLocator(context) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scroll = rememberLazyListState()
    val queryFocus = remember { FocusRequester() }
    val controlsOffscreen by remember { derivedStateOf { scroll.firstVisibleItemIndex > 0 } }
    var focusAfterScroll by remember { mutableStateOf(false) }
    var nameFilter by rememberSaveable { mutableStateOf("") }
    var pendingPermission by remember { mutableStateOf<Int?>(null) }
    var pendingFine by remember { mutableStateOf<Int?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var draftCity by rememberSaveable { mutableStateOf("") }
    val manualDraft = rememberSaveableStateHolder()

    fun cancelSearch(clear: Boolean = false) {
        pendingPermission = null; pendingFine = null; locator.stop()
        state.cancel(if (clear) null else "Поиск остановлен. Можно попробовать снова или выбрать храм вручную", clear)
    }
    fun cancelImport() { onSelectionCancelled(); adding = false; manualDraft.removeState("manual_church") }
    fun startManualEntry() {
        draftCity = state.cityName.ifBlank { if (mode == ChurchSearchMode.CITY) query.trim() else "" }
        // Preserve the shortlist and its filter when a person backs out of the form.
        // Cancel any unfinished request so it cannot change the background unexpectedly.
        if (state.busy != null) cancelSearch(clear = true)
        focus.clearFocus()
        keyboard?.hide()
        manualDraft.removeState("manual_church")
        adding = true
    }
    fun leave() { onSelectionCancelled(); cancelSearch(); onBack() }
    fun locate(token: Int) {
        if (!state.current(token)) return
        locator.locateNearby locationResult@{ result ->
            if (!state.current(token)) return@locationResult
            when (result) {
                is ForegroundLocationResult.Failed -> state.locationFailed(token, result.reason)
                is ForegroundLocationResult.Located -> {
                    val location = result.fix
                    val accuracy = location.accuracyMeters
                    val center = GeoPoint(location.latitude, location.longitude)
                    if (!center.isValid || accuracy == null || !accuracy.isFinite() || accuracy <= 0f || accuracy > 5_000f) {
                        state.locationFailed(token, LocationFailure.INACCURATE)
                        return@locationResult
                    }
                    state.searchNearby(center, accuracy, locator.hasFinePermission(),
                        if (onSelectSaved != null) savedChurches else emptyList())
                }
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val token = pendingPermission
        pendingPermission = null
        if (token != null && state.current(token)) {
            if (granted) locate(token)
            else state.locationFailed(token, LocationFailure.PERMISSION)
        }
    }
    val finePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val token = pendingFine
        pendingFine = null
        if (token != null && state.current(token)) {
            if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true && locator.hasFinePermission()) locate(token)
            else state.refinementDeclined(token)
        }
    }
    fun startNearby(refine: Boolean = false) {
        focus.clearFocus(); keyboard?.hide(); pendingPermission = null; pendingFine = null; locator.stop()
        if (state.nearby == null) nameFilter = ""
        val token = state.beginLocation { startNearby() }
        when {
            refine && !locator.hasFinePermission() -> {
                pendingFine = token
                finePermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }
            locator.hasPermission() -> locate(token)
            else -> { pendingPermission = token; permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
        }
    }
    fun submitSearch() {
        if (query.trim().length < 2 || state.busy != null) return
        locator.stop(); pendingPermission = null; focus.clearFocus(); keyboard?.hide(); nameFilter = ""
        if (mode == ChurchSearchMode.NAME) state.searchPlaces(query) else state.searchCities(query)
    }
    fun changeMode(value: ChurchSearchMode) {
        if (value != mode) { cancelSearch(clear = true); nameFilter = ""; onModeChange(value) }
        scope.launch { scroll.animateScrollToItem(0) }
    }
    fun editSearch() {
        focus.clearFocus()
        if (state.busy != null) cancelSearch(clear = true)
        scope.launch {
            scroll.scrollToItem(0)
            focusAfterScroll = true
        }
    }
    DisposableEffect(state, locator, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                pendingPermission = null; pendingFine = null; locator.stop()
                state.cancel(if (state.busy != null) "Поиск остановлен после выхода из приложения" else null)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { pendingPermission = null; pendingFine = null; locator.stop(); state.cancel(); lifecycle.removeObserver(observer) }
    }
    val currentCancel by rememberUpdatedState(onSelectionCancelled)
    DisposableEffect(Unit) { onDispose { currentCancel() } }
    BackHandler { if (adding) cancelImport() else leave() }

    if (adding) GuideModalSheet(::cancelImport) {
        manualDraft.SaveableStateProvider("manual_church") {
            SavedChurchForm(onCancel = ::cancelImport, suggestedCity = draftCity, onSave = { record ->
                onSave(record) { adding = false; manualDraft.removeState("manual_church"); onQueryChange("") }
            })
        }
    }
    val savedGroups = remember(savedChurches, query, favorites) {
        ChurchDirectory.search(savedChurches, query, favorites)
            .groupBy { it.discoveryGroup(favorites) }
    }
    // Keep prepared parishes selectable even when a visitor has many personal records.
    val starred = savedGroups[DiscoveryGroup.FAVORITES].orEmpty().take(6)
    val personal = savedGroups[DiscoveryGroup.SAVED].orEmpty().take(6 - starred.size)
    val prepared = savedGroups[DiscoveryGroup.CATALOG].orEmpty().take(6)
    // Once a search answers, its results replace the initial preview instead of appearing
    // below six tall saved rows. Empty/failed searches keep the saved path available.
    val showSavedPreview = onSelectSaved != null && state.busy == null && state.cities?.items.isNullOrEmpty() &&
        state.nearby?.rows.isNullOrEmpty() &&
        state.churches?.items.isNullOrEmpty() && state.churches?.landmarkChoices.isNullOrEmpty()
    val visibleSavedIds = if (showSavedPreview) (starred + personal + prepared).map { it.id }.toSet() else emptySet()
    // The preview is limited; the identity check must include the whole directory.
    // Reimporting a sparse map record could erase its saved website and invalidate its schedule cache.
    val savedById = remember(savedChurches) { savedChurches.associateBy { it.id } }
    val previewQuery = query.trim().takeIf {
        mode == ChurchSearchMode.NAME && it.length >= 3 && state.busy == null && state.message == null &&
            state.cities == null && state.churches == null && state.nearby == null && !adding
    }.orEmpty()
    var suggestions by remember(discovery, previewQuery) { mutableStateOf(emptyList<DiscoveredChurch>()) }
    LaunchedEffect(discovery, previewQuery) {
        if (previewQuery.isNotEmpty() && discovery is CatalogPlaceDiscovery) {
            delay(350)
            suggestions = discovery.suggestPlaces(previewQuery)
        }
    }
    val preview = suggestions.filterNot { KnownChurchIdentity.existingFor(it, savedById)?.id in visibleSavedIds }
    val editingWithKeyboard = WindowInsets.isImeVisible
    fun choosePlace(place: DiscoveredChurch) {
        focus.clearFocus()
        keyboard?.hide()
        val saved = KnownChurchIdentity.existingFor(place, savedById)
        val selection = if (saved != null && onSelectSaved != null) onSelectSaved(saved.id) { onQueryChange("") }
            else place.toSavedChurch()?.let { record -> onSave(record) { onQueryChange("") } } ?: ChurchSelectionResult.FAILED
        if (selection == ChurchSelectionResult.FAILED || selection == ChurchSelectionResult.STALE) state.invalidSelection()
    }
    LaunchedEffect(state, state.resultVersion) {
        // A large-font search form may fill the viewport. Bring the response (including
        // loading, permission errors and an empty result) into view after an explicit search.
        // Editing/filtering does not change resultVersion and must not move the reader.
        if (state.resultVersion > 0) scroll.animateScrollToItem(1)
        // Navigation restores the list offset but not the previous network result set.
        // A fresh search must expose its query instead of reopening halfway down saved rows.
        else scroll.scrollToItem(0)
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                PageHeader("Найти храм", ::leave) {
                    if (controlsOffscreen) IconButton(onClick = ::editSearch, modifier = Modifier.testTag("discovery_edit_query")) {
                        Icon(Icons.Default.Search, "Изменить запрос")
                    }
                    IconButton(onClick = ::startManualEntry) { Icon(Icons.Default.Add, "Добавить храм вручную") }
                }
            }
        }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).navigationBarsPadding().imePadding().guidePage().testTag("discovery_content"), state = scroll,
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "search_controls") {
                LaunchedEffect(focusAfterScroll) {
                    if (focusAfterScroll) {
                        queryFocus.requestFocus()
                        keyboard?.show()
                        focusAfterScroll = false
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val largeText = LocalDensity.current.fontScale > 1.15f
                    ChurchSearchModePicker(mode) { value -> changeMode(value) }
                    OutlinedTextField(query, { value ->
                        if (value != query) { cancelSearch(clear = true); onQueryChange(value.take(DefaultPlaceDiscovery.MAX_QUERY_LENGTH)); nameFilter = "" }
                    }, label = { Text(when {
                            mode == ChurchSearchMode.CITY -> "Город или село"
                            largeText -> "Храм или адрес"
                            else -> "Название, улица или метро"
                        }) },
                        supportingText = if (query.trim().length == 1) {
                            { Text("Введите ещё один символ", Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                        } else null,
                        leadingIcon = if (largeText) null else { { Icon(Icons.Default.Search, null) } },
                        placeholder = { Text(when {
                            mode == ChurchSearchMode.CITY -> "Например, Торжок"
                            largeText -> "Улица, метро"
                            else -> "Например, метро Сухаревская"
                        }, style = MaterialTheme.typography.bodySmall) }, singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = {
                            cancelSearch(clear = true)
                            nameFilter = ""
                            onQueryChange("")
                            queryFocus.requestFocus()
                            keyboard?.show()
                        }) {
                            Icon(Icons.Default.Close, "Очистить поисковый запрос")
                        } }, modifier = Modifier.fillMaxWidth().focusRequester(queryFocus).testTag("discovery_query"))
                    DiscoverySearchActions(mode, query.trim().length, state.busy == null, ::submitSearch) { startNearby() }
                    // IME visibility may change while a result is under the user's finger.
                    // Keep the disclosure in the layout when the keyboard animates.
                    Text(if (query.isBlank()) "Сначала ищем на телефоне. При необходимости отправим в поиск запрос или примерный район."
                        else "Для поиска в сети можем отправить запрос или примерный район.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("discovery_privacy"))
                }
            }
            if (state.busy != null) item(key = "search_loading") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(requireNotNull(state.busy), Modifier.weight(1f).testTag("discovery_loading")
                            .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { cancelSearch() }, modifier = Modifier.heightIn(min = 48.dp).testTag("discovery_cancel")) { Text("Отменить") }
                    }
                }
            }
            state.message?.let { message -> item(key = "search_message") {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.small) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(message, modifier = Modifier.testTag("discovery_message").semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium)
                        if (state.locationFailure == LocationFailure.DISABLED) Button(onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }.onFailure {
                                state.cancel("Не удалось открыть настройки телефона. Можно найти храм по названию")
                            }
                        }, modifier = Modifier.heightIn(min = 48.dp).testTag("discovery_location_settings")) { Text("Включить местоположение") }
                        if (state.locationFailure == LocationFailure.INACCURATE && state.nearby == null && !locator.hasFinePermission()) {
                            Text("Можно разрешить точное местоположение или продолжить без него.",
                                style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { startNearby(refine = true) }, shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("discovery_refine_location")) {
                                Text("Уточнить местоположение")
                            }
                        }
                        if (state.canRetry) OutlinedButton(onClick = { state.retry() }, modifier = Modifier.heightIn(min = 48.dp).testTag("discovery_retry")) { Text("Повторить поиск") }
                        if (state.locationFailure != null) TextButton(onClick = {
                            changeMode(ChurchSearchMode.NAME)
                            editSearch()
                        }, modifier = Modifier.heightIn(min = 48.dp).testTag("discovery_without_location")) {
                            Text("Найти по названию")
                        }
                    }
                }
            } }
            state.cities?.let { result ->
                val subtitles = discoveryChoiceSubtitles(result.items.map { city ->
                    DiscoveryPlaceLabel(city.id, city.name, discoveryPlaceContext(
                        listOf(city.region, city.contextLabel), city.country, city.center), city.center)
                })
                item(key = "cities_heading") {
                    Text(if (result.items.isEmpty()) "Город не найден" else "Выберите город", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.testTag("discovery_city_heading").semantics { heading() })
                    CacheNotice(result.cacheStatus, result.fetchedAtEpochMillis)
                    if (result.items.isEmpty()) Text("Уточните название или добавьте храм вручную", style = MaterialTheme.typography.bodyMedium)
                }
                items(result.items, key = { "city:${it.id}" }) { city ->
                    DiscoveryRow(city.name, subtitles.getValue(city.id), "discovery_city_${city.id}", icon = Icons.Outlined.LocationOn) {
                        focus.clearFocus(); keyboard?.hide(); nameFilter = ""
                        state.searchChurches(city.center, listOf(city.name, city.region).filter(String::isNotBlank).distinct().joinToString(" · "), city.name)
                    }
                }
            }
            state.nearby?.let { result ->
                val filtered = filterNearbyResults(result.rows, nameFilter)
                item(key = "nearby_heading") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NearbyHeading(result, state.busy == null) { startNearby(refine = true) }
                        if (result.rows.size > 5 || nameFilter.isNotBlank())
                            ResultFilter(nameFilter, nearby = true) { nameFilter = it }
                    }
                }
                if (filtered.isEmpty()) item(key = "nearby_empty") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (nameFilter.isNotBlank()) "В списке нет совпадений" else "Попробуйте поиск по названию или адресу",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("discovery_empty")
                                .semantics { liveRegion = LiveRegionMode.Polite })
                        if (nameFilter.isNotBlank()) TextButton(onClick = { nameFilter = ""; focus.clearFocus(); keyboard?.hide() },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("discovery_clear_filter")) { Text("Показать весь список") }
                        else TextButton(onClick = ::editSearch, modifier = Modifier.heightIn(min = 48.dp)
                            .testTag("discovery_refine")) { Text("Изменить запрос") }
                    }
                }
                val labels = churchResultLabels(filtered.mapNotNull { it.place })
                val names = filtered.groupingBy { it.title.trim().lowercase(Locale.ROOT) }.eachCount()
                items(filtered, key = { "nearby:${it.id}" }) { row ->
                    val saved = row.saved
                    val place = row.place
                    val group = saved?.discoveryGroup(favorites)
                    val icon = when (group) {
                        DiscoveryGroup.FAVORITES -> Icons.Default.Star
                        DiscoveryGroup.SAVED -> Icons.Outlined.Bookmark
                        else -> Icons.Outlined.Church
                    }
                    val distance = if (result.precisePermission && !result.previousLocation)
                        nearbyDistanceLabel(row.distanceMeters, result.accuracy) else ""
                    val address = if (place != null) labels.getValue(place.id) else churchAddressLine(requireNotNull(saved))
                    val detail = nearbyResultDetail(row, nameFilter, address, distance, favorites)
                    if (place != null) DiscoveryChurchRow(place, detail, "discovery_church_${place.id}",
                        place.address.isBlank() || names.getValue(row.title.trim().lowercase(Locale.ROOT)) > 1, onOpenUrl,
                        onChoose = {
                            if (state.busy != null) cancelSearch()
                            choosePlace(it)
                        }, icon = icon)
                    else if (saved != null && onSelectSaved != null) DiscoveryRow(saved.shortName, detail,
                        "discovery_saved_${saved.id}", icon = icon) {
                        if (state.busy != null) cancelSearch()
                        focus.clearFocus(); keyboard?.hide()
                        val selection = onSelectSaved(saved.id) { onQueryChange("") }
                        if (selection == ChurchSelectionResult.FAILED || selection == ChurchSelectionResult.STALE) state.invalidSelection()
                    }
                }
            }
            state.churches?.let { result ->
                val byName = result.provider in setOf(DiscoveryProvider.PHOTON, DiscoveryProvider.LOCAL_CATALOG) && result.queryCenter == null
                val nearbyByName = result.provider == DiscoveryProvider.PHOTON && result.queryCenter != null
                val filtered = filterChurchResults(result.items, nameFilter)
                if (result.landmarkChoices.isNotEmpty()) {
                    val subtitles = discoveryChoiceSubtitles(result.landmarkChoices.map { landmark ->
                        DiscoveryPlaceLabel(landmark.id, landmark.name, discoveryPlaceContext(
                            listOf(landmark.city, landmark.network, landmark.region, landmark.contextLabel,
                                discoveryMapColour(landmark.mapColour)), landmark.country, landmark.center), landmark.center)
                    })
                    item(key = "landmark_heading") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Уточните станцию", style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.testTag("discovery_landmark_heading").semantics { heading() })
                            Text("Выберите нужное место, чтобы найти храмы вокруг него", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    items(result.landmarkChoices, key = { "landmark:${it.id}" }) { landmark ->
                        DiscoveryRow(landmark.name, subtitles.getValue(landmark.id), "discovery_landmark_${landmark.id}", icon = Icons.Outlined.Subway) {
                            focus.clearFocus(); keyboard?.hide(); nameFilter = ""
                            state.searchChurches(landmark.center, landmark.label, landmark.city,
                                DefaultPlaceDiscovery.LANDMARK_RADIUS_METERS, landmark = landmark, churchQuery = result.landmarkChurchQuery)
                        }
                    }
                }
                if (result.items.isNotEmpty()) item(key = "results_heading") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(state.areaLabel, style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.testTag("discovery_result_title").semantics { heading() })
                        Text(discoveryResultCaption(result, approximate = false), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag(when {
                                result.provider == DiscoveryProvider.LOCAL_CATALOG -> "discovery_catalog_notice"
                                nearbyByName -> "discovery_nearby_notice"
                                byName && result.notice != null -> "discovery_result_notice"
                                byName -> "discovery_name_notice"
                                else -> "discovery_area"
                            }))
                        CacheNotice(result.cacheStatus, result.fetchedAtEpochMillis)
                        if (result.items.size > 5 || nameFilter.isNotBlank()) ResultFilter(nameFilter) { nameFilter = it }
                    }
                }
                if (result.landmarkChoices.isEmpty() && filtered.isEmpty() && (result.items.isEmpty() || nameFilter.isNotBlank())) item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (result.items.isEmpty()) {
                            if (visibleSavedIds.isNotEmpty()) "Поиск не дал новых результатов"
                            else if (byName) "По этому названию ничего не найдено"
                            else if (nearbyByName) "По названиям рядом ничего не найдено"
                            else "В этом районе храмы не найдены"
                        } else "Нет храма с таким названием в найденном списке",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("discovery_empty")
                                .semantics { liveRegion = LiveRegionMode.Polite })
                        if (result.items.isEmpty()) result.notice?.takeIf(String::isNotBlank)?.let { notice ->
                            Text(notice, style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.testTag("discovery_result_notice"))
                        }
                        if (nameFilter.isNotBlank()) {
                            TextButton(onClick = { nameFilter = ""; focus.clearFocus(); keyboard?.hide() },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("discovery_clear_filter")) {
                                Text("Показать весь список")
                            }
                        } else if (visibleSavedIds.isNotEmpty()) {
                            Text("Выберите сохранённый храм ниже или уточните поиск", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            TextButton(onClick = ::editSearch, modifier = Modifier.heightIn(min = 48.dp).testTag("discovery_refine")) {
                                Text(if (byName) "Уточнить название или город" else "Изменить запрос")
                            }
                        }
                    }
                }
                val labels = churchResultLabels(filtered)
                val names = filtered.groupingBy { it.name.trim().lowercase(Locale.ROOT) }.eachCount()
                items(filtered, key = { "network:${it.id}" }) { church ->
                    val showMap = church.address.isBlank() || names.getValue(church.name.trim().lowercase(Locale.ROOT)) > 1
                    DiscoveryChurchRow(church, labels.getValue(church.id), "discovery_church_${church.id}", showMap, onOpenUrl, ::choosePlace)
                }
            }
            if (showSavedPreview && onSelectSaved != null) {
                for ((group, rows) in listOf(DiscoveryGroup.FAVORITES to starred, DiscoveryGroup.SAVED to personal,
                    DiscoveryGroup.CATALOG to prepared)) {
                    if (rows.isEmpty()) continue
                    item(key = group.name) { DiscoveryGroupTitle(group) }
                    items(rows, key = { "saved:${it.id}" }) { saved ->
                        DiscoveryRow(saved.shortName, churchAddressLabel(saved.city, saved.address), "discovery_saved_${saved.id}",
                            trailing = {
                                if (onToggleFavorite != null) IconButton(onClick = { onToggleFavorite(saved.id) },
                                    modifier = Modifier.size(48.dp).testTag("favorite_${saved.id}").semantics {
                                        stateDescription = if (saved.id in favorites) "В избранном" else "Не в избранном"
                                    }) {
                                    Icon(if (saved.id in favorites) Icons.Default.Star else Icons.Default.StarBorder,
                                        if (saved.id in favorites) "Убрать из избранного: ${saved.shortName}" else "В избранное: ${saved.shortName}",
                                        tint = if (saved.id in favorites) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }) {
                            focus.clearFocus(); keyboard?.hide()
                            val result = onSelectSaved(saved.id) { onQueryChange("") }
                            if (result == ChurchSelectionResult.FAILED || result == ChurchSelectionResult.STALE) state.invalidSelection()
                        }
                    }
                }
            }
            if (preview.isNotEmpty()) {
                if (!showSavedPreview || prepared.isEmpty())
                    item(key = "catalog_preview_heading") { DiscoveryGroupTitle(DiscoveryGroup.CATALOG) }
                val labels = churchResultLabels(preview)
                items(preview, key = { "preview:${it.id}" }) { place ->
                    DiscoveryChurchRow(place, labels.getValue(place.id), "discovery_suggestion_${place.id}",
                        showMap = place.address.isBlank() || preview.count { it.name.equals(place.name, true) } > 1,
                        onOpenUrl = onOpenUrl, onChoose = ::choosePlace)
                }
            }
            item(key = "manual_and_sources") {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // This is a local directory status only. Do not interrupt typing or obscure a failed lookup.
                    if (!editingWithKeyboard && showSavedPreview && previewQuery.isNotEmpty() && savedGroups.isEmpty()) {
                        Text("В сохраненных храмах совпадений нет", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("discovery_saved_empty"))
                    }
                    TextButton(onClick = ::startManualEntry, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("discovery_manual")) {
                        Icon(Icons.Default.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text("Добавить храм вручную")
                    }
                    TextButton(onClick = {
                        val mapQuery = if (mode == ChurchSearchMode.NAME && query.isNotBlank()) query.trim() else "православный храм " + query.trim()
                        onOpenUrl("geo:0,0?q=" + Uri.encode(mapQuery))
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("discovery_maps")) {
                        Icon(Icons.Outlined.Map, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text("Посмотреть в картах")
                    }
                    Text(DefaultPlaceDiscovery.ATTRIBUTION, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp))
                    TextButton(onClick = { onOpenUrl(DefaultPlaceDiscovery.COPYRIGHT_URL) }, modifier = Modifier.heightIn(min = 48.dp).testTag("discovery_attribution")) { Text("Об источнике данных") }
                }
            }
        }
    }
}

@Composable
private fun NearbyHeading(result: NearbyResult, idle: Boolean, refine: () -> Unit) {
    val map = result.map
    Text(if (result.previousLocation) "Прежние результаты" else "Рядом с вами", style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.testTag("discovery_result_title").semantics { heading() })
    val scope = if (map == null) "Только храмы с телефона" else "До ${result.radius / 1000} км"
    val detail = if (result.approximate) "Место определено примерно. Ближайший храм может быть ниже в списке."
        else "Сначала ближайшие по прямой."
    val order = if (result.previousLocation) "Список для предыдущего местоположения. Расстояния скрыты."
        else "$scope · $detail"
    Text(order, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("discovery_order")
        .semantics { liveRegion = LiveRegionMode.Polite })
    if (result.approximate && !result.previousLocation) {
        OutlinedButton(onClick = refine, enabled = idle, shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("discovery_refine_location")) {
            Text("Уточнить местоположение")
        }
        if (!result.precisePermission) Text("Можно разрешить точное местоположение или продолжить без него.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (map != null) {
        val source = when (map.provider) {
            DiscoveryProvider.PHOTON -> "На карте список может быть неполным. Сверьте адрес и уточните, православный ли это храм."
            DiscoveryProvider.LOCAL_CATALOG -> "В каталоге могут быть не все храмы. Сверьте адрес."
            DiscoveryProvider.VK_MAPS -> "На карте могут быть не все храмы. Сверьте адрес."
        }
        Text(source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(when (map.provider) {
                DiscoveryProvider.PHOTON -> "discovery_nearby_notice"
                DiscoveryProvider.LOCAL_CATALOG -> "discovery_catalog_notice"
                else -> "discovery_area"
            }))
        CacheNotice(map.cacheStatus, map.fetchedAtEpochMillis)
    }
}

@Composable
private fun ResultFilter(query: String, nearby: Boolean = false, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(query, { onChange(it.take(160)) },
        label = { Text(if (nearby) "Найти в этом списке" else "В этом списке") },
        placeholder = { Text("Храм или улица") }, singleLine = true,
        shape = MaterialTheme.shapes.medium,
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) {
            Icon(Icons.Default.Close, "Очистить фильтр")
        } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); keyboard?.hide() }),
        modifier = Modifier.fillMaxWidth().testTag("discovery_name_filter"))
}

@Composable
private fun DiscoveryChurchRow(church: DiscoveredChurch, location: String, tag: String, showMap: Boolean,
    onOpenUrl: (String) -> Unit, onChoose: (DiscoveredChurch) -> Unit, icon: ImageVector = Icons.Outlined.Church) {
    val mapAction: (@Composable () -> Unit)? = if (showMap) {
        {
            IconButton(onClick = { onOpenUrl(church.sourceUrl) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Map, "Показать на карте: ${church.name}", tint = MaterialTheme.colorScheme.primary)
            }
        }
    } else null
    DiscoveryRow(church.name, location, tag, icon = icon, trailing = mapAction) { onChoose(church) }
}

private fun churchResultLabels(churches: List<DiscoveredChurch>) = discoveryChoiceSubtitles(churches.map { church ->
    val location = discoveryPlaceContext(listOf(churchAddressLabel(church.city, church.address), church.region), church.country, church.center)
    DiscoveryPlaceLabel(church.id, church.name, location, church.center)
})

@Composable
private fun DiscoveryRow(title: String, subtitle: String, tag: String, icon: ImageVector = Icons.Outlined.Church,
    trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Selection and favorite are separate touch targets. A star must never
            // choose another church or trigger the reading-reset confirmation.
            Row(Modifier.weight(1f).heightIn(min = 64.dp).clickable(onClick = onClick).semantics { role = Role.Button }
                .testTag(tag).padding(start = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (LocalDensity.current.fontScale < 1.4f) {
                    Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (trailing == null && LocalDensity.current.fontScale < 1.4f) Icon(Icons.Default.ChevronRight, null,
                    Modifier.padding(end = 8.dp).size(19.dp), tint = MaterialTheme.colorScheme.primary)
            }
            trailing?.invoke()
        }
    }
}

private val churchWordSeparator = Regex("[^\\p{L}\\p{N}]+")

private fun String.nearbyKey() = lowercase(Locale.ROOT).replace('ё', 'е')
private fun nearbyWords(query: String) = query.nearbyKey().split(churchWordSeparator).filter(String::isNotBlank)

/** When the map uses a different name, reveal only the saved fields that explain a match.
 * The map address remains visible, including when a saved address differs from it. */
internal fun nearbyResultDetail(row: NearbyChurchChoice, query: String, address: String,
    distance: String, favorites: Set<String>): String {
    val saved = row.saved
    val group = saved?.discoveryGroup(favorites)
    if (saved != null && query.isNotBlank()) {
        val visible = "${row.title} $address".nearbyKey()
        val missing = nearbyWords(query).filterNot(visible::contains).toMutableSet()
        if (missing.isNotEmpty()) {
            val names = listOf(saved.shortName, saved.name).distinct()
                .sortedByDescending { missing.count(it.nearbyKey()::contains) }
            val matches = buildList {
                for (value in names + churchAddressLine(saved)) {
                    if (missing.removeAll(value.nearbyKey()::contains)) add(value)
                    if (missing.isEmpty()) break
                }
            }
            if (matches.isNotEmpty()) {
                val origin = when (group) {
                    DiscoveryGroup.FAVORITES -> "В избранном"
                    DiscoveryGroup.SAVED -> "В сохранённых"
                    else -> "В каталоге"
                }
                val location = listOf(distance, address).filter(String::isNotBlank).joinToString(" · ")
                return listOf(location, origin + " — " + matches.joinToString(" · "))
                    .filter(String::isNotBlank).joinToString("\n")
            }
        }
    }
    val marker = when (group) {
        DiscoveryGroup.FAVORITES -> "В избранном"
        DiscoveryGroup.SAVED -> "Сохранён"
        else -> ""
    }
    val summary = listOf(distance, marker).filter(String::isNotBlank).joinToString(" · ")
    val separator = if (distance.isNotBlank() && marker.isNotBlank()) "\n" else " · "
    return listOf(summary, address).filter(String::isNotBlank).joinToString(separator)
}

/** A known building can have different names on the map and in a personal card. */
internal fun filterNearbyResults(rows: List<NearbyChurchChoice>, query: String): List<NearbyChurchChoice> {
    val words = nearbyWords(query)
    if (words.isEmpty()) return rows
    return rows.filter { row ->
        val text = listOfNotNull(row.place?.name, row.place?.city, row.place?.address, row.place?.region,
            row.saved?.name, row.saved?.shortName, row.saved?.city, row.saved?.address)
            .joinToString(" ").nearbyKey()
        words.all(text::contains)
    }
}

/** Match words in any order across the name, town and street, without a second request. */
internal fun filterChurchResults(items: List<DiscoveredChurch>, query: String): List<DiscoveredChurch> {
    val parts = query.lowercase(Locale.ROOT).replace('ё', 'е').split(churchWordSeparator).filter(String::isNotBlank)
    if (parts.isEmpty()) return items
    return items.filter { church ->
        val searchable = "${church.name} ${church.city} ${church.address} ${church.region}".lowercase(Locale.ROOT).replace('ё', 'е')
        parts.all(searchable::contains)
    }
}

private val cityPrefix = Regex("^(?:г\\.|город)\\s+", RegexOption.IGNORE_CASE)
private val districtPrefix = Regex("^(?:мкр\\.?|микрорайон)\\s+", RegexOption.IGNORE_CASE)

/** Display only. Drop a locality only if every part occurs in order in the full address.
 * A street name, a longer place name or a district alone cannot stand in for the city. */
internal fun churchAddressLabel(city: String, address: String): String {
    val locality = city.trim()
    val full = address.trim()
    if (locality.isEmpty()) return full
    if (full.isEmpty()) return locality
    val places = locality.split(',').map(String::trim)
    val parts = full.split(',').map(String::trim)
    val included = (0..parts.size - places.size).any { start ->
        places.indices.all { index ->
            val part = parts[start + index]
            val prefix = if (index == 0) cityPrefix else districtPrefix
            places[index].isNotEmpty() && (part.equals(places[index], ignoreCase = true) ||
                prefix.replaceFirst(part, "").equals(places[index], ignoreCase = true))
        }
    }
    return if (included) full else "$locality · $full"
}

@Composable
private fun DiscoverySearchActions(mode: ChurchSearchMode, queryLength: Int, idle: Boolean,
    submit: () -> Unit, nearby: () -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    if (queryLength == 0) {
        OutlinedButton(onClick = nearby, enabled = idle, shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("discovery_nearby")) {
            Icon(Icons.Default.MyLocation, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Рядом со мной")
        }
        return
    }
    @Composable fun search(modifier: Modifier) {
        Button(onClick = submit, enabled = queryLength >= 2 && idle, shape = MaterialTheme.shapes.small,
            modifier = modifier.heightIn(min = 48.dp).testTag("discovery_submit")) {
            Text(if (mode == ChurchSearchMode.NAME) "Найти" else "Найти город")
        }
    }
    @Composable fun location(modifier: Modifier) {
        TextButton(onClick = nearby, enabled = idle, modifier = modifier.heightIn(min = 48.dp).testTag("discovery_nearby")) {
            Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Рядом со мной")
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 300.dp * fontScale.coerceAtLeast(1f)) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            search(Modifier.fillMaxWidth()); location(Modifier.fillMaxWidth())
        }
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            search(Modifier.weight(1f))
            location(Modifier.weight(1.15f))
        }
    }
}

@Composable
private fun CacheNotice(status: DiscoveryCacheStatus, fetchedAt: Long) {
    if (status == DiscoveryCacheStatus.FRESH_NETWORK) return
    val date = runCatching { Instant.ofEpochMilli(fetchedAt).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(if (status == DiscoveryCacheStatus.LOCAL_SNAPSHOT) "d MMMM uuuu" else "d MMMM, HH:mm",
            Locale.forLanguageTag("ru"))) }.getOrDefault("")
    Text((when (status) {
        DiscoveryCacheStatus.LOCAL_SNAPSHOT -> "Каталог на телефоне. Данные"
        DiscoveryCacheStatus.STALE_CACHE -> "Не удалось обновить. Сохраненные результаты"
        else -> "Сохраненные результаты"
    }) +
        if (date.isBlank()) "" else " от $date", style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag("discovery_cache_notice"), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal fun DiscoveredChurch.toSavedChurch(): SavedChurchRecord? {
    fun clean(value: String): String = value.replace(Regex("\\s+"), " ").trim()
    val churchTimezone = ChurchTimeZone.at(center) ?: return null
    // The center of a search area is not evidence that every nearby church is in that city.
    return SavedChurchCodec.validated(SavedChurchRecord(id, clean(name), clean(city),
        clean(address), churchTimezone, center.latitude, center.longitude,
        origin = SavedChurchOrigin.OPEN_STREET_MAP, website = website.orEmpty(), sourceUrl = sourceUrl,
        phone = phone, vkUrl = vkUrl))
}

private fun discoveryError(reason: DiscoveryFailure): String = when (reason) {
    DiscoveryFailure.INVALID_QUERY -> "Проверьте поисковый запрос: нужно хотя бы два символа"
    DiscoveryFailure.TIMEOUT -> "Сервис не успел ответить. Попробуйте еще раз или выберите храм вручную"
    DiscoveryFailure.RATE_LIMITED -> "Поиск временно ограничен. Попробуйте чуть позже"
    DiscoveryFailure.BUSY -> "Поиск уже выполняется. Можно отменить его и попробовать снова"
    DiscoveryFailure.TOO_LARGE, DiscoveryFailure.INVALID_RESPONSE -> "Не удалось прочитать данные карты. Можно выбрать храм вручную"
    DiscoveryFailure.SERVER_UNAVAILABLE -> "Сервис поиска временно недоступен. Попробуйте еще раз или добавьте храм вручную"
    DiscoveryFailure.UNAVAILABLE -> "Не удалось связаться с сервисом поиска. Проверьте подключение или добавьте храм вручную"
}

/** Keep source limitations in one caption; a failed station lookup must not disappear. */
internal fun discoveryResultCaption(result: DiscoveryResult.Success<DiscoveredChurch>, approximate: Boolean): String {
    val area = buildList {
        if (result.queryCenter != null) add("В радиусе ${(result.radiusMeters ?: 3_000) / 1_000} км")
        if (approximate) add("местоположение приблизительное")
        if (result.queryCenter != null && result.provider != DiscoveryProvider.LOCAL_CATALOG) add("список может быть неполным")
    }.joinToString("; ")
    val sourceNotice = result.notice?.takeUnless { it in setOf(
        "Рядом может быть несколько храмов с похожим названием. Сверьте адрес", "Сверьте название и адрес храма") }
    val verification = if (result.provider == DiscoveryProvider.PHOTON && result.queryCenter != null)
        "Сверьте название и адрес православного храма" else "Сверьте название и адрес храма"
    return listOf(area, sourceNotice ?: verification).filter(String::isNotBlank).joinToString(". ")
}

/** Preserve whole labels at accessibility text sizes instead of splitting a word into letters. */
@Composable
private fun ChurchSearchModePicker(mode: ChurchSearchMode, onChange: (ChurchSearchMode) -> Unit) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cellWidth = (constraints.maxWidth - with(density) { 12.dp.roundToPx() }) / 2
        val textWidth = (cellWidth - with(density) { 32.dp.roundToPx() }).coerceAtLeast(1)
        val stacked = listOf("По названию", "По городу").any {
            measurer.measure(it, style, constraints = Constraints(maxWidth = textWidth)).lineCount > 1
        }
        @Composable fun choice(value: ChurchSearchMode, label: String, tag: String, modifier: Modifier) {
            GuideTab(mode == value, { onChange(value) }, modifier.testTag(tag)) {
                Text(label, style = style, modifier = Modifier.padding(horizontal = 12.dp)
                    .padding(top = 10.dp, bottom = 14.dp).testTag("${tag}_label"))
            }
        }
        if (stacked) Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            choice(ChurchSearchMode.NAME, "По названию", "discovery_mode_name", Modifier.fillMaxWidth())
            choice(ChurchSearchMode.CITY, "По городу", "discovery_mode_city", Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choice(ChurchSearchMode.NAME, "По названию", "discovery_mode_name", Modifier.weight(1f))
            choice(ChurchSearchMode.CITY, "По городу", "discovery_mode_city", Modifier.weight(1f))
        }
    }
}

private val discoveryCountryCodes = Locale.getISOCountries().toSet()

/** A transport network is an orientation label, never an inferred administrative city. */
private fun discoveryPlaceContext(labels: List<String>, country: String, center: GeoPoint): String {
    val published = labels.filter(String::isNotBlank).distinct()
    val code = country.uppercase(Locale.ROOT)
    val countryName = if (code in discoveryCountryCodes) Locale("", code).getDisplayCountry(Locale.forLanguageTag("ru")) else country
    val location = if (published.isEmpty()) listOf(String.format(Locale.US,
        "Координаты: %.3f, %.3f", center.latitude, center.longitude)) else published
    return (location + countryName).filter(String::isNotBlank).distinct().joinToString(" · ")
}

private data class DiscoveryPlaceLabel(val id: String, val name: String, val context: String, val center: GeoPoint)

/** Only identical visible choices need a precise public map position. Never request phone location. */
private fun discoveryChoiceSubtitles(items: List<DiscoveryPlaceLabel>): Map<String, String> {
    val counts = items.groupingBy { it.name to it.context }.eachCount()
    return items.associate { item -> item.id to if (counts.getValue(item.name to item.context) > 1)
        listOf(item.context, String.format(Locale.US, "Координаты: %.5f, %.5f", item.center.latitude, item.center.longitude))
            .filter(String::isNotBlank).joinToString(" · ") else item.context }
}

/** Describe the published colour itself, without inventing a route name or number. */
private fun discoveryMapColour(raw: String): String {
    val names = raw.lowercase(Locale.ROOT).split(';').map { value -> when (value.trim()) {
        "red" -> "красный"; "green" -> "зеленый"; "blue" -> "синий"; "orange" -> "оранжевый"
        "yellow" -> "желтый"; "violet" -> "фиолетовый"; "purple" -> "пурпурный"; "brown" -> "коричневый"
        "lightblue" -> "голубой"; "#82c0c0" -> "бирюзовый"; "#b4d445" -> "салатовый"; "#a0a2a3" -> "серый"
        "#03795f" -> "темно-зеленый"; "#ffcbdb" -> "розовый"; "#bac8e8" -> "светло-сиреневый"; "#474a51" -> "темно-серый"
        else -> return ""
    } }.distinct()
    return "На схеме: " + names.joinToString(", ")
}
