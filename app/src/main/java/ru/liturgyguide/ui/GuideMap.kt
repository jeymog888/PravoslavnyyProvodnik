package ru.liturgyguide.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.liturgyguide.model.WorshipKind
import ru.liturgyguide.model.WorshipKind.*
import ru.liturgyguide.service.ServiceMoments

internal enum class GuideSign { FLAME, BOOK, CUP, LIGHT, SONG }
internal data class GuideStop(val label: String, val start: Int, val sign: GuideSign)

/** Broad groups in the editorial outline only. Neither duration nor live position is inferred. */
internal fun guideStops(kind: WorshipKind): List<GuideStop> = when (kind) {
    LITURGY -> listOf(GuideStop("Общая молитва", 0, GuideSign.BOOK), GuideStop("«Иже Херувимы»", 3, GuideSign.SONG),
        GuideStop("Подходят к Чаше", 8, GuideSign.CUP))
    VESPERS -> listOf(GuideStop("Начало вечерни", 0, GuideSign.BOOK), GuideStop("«Свете тихий»", 2, GuideSign.LIGHT),
        GuideStop("«Ныне отпущаеши»", 3, GuideSign.SONG))
    MATINS -> listOf(GuideStop("Тихое чтение", 0, GuideSign.FLAME), GuideStop("Евангелие", 2, GuideSign.BOOK),
        GuideStop("Припев", 3, GuideSign.SONG))
    VIGIL -> listOf(GuideStop("Вечерня", 0, GuideSign.LIGHT), GuideStop("Утреня", 5, GuideSign.FLAME),
        GuideStop("Первый час", 10, GuideSign.BOOK))
    HOUR1, HOUR3, HOUR6, HOUR9 -> listOf(GuideStop("Три псалма", 0, GuideSign.BOOK),
        GuideStop("«Отче наш»", 1, GuideSign.FLAME))
}

@Composable
internal fun GuideMap(kind: WorshipKind, current: Int, select: (Int) -> Unit) {
    val stops = remember(kind) { guideStops(kind) }
    val count = remember(kind) { ServiceMoments.forService(kind).size }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup().testTag("moment_map")) {
        val scale = LocalDensity.current.fontScale
        val stacked = scale >= 1.35f || maxWidth < 98.dp * stops.size * scale

        @Composable fun group(index: Int, modifier: Modifier) {
            val stop = stops[index]
            // Each shortcut includes its first step and stops just before the next shortcut.
            val end = stops.getOrNull(index + 1)?.start ?: count
            val selected = current in stop.start until end
            val first = stop.start + 1
            val numbers = if (first == end) "$first" else "$first–$end"
            val colors = MaterialTheme.colorScheme
            Surface(selected = selected, onClick = { select(stop.start) },
                color = if (selected) colors.primary else colors.surface,
                contentColor = if (selected) colors.onPrimary else colors.onSurface,
                shape = MaterialTheme.shapes.small,
                modifier = modifier.heightIn(min = 52.dp).testTag("moment_group_$index")
                    .semantics {
                        role = Role.Button
                        onClick(label = "Открыть шаг $first", action = null)
                    }) {
                if (stacked) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(numbers, style = MaterialTheme.typography.labelLarge)
                        Text(stop.label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        if (selected) Text("✓", Modifier.clearAndSetSemantics { })
                    }
                } else {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GuideGlyph(stop.sign, monochrome = selected)
                            Text(numbers, style = MaterialTheme.typography.labelLarge)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(stop.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        Spacer(Modifier.weight(1f))
                        Spacer(Modifier.height(3.dp))
                        if (selected) HorizontalDivider(Modifier.width(22.dp), color = LocalContentColor.current, thickness = 2.dp)
                        else Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }

        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                stops.indices.forEach { group(it, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                stops.indices.forEach { group(it, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

@Composable
internal fun GuideGlyph(sign: GuideSign, monochrome: Boolean = false) {
    val ink = LocalContentColor.current
    val accent = if (monochrome) ink else MaterialTheme.colorScheme.secondary
    Canvas(Modifier.size(25.dp)) {
        scale(size.width / 28f, size.height / 28f, Offset.Zero) {
            fun line(x: Float, y: Float, u: Float, v: Float, warm: Boolean = false) =
                drawLine(if (warm) accent else ink, Offset(x,y), Offset(u,v), 1.7f, StrokeCap.Round)
            val stroke = Stroke(width = 1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (sign) {
                GuideSign.BOOK -> {
                    for (side in listOf(-1f, 1f)) {
                        drawPath(Path().apply {
                            moveTo(14f,9f); quadraticTo(14f+5f*side, 5f,14f+11f*side,5f)
                            lineTo(14f+11f*side,20f); quadraticTo(14f+5f*side,20f,14f,23f); close()
                        }, ink, style = stroke)
                        line(14f+4f*side,12f,14f+7f*side,11f,true)
                        line(14f+4f*side,16f,14f+7f*side,15f,true)
                    }
                }
                GuideSign.FLAME -> {
                    drawPath(Path().apply {
                        moveTo(14f,2f); cubicTo(14f,5f,9f,8f,11f,11f)
                        cubicTo(14f,15f,21f,11f,14f,2f); close()
                    }, accent)
                    line(11f,24f,11f,15f); line(11f,15f,17f,15f); line(17f,15f,17f,24f)
                    line(7f,24f,21f,24f); line(5f,7f,7f,8f,true); line(23f,7f,21f,8f,true)
                }
                GuideSign.CUP -> {
                    drawPath(Path().apply {
                        moveTo(5f,5f); lineTo(23f,5f); cubicTo(22f,20f,6f,20f,5f,5f); close()
                    }, ink, style = stroke)
                    line(14f,16f,14f,21f); line(9f,24f,19f,24f); line(14f,21f,9f,24f); line(14f,21f,19f,24f)
                    line(12f,10f,16f,10f,true); line(14f,8f,14f,12f,true)
                }
                GuideSign.LIGHT -> {
                    line(2f,18f,26f,18f); line(7f,22f,21f,22f); line(12f,25f,16f,25f)
                    drawArc(accent,180f,180f,false,Offset(7f,11f),androidx.compose.ui.geometry.Size(14f,14f),style=stroke)
                    line(14f,3f,14f,7f,true); line(4f,8f,7f,11f,true); line(24f,8f,21f,11f,true)
                }
                GuideSign.SONG -> {
                    for (i in 0..2) drawPath(Path().apply {
                        val h=8f+i*6f
                        moveTo(3f,h); cubicTo(10f,h-6f,18f,h+6f,25f,h)
                    }, if (i==1) accent else ink, style = stroke)
                }
            }
        }
    }
}
