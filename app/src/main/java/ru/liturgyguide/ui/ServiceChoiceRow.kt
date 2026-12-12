package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.WorshipKind

internal val guideServices = listOf(WorshipKind.LITURGY, WorshipKind.VIGIL, WorshipKind.VESPERS, WorshipKind.MATINS)
internal val guideHours = listOf(WorshipKind.HOUR1, WorshipKind.HOUR3, WorshipKind.HOUR6, WorshipKind.HOUR9)

/** The same symbols and order in the dated catalogue, undated guide and example picker.
 * A dated book opens immediately. Only the example picker has a persistent selection. */
@Composable
internal fun ServiceChoiceRow(
    kind: WorshipKind, hint: String, tag: String, first: Boolean, last: Boolean,
    checked: Boolean? = null, evening: Boolean = false, onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val accent = checked == true
    val shape = MaterialTheme.shapes.medium
    val edge = CornerSize(0.dp)
    val symbol = when (kind) {
        WorshipKind.LITURGY -> GuideSign.CUP
        WorshipKind.VIGIL -> GuideSign.FLAME
        WorshipKind.VESPERS -> GuideSign.LIGHT
        WorshipKind.MATINS -> GuideSign.SONG
        else -> null
    }
    val showSymbol = symbol != null && LocalDensity.current.fontScale < 1.3f
    Surface(onClick = onClick, color = if (accent) colors.primary else colors.surface,
        contentColor = if (accent) colors.onPrimary else colors.onSurface,
        shape = shape.copy(
            topStart = if (first) shape.topStart else edge, topEnd = if (first) shape.topEnd else edge,
            bottomStart = if (last) shape.bottomStart else edge, bottomEnd = if (last) shape.bottomEnd else edge
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag).semantics {
            role = if (checked == null) Role.Button else Role.RadioButton
            if (checked != null) selected = checked
        }) {
        Column {
            if (!first && !accent) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showSymbol && symbol != null) {
                    CompositionLocalProvider(LocalContentColor provides if (accent) colors.onPrimary else colors.primary) {
                        if (evening) Icon(Icons.Default.NightsStay, null, Modifier.size(25.dp))
                        else GuideGlyph(symbol, monochrome = accent)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (evening) "Утреня вечером" else kind.title, style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (accent) FontWeight.Bold else FontWeight.Medium)
                    Text(hint, style = MaterialTheme.typography.bodySmall,
                        color = if (accent) colors.onPrimary else colors.onSurfaceVariant)
                }
                if (accent) Icon(Icons.Default.Check, null, Modifier.size(20.dp))
                else if (checked == null) Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}
