package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreen(dark: Boolean, textSize: Int, onDarkChange: (Boolean) -> Unit,
    onTextSizeChange: (Int) -> Unit, onSoundSettings: () -> Unit, onSources: () -> Unit,
    onBack: () -> Unit, showBack: Boolean = true, bottomBar: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val installedVersion = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().substringBefore('-')
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { Column(Modifier.statusBarsPadding()) {
        if (showBack) PageHeader("Настройки", onBack)
    } }, bottomBar = bottomBar) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("settings_content"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (!showBack) item {
                Text("Настройки", Modifier.testTag("settings_title").semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge.copy(localeList = LocaleList("ru"),
                        hyphens = Hyphens.Auto, lineBreak = LineBreak.Heading))
            }
            item {
                SettingsGroup("Экран") {
                    Row(Modifier.fillMaxWidth().toggleable(value = dark, role = Role.Switch, onValueChange = onDarkChange)
                        .testTag("dark_switch").semantics { contentDescription = "Темный экран" }
                        .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            Row(Modifier.fillMaxWidth().selectable(selected = textSize == index, role = Role.RadioButton,
                                onClick = { onTextSizeChange(index) }).testTag("text_size_$index")
                                .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                RadioButton(selected = textSize == index, onClick = null)
                                Text(title, style = MaterialTheme.typography.bodyMedium)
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
                Text("Учитывается и размер шрифта телефона.", Modifier.padding(start = 4.dp, top = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                SettingsGroup("Тишина") {
                    GuideActionRow("Не беспокоить", "Выбрать исключения для звонков и будильников в настройках телефона",
                        Icons.Default.NotificationsOff, onSoundSettings, "sound_settings")
                }
            }
            item {
                Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                    GuideActionRow("О Феории", "Расписание, тексты и ваши данные", Icons.Default.Info, onSources, "open_sources")
                }
                Text("Феория · $installedVersion", Modifier.padding(start = 4.dp, top = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
fun SourcesScreen(sourceUrl: String?, contentNote: String?, onOpenUrl: (String) -> Unit, onBack: () -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = { Column(Modifier.statusBarsPadding()) { PageHeader("О Феории", onBack) } }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("sources_content"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                FeoriaBrand()
                Text("Феория (θεωρία) по-гречески означает «созерцание».", Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            item {
                SourceSection("Расписание храма") {
                    Text("Время начала берётся из расписания выбранного храма. На экране храма можно открыть источник и сверить дату, здание и последние изменения.")
                    Text("Постоянное расписание показывает, как обычно служат в этот день недели. На конкретную дату время может измениться.")
                    Text("Если точных сведений нет, Феория предлагает текст по местному времени, календарю и прошлым неделям. Для сравнения телефон хранит записи из публикаций этого храма за последние восемь недель. Подсказка не означает, что служба точно идёт.")
                }
            }
            item {
                SourceSection("Фото, PDF и личные отметки") {
                    Text("Выбранная афиша распознаётся на телефоне. Вы сверяете строку с оригиналом и подтверждаете одну дату, службу и время. В приложении сохраняется только ваша отметка для этого храма.")
                }
            }
            item {
                SourceSection("Тексты службы") {
                    Text("Феория загружает последование с «Азбуки веры» и дополнения церковного календаря с GitHub. Ссылки на тексты выбранной службы есть в настройках чтения.")
                    Text("Русский текст доступен для части фрагментов. В книге указано, откуда взят перевод. Есть также переводы Феории. В разделе «Смысл» собраны краткие объяснения.")
                    if (contentNote != null) Text("Прежний сохранённый путеводитель содержит краткий текст и редакторское русское изложение.")
                    sourceUrl?.let { url ->
                        TextButton(onClick = { onOpenUrl(url) }) { Text("Источник прежнего путеводителя") }
                    }
                }
            }
            item {
                SourceSection("Поиск храма и сайта") {
                    Text("Сначала поиск обращается к справочнику на телефоне. При сетевом поиске Photon и VK Maps Overpass получают запрос или приблизительный район. Без геолокации можно искать по названию и городу.")
                    Text("Сайт прихода помогают найти карта Московской Патриархии, «Елицы», епархиальные справочники, OpenStreetMap, «Паломник» Азбуки веры, Wikipedia и Wikidata. Если в карте указана страница храма во ВКонтакте, её можно открыть отдельно.")
                }
            }
            item {
                SourceSection("Чтение во время службы") {
                    Text("Автопрокрутка движется в выбранном темпе. Касание, прокрутка рукой или уход с экрана ставят её на паузу. Найти место можно по словам, а на совместимом телефоне — по короткому фрагменту звука.")
                    Text("Микрофон включается по вашей кнопке. Телефон распознаёт звук локально, записи не сохраняются. Хор и эхо могут помешать распознать слова. Состав и темп службы уточняйте в храме.")
                }
            }
            item {
                SourceSection("Что доступно без сети") {
                    Text("«Как проходит служба» работает сразу, даже без сети. Можно узнать часть службы по словам и посмотреть, что обычно следует дальше.")
                    Text("На телефоне хранятся загруженные книги, место чтения, сохранённые храмы и последние полученные расписания. Проверяйте, на какие даты они действуют. Для обновления расписания и открытия ссылок нужен интернет.")
                    Text("Личные отметки, настройки и кэш поиска также остаются на устройстве. Местоположение используется только при поиске поблизости.")
                }
            }
        }
    }
}

@Composable
private fun SourceSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary)
        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}
