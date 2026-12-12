package ru.liturgyguide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat

@Composable
fun SettingsScreen(dark: Boolean, textSize: Int, onDarkChange: (Boolean) -> Unit,
    onTextSizeChange: (Int) -> Unit, onSoundSettings: () -> Unit, onSources: () -> Unit,
    onBack: () -> Unit, showBack: Boolean = true, bottomBar: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val installedVersion = remember(context) {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName.orEmpty()} · сборка ${PackageInfoCompat.getLongVersionCode(info)}"
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { Column(Modifier.statusBarsPadding()) {
        if (showBack) PageHeader("Настройки", onBack)
    } }, bottomBar = bottomBar) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).guidePage().testTag("settings_content"), contentPadding = PaddingValues(GuideMetrics.pageInset),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            if (!showBack) item {
                Text("Настройки", Modifier.testTag("settings_title").semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge.copy(localeList = LocaleList("ru"),
                        hyphens = Hyphens.Auto, lineBreak = LineBreak.Heading))
            }
            item {
                SettingsGroup("Экран") {
                    Row(Modifier.fillMaxWidth().toggleable(value = dark, role = Role.Switch, onValueChange = onDarkChange)
                        .testTag("dark_switch").heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GuideMetrics.rowGap)) {
                        Icon(Icons.Default.DarkMode, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Темный экран", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Switch(checked = dark, onCheckedChange = null)
                    }
                }
            }
            item {
                SettingsGroup("Размер текста") {
                    Column(Modifier.selectableGroup()) {
                        listOf("Обычный", "Крупный", "Очень крупный").forEachIndexed { index, title ->
                            val selected = textSize == index
                            val colors = MaterialTheme.colorScheme
                            Row(Modifier.fillMaxWidth().background(if (selected) colors.primary else colors.surface)
                                .selectable(selected = selected, role = Role.RadioButton, onClick = { onTextSizeChange(index) })
                                .testTag("text_size_$index").heightIn(min = GuideMetrics.target).padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GuideMetrics.rowGap)) {
                                RadioButton(selected = selected, onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = colors.onPrimary))
                                Text(title, style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) colors.onPrimary else colors.onSurface)
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Пример из книги", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Господи, помилуй.", modifier = Modifier.testTag("settings_reading_sample"),
                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif,
                                fontSize = (21 + textSize * 2).sp, lineHeight = (32 + textSize * 3).sp, letterSpacing = 0.sp))
                    }
                }
                Text("Учитывается и размер шрифта телефона.", Modifier.padding(start = 4.dp, top = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                    Column {
                        GuideActionRow("Звук на телефоне", "Проверьте режим «Не беспокоить» в настройках Android",
                            Icons.Default.NotificationsOff, onSoundSettings, "sound_settings", external = true)
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        GuideActionRow("О Феории", "Работа без сети, источники и ваши данные", Icons.Default.Info, onSources, "open_sources")
                    }
                }
                Text("Феория · $installedVersion", Modifier.padding(start = 4.dp, top = 8.dp).testTag("settings_version"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

private enum class SourceQuestion(val title: String) {
    OFFLINE("Что работает без интернета?"),
    SCHEDULE("Как проверить время службы?"),
    READING("Как следить за текстом?"),
    SOUND("Что слышит микрофон?"),
    TEXT("Откуда берутся тексты?"),
    MAP("Как найти храм без геолокации?"),
    PHOTO("Сохраняется ли фото расписания?")
}

@Composable
fun SourcesScreen(sourceUrl: String?, contentNote: String?, onOpenUrl: (String) -> Unit, onBack: () -> Unit) {
    val list = rememberLazyListState()
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = { Column(Modifier.statusBarsPadding()) { PageHeader("О Феории", onBack) } }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).guidePage().testTag("sources_content"), state = list,
            contentPadding = PaddingValues(GuideMetrics.pageInset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FeoriaBrand()
                Text("Феория (θεωρία) по-гречески означает «созерцание».", Modifier.padding(top = 8.dp, bottom = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            itemsIndexed(SourceQuestion.entries, key = { _, question -> question.name }) { index, question ->
                var expanded by rememberSaveable { mutableStateOf(false) }
                val tag = "sources_${question.name.lowercase()}"
                Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                    Column {
                        Row(Modifier.fillMaxWidth().testTag(tag).semantics {
                            heading()
                            stateDescription = if (expanded) "Развернуто" else "Свернуто"
                        }.clickable(role = Role.Button, onClickLabel = if (expanded) "Свернуть" else "Показать ответ") {
                            expanded = !expanded
                            // Keep the question in view when the answer opens near the lower edge.
                            if (expanded) {
                                val layout = list.layoutInfo
                                val row = layout.visibleItemsInfo.firstOrNull { it.key == question.name }
                                if (row != null && row.offset + row.size > layout.viewportEndOffset / 2)
                                    list.requestScrollToItem(index + 1)
                            }
                        }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GuideMetrics.rowGap)) {
                            Text(question.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                                color = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null,
                                tint = MaterialTheme.colorScheme.primary)
                        }
                        if (expanded) Column(Modifier.testTag("${tag}_answer").padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(GuideMetrics.rowGap)) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                                SourceAnswer(question, sourceUrl, contentNote, onOpenUrl)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceAnswer(question: SourceQuestion, sourceUrl: String?, contentNote: String?, onOpenUrl: (String) -> Unit) {
    when (question) {
        SourceQuestion.OFFLINE -> {
            Text("На главном экране откройте «Путеводитель». Под заголовком «Как проходит служба» выберите службу. По знакомым словам можно узнать, что происходит сейчас и что будет дальше.")
            Text("На телефоне остаются загруженные книги, место чтения, сохранённые храмы и последние расписания. Проверяйте даты. Для обновления расписания и перехода по ссылкам нужен интернет.")
            Text("Личные отметки, настройки и кэш поиска тоже хранятся на телефоне.")
        }
        SourceQuestion.SCHEDULE -> {
            Text("В разделе «Храм» откройте источник расписания. Сверьте дату, время и здание. Постоянное расписание показывает обычное время по дням недели. На конкретную дату оно может измениться.")
            Text("Если точных сведений нет, Феория предлагает текст по местному времени, календарю и прошлым неделям. Это предположение. Службы в храме в это время может и не быть.")
            Text("Для сравнения телефон хранит записи из публикаций этого храма за последние восемь недель.")
        }
        SourceQuestion.READING -> {
            Text("Нажмите на треугольник внизу экрана и выберите удобный темп прокрутки. Если коснуться текста, прокрутить его вручную или уйти с экрана, прокрутка остановится.")
            Text("Чтобы вернуться к словам, которые слышите в храме, нажмите на лупу. На совместимом телефоне можно воспользоваться микрофоном.")
        }
        SourceQuestion.SOUND -> {
            Text("Микрофон включается только по вашему нажатию. Телефон распознаёт короткий фрагмент на самом устройстве. Запись не сохраняется.")
            Text("Хор и эхо могут помешать распознать слова. Состав и темп службы уточняйте в храме.")
        }
        SourceQuestion.TEXT -> {
            Text("Феория загружает порядок молитв с «Азбуки веры», а дополнения к церковному календарю — с GitHub. Ссылки на тексты выбранной службы есть в настройках чтения.")
            Text("На русский язык переведены отдельные фрагменты. В книге указан источник перевода. Есть и переводы Феории. В разделе «Смысл» собраны краткие объяснения.")
            if (contentNote != null) Text("Прежний сохранённый путеводитель содержит краткий текст и редакторское русское изложение.")
            sourceUrl?.let { url ->
                TextButton(onClick = { onOpenUrl(url) }, modifier = Modifier.heightIn(min = GuideMetrics.target).testTag("sources_legacy_link")) {
                    Text("Источник прежнего путеводителя", Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(20.dp))
                }
            }
        }
        SourceQuestion.MAP -> {
            Text("Введите название храма и город. Для такого поиска доступ к местоположению не нужен.")
            Text("Для поиска поблизости достаточно примерного местоположения. Точный доступ нужен для кнопки «Я в храме · добавить геометку». Храм можно сохранить и без неё.")
            Text("Сначала поиск обращается к справочнику на телефоне. При поиске в интернете Photon и VK Maps Overpass получают запрос или приблизительный район.")
            Text("Сайт прихода помогают найти карта Московской Патриархии, «Елицы», епархиальные справочники, OpenStreetMap, «Паломник» Азбуки веры, Wikipedia и Wikidata. Если в карте есть страница храма во ВКонтакте, её можно открыть отдельно.")
        }
        SourceQuestion.PHOTO -> {
            Text("Феория распознаёт фото или PDF на телефоне. Сверьте строку с оригиналом и подтвердите дату, службу и время. В приложении сохранится только ваша отметка для этого храма.")
        }
    }
}
