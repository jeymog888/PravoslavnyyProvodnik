package ru.liturgyguide.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

private val TempleObject.label get() = when (this) {
    TempleObject.CHALICE -> "Чаша"
    TempleObject.GOSPEL -> "Евангелие"
    TempleObject.CENSER -> "Кадило"
}

private val TempleObject.explanation get() = when (this) {
    TempleObject.CHALICE -> "Выглядит как высокий бокал на ножке. На литургии Чашу сначала проносят перед людьми. Позже из неё причащаются."
    TempleObject.GOSPEL -> "Книга о жизни и словах Иисуса Христа. Её можно узнать по украшенной обложке. На литургии сначала несут закрытую книгу, а позже читают из неё."
    TempleObject.CENSER -> "Металлический сосуд на цепочках. В него кладут ладан. Поднимающийся дым напоминает о молитве, обращённой к Богу."
}
private val objectExplanations = TempleObject.entries.map { it.explanation }

/** The object has a spoken label even at narrow widths. A selection only changes the caption. */
@Composable
internal fun TempleObjects(picked: TempleObject, choose: (TempleObject) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text("Выберите рисунок, чтобы узнать предмет.", style = MaterialTheme.typography.bodyMedium,
        color = colors.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TempleObject.entries.forEach { item ->
            val selected = picked == item
            Surface(selected = selected, onClick = { choose(item) }, shape = MaterialTheme.shapes.medium,
                color = if (selected) colors.primaryContainer else colors.surface,
                border = if (selected) BorderStroke(2.dp, colors.primary) else null,
                modifier = Modifier.weight(1f).heightIn(min = 96.dp).testTag("temple_object_${item.name}")
                    .semantics { role = Role.Tab; contentDescription = item.label }) {
                Box(Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
                    TempleObjectArt(item, Modifier.size(78.dp))
                    if (selected) HorizontalDivider(Modifier.width(24.dp).align(Alignment.BottomCenter),
                        thickness = 3.dp, color = colors.primary)
                }
            }
        }
    }
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(picked.label, Modifier.testTag("temple_object_title").semantics { heading() },
            style = MaterialTheme.typography.titleMedium, color = colors.primary)
        TempleExplanation(picked.explanation, objectExplanations, "temple_object_explanation")
    }
}
