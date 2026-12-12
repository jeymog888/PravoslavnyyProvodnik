package ru.liturgyguide.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class TemplePoint(val x: Int, val y: Int, val clue: String, val title: String, val meaning: String)

private val templePoints = listOf(
    TemplePoint(168, 79, "Двери в центре", "Царские врата",
        "Это двери в центре стены с иконами. За ними находится алтарь, где служит священник."),
    TemplePoint(168, 146, "Возвышение перед дверями", "Амвон",
        "Это выступ перед центральными дверями. Отсюда часто читают Евангелие и говорят проповедь."),
    TemplePoint(276, 132, "Люди поют сбоку", "Хор",
        "Хор поёт от лица всех, кто собрался в храме. Иногда голоса слышны сбоку, иногда сверху за спиной.")
)
private val placeExplanations = templePoints.map { it.meaning }

/** Reserve the longest caption at the actual width and font scale. In a bottom
 * sheet one extra line otherwise moves every marker while the person is tapping. */
@Composable
internal fun TempleExplanation(text: String, variants: List<String>, tag: String) {
    val style = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val height = remember(measurer, style, variants, width) {
            variants.maxOf { measurer.measure(it, style, constraints = Constraints(maxWidth = width)).size.height }
        }
        ServiceText(text, Modifier.heightIn(min = with(LocalDensity.current) { height.toDp() }).testTag(tag), style)
    }
}

/** A schematic view from the nave. The controls remain 48 dp even when the picture scales. */
@Composable
internal fun TempleDiagram(current: Int, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 440.dp)
            .fillMaxWidth().height(184.dp).clip(MaterialTheme.shapes.medium)
            .background(colors.primaryContainer).selectableGroup()) {
            TempleFront(Modifier.matchParentSize())
            templePoints.forEachIndexed { index, point ->
                val active = current == index
                val number = (index + 1).toString()
                Box(Modifier.absoluteOffset(x = maxWidth * (point.x / 336f) - 24.dp, y = (point.y - 24).dp)
                    .size(48.dp).clip(CircleShape).testTag("temple_point_$number")
                    .selectable(selected = active, role = Role.Tab, onClick = { select(index) })
                    .semantics { contentDescription = "$number. ${point.clue}" },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(if (active) 42.dp else 36.dp)
                        .background(if (active) colors.primary else colors.surface, CircleShape)
                        .border(2.dp, if (active) colors.surface else colors.primary, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Text(number, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.labelLarge,
                            lineHeight = 16.sp, color = if (active) colors.onPrimary else colors.primary)
                    }
                }
            }
        }
        val point = templePoints[current]
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.sizeIn(minWidth = 28.dp, minHeight = 28.dp).background(colors.primary, CircleShape)
                    .padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Text((current + 1).toString(), Modifier.testTag("temple_place_number"),
                        style = MaterialTheme.typography.labelLarge, color = colors.onPrimary)
                }
                Text(point.title, Modifier.testTag("temple_place").semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, color = colors.primary)
            }
            TempleExplanation(point.meaning, placeExplanations, "temple_explanation")
        }
    }
}

@Composable
private fun TempleFront(modifier: Modifier) {
    val night = MaterialTheme.colorScheme.background.luminance() < .5f
    val stone = if (night) Color(0xFF33574F) else Color(0xFFFFF8E8)
    val shade = if (night) Color(0xFF18332F) else Color(0xFFC6D9CC)
    val trim = if (night) Color(0xFFBD975F) else Color(0xFFC6934F)
    val brass = if (night) Color(0xFF785B38) else Color(0xFFEDC987)
    val ink = if (night) Color(0xFF90BBAC) else Color(0xFF286357)
    Canvas(modifier) {
        scale(size.width / 336f, size.height / 184f, Offset.Zero) {
            fun stripe(x: Float, y: Float, w: Float, h: Float, color: Color) =
                drawRect(color, Offset(x, y), Size(w, h))
            fun arch(x: Float, top: Float, radius: Float, color: Color) {
                val path = Path().apply {
                    moveTo(x - radius, 117f)
                    lineTo(x - radius, top + radius)
                    cubicTo(x - radius, top - radius * .34f, x + radius, top - radius * .34f, x + radius, top + radius)
                    lineTo(x + radius, 117f)
                    close()
                }
                drawPath(path, color)
                drawPath(path, trim, style = Stroke(1.6f))
            }
            stripe(0f, 50f, 336f, 70f, stone)
            stripe(0f, 45f, 336f, 5f, brass)
            stripe(0f, 44f, 336f, 1.5f, trim)
            for (x in listOf(14f, 75f, 261f, 322f)) {
                arch(x, 56f, 22f, shade)
                arch(x, 61f, 17f, stone)
                drawCircle(brass, 7f, Offset(x, 80f))
                drawCircle(trim, 10f, Offset(x, 80f), style = Stroke(1f))
            }
            // The central arch, double doors and cross.
            arch(168f, 23f, 56f, stone)
            arch(168f, 30f, 47f, brass)
            arch(168f, 36f, 40f, stone)
            stripe(167f, 36f, 2f, 81f, trim)
            stripe(166.5f, 5f, 3f, 18f, trim)
            stripe(161f, 10f, 14f, 3f, trim)
            for (x in listOf(44f, 112f, 224f, 292f)) {
                stripe(x - 3f, 49f, 6f, 68f, brass)
                stripe(x - 6f, 48f, 12f, 4f, trim)
                stripe(x - 6f, 111f, 12f, 6f, trim)
            }
            // Three steps project towards the viewer.
            stripe(0f, 117f, 336f, 5f, trim)
            stripe(0f, 122f, 336f, 62f, shade)
            for (level in 0..2) {
                val x = 106f - level * 14f
                val y = 122f + level * 14f
                stripe(x, y, 336f - 2 * x, 12f, stone)
                stripe(x, y + 12f, 336f - 2 * x, 2f, trim)
            }
            // A small candle stand on the left. Singers flank the third marker.
            stripe(49f, 126f, 5f, 24f, trim)
            stripe(38f, 149f, 27f, 4f, trim)
            for (i in 0..4) {
                val x = 33f + i * 9f
                val y = if (i % 2 == 0) 105f else 98f
                stripe(x, y, 3f, 125f - y, brass)
                drawOval(trim, Offset(x - .5f, y - 8f), Size(4f, 7f))
            }
            stripe(26f, 123f, 50f, 5f, trim)
            for (x in listOf(251f, 301f, 276f)) {
                val y = if (x == 276f) 96f else 104f
                drawCircle(ink, 8f, Offset(x, y))
                drawPath(Path().apply {
                    moveTo(x - 14f, 144f)
                    cubicTo(x - 14f, y + 2f, x + 14f, y + 2f, x + 14f, 144f)
                    close()
                }, ink)
            }
        }
    }
}
