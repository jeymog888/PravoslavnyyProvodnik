package ru.liturgyguide.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** A decorative, text-free margin illustration in a square 100-unit viewport. */
@Composable
internal fun VisitVignette(modifier: Modifier = Modifier) {
    val night = MaterialTheme.colorScheme.background.luminance() < .5f
    val cover = if (night) Color(0xFF53897B) else Color(0xFF135449)
    val page = if (night) Color(0xFFD8CCAC) else Color(0xFFFFF8E3)
    val edge = if (night) Color(0xFF937B53) else Color(0xFFD5B57A)
    val gold = if (night) Color(0xFFE5B574) else Color(0xFFB47832)
    val light = Color(0xFFFFCE75)
    Canvas(modifier.size(100.dp)) {
        val side = size.minDimension
        translate((size.width - side) / 2f, (size.height - side) / 2f) {
            scale(side / 100f, side / 100f, Offset.Zero) {
                val flame = Offset(74f, 22f)
                drawCircle(Brush.radialGradient(listOf(light.copy(if (night) .36f else .7f),
                    light.copy(0f)), flame, 22f), 22f, flame)
                drawCircle(gold.copy(.42f), 14f, flame, style = Stroke(.7f))
                fun star(x: Float, y: Float, r: Float) {
                    drawLine(gold, Offset(x - r, y), Offset(x + r, y), 1f)
                    drawLine(gold, Offset(x, y - 1.5f * r), Offset(x, y + 1.5f * r), 1f)
                }
                star(41f, 27f, 2.8f)
                star(91f, 39f, 2f)
                drawOval(cover.copy(.12f), Offset(5f, 72f), Size(89f, 15f))

                // Wax, wick and the brass foot just behind the right-hand page.
                drawRect(gold, Offset(71f, 32f), Size(6f, 36f))
                drawRect(light, Offset(71f, 32f), Size(4f, 35f))
                drawLine(cover, Offset(74f, 32f), Offset(73f, 27f), 1.2f)
                drawPath(Path().apply {
                    moveTo(75f, 11f)
                    cubicTo(73f, 18f, 65f, 23f, 74f, 29f)
                    cubicTo(82f, 27f, 76f, 17f, 75f, 11f)
                }, Color(0xFFE8953D))
                drawOval(Color(0xFFFFF1BA), Offset(72f, 21f), Size(4f, 8f))
                drawPath(Path().apply {
                    moveTo(64f, 65f)
                    lineTo(84f, 65f)
                    quadraticTo(71f, 74f, 90f, 77f)
                    lineTo(90f, 80f)
                    lineTo(64f, 80f)
                    close()
                }, gold)

                // The leaves curve up from the binding. The short strokes follow that curve.
                for (direction in listOf(-1f, 1f)) {
                    scale(direction, 1f, Offset(40f, 0f)) {
                        drawPath(Path().apply {
                            moveTo(40f, 50f)
                            lineTo(70f, 45f)
                            lineTo(78f, 78f)
                            quadraticTo(60f, 76f, 40f, 85f)
                            close()
                        }, cover)
                        drawPath(Path().apply {
                            moveTo(40f, 49f)
                            lineTo(67f, 44f)
                            lineTo(74f, 74f)
                            quadraticTo(57f, 72f, 40f, 81f)
                            close()
                        }, edge)
                        val leaf = Path().apply {
                            moveTo(40f, 49f)
                            quadraticTo(51f, 40f, 64f, 41f)
                            lineTo(70f, 70f)
                            quadraticTo(54f, 69f, 40f, 79f)
                            close()
                        }
                        drawPath(leaf, page)
                        drawPath(leaf, edge, style = Stroke(1f))
                        for (i in 0..2) {
                            val y = 55f + i * 5f
                            drawPath(Path().apply {
                                moveTo(46f, y)
                                quadraticTo(52f, y - 4f, 59f + i, y - 4.5f)
                            }, cover.copy(.65f), style = Stroke(1.3f, cap = StrokeCap.Round))
                        }
                    }
                }
                drawPath(Path().apply {
                    moveTo(47f, 74f)
                    lineTo(53f, 72f)
                    lineTo(56f, 91f)
                    lineTo(52f, 88f)
                    lineTo(49f, 93f)
                    close()
                }, if (night) Color(0xFFCA8060) else Color(0xFFAE5135))
            }
        }
    }
}
