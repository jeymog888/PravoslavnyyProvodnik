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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** A decorative entrance, independent of the selected parish's actual architecture. */
@Composable
internal fun ChurchDoorArt(modifier: Modifier = Modifier) {
    val night = MaterialTheme.colorScheme.background.luminance() < .5f
    val ink = if (night) Color(0xFF0B2524) else Color(0xFF0B3C37)
    val green = if (night) Color(0xFF28564B) else Color(0xFF216254)
    val stone = if (night) Color(0xFF84A495) else Color(0xFFFFF8E3)
    val shadow = if (night) Color(0xFF51776B) else Color(0xFF95B6A1)
    val gold = if (night) Color(0xFFEAC07C) else Color(0xFFC38C44)
    val light = if (night) Color(0xFFFFDE9A) else Color(0xFFFFEDB7)
    Canvas(modifier.size(80.dp, 106.dp)) {
        val factor = minOf(size.width / 80f, size.height / 106f)
        translate((size.width - 80f * factor) / 2f, (size.height - 106f * factor) / 2f) {
            scale(factor, factor, Offset.Zero) {
                fun line(color: Color, x: Float, y: Float, u: Float, v: Float, width: Float = 1f) =
                    drawLine(color, Offset(x, y), Offset(u, v), width, StrokeCap.Round)

                // Cupola and drum behind the stone arch.
                line(gold, 40f, 2f, 40f, 16f, 1.7f)
                line(gold, 36f, 7f, 44f, 7f, 1.7f)
                line(gold, 38f, 4f, 42f, 4f, 1.2f)
                line(gold, 37f, 10f, 43f, 12f, 1.2f)
                drawCircle(gold, 1.8f, Offset(40f, 15f))
                drawPath(Path().apply {
                    moveTo(40f, 15f)
                    cubicTo(36f, 21f, 22f, 25f, 31f, 35f)
                    lineTo(49f, 35f)
                    cubicTo(58f, 25f, 44f, 21f, 40f, 15f)
                }, ink)
                drawPath(Path().apply {
                    moveTo(40f, 18f)
                    quadraticTo(27f, 28f, 33f, 33f)
                }, gold, style = Stroke(1.3f, cap = StrokeCap.Round))
                drawRect(stone, Offset(30f, 35f), Size(20f, 10f))
                line(gold, 29f, 35f, 51f, 35f, 1.8f)

                fun arch(radius: Float) = Path().apply {
                    moveTo(40f - radius, 89f)
                    lineTo(40f - radius, 60f)
                    cubicTo(40f - radius, 60f - radius * .75f, 35f, 65f - radius, 40f, 57f - radius)
                    cubicTo(45f, 65f - radius, 40f + radius, 60f - radius * .75f, 40f + radius, 60f)
                    lineTo(40f + radius, 89f)
                    close()
                }
                drawPath(arch(29f), green)
                drawPath(arch(26f), stone)
                drawPath(arch(21f), shadow)
                drawPath(arch(19f), stone)
                drawPath(arch(16f), ink)
                drawPath(arch(14.5f), Brush.verticalGradient(
                    listOf(Color(0xFF85532F), gold, light), startY = 43f, endY = 87f
                ))

                // The lamp hangs in the opening, clear of the two door leaves.
                line(ink, 40f, 43f, 40f, 54f, 1.2f)
                drawCircle(ink, 3.6f, Offset(40f, 56f))
                drawCircle(light, 2.2f, Offset(40f, 56f))
                drawCircle(light.copy(.35f), 7f, Offset(40f, 56f), style = Stroke(.9f))

                for (i in 0..2) {
                    val x = 14f - 4f * i
                    val y = 88f + 5f * i
                    drawRect(shadow, Offset(x, y), Size(80f - 2f * x, 5f))
                    drawRect(stone, Offset(x, y), Size(80f - 2f * x, 2.6f))
                }
                drawPath(Path().apply {
                    moveTo(25.5f, 88f)
                    lineTo(54.5f, 88f)
                    lineTo(68f, 103f)
                    lineTo(12f, 103f)
                    close()
                }, Brush.verticalGradient(listOf(light.copy(.87f), light.copy(0f)), startY = 88f, endY = 103f))

                for (direction in listOf(-1f, 1f)) {
                    scale(direction, 1f, Offset(40f, 0f)) {
                        drawPath(Path().apply {
                            moveTo(25.5f, 60f)
                            lineTo(8f, 52f)
                            lineTo(8f, 94f)
                            lineTo(25.5f, 88f)
                            close()
                        }, green)
                        line(ink, 8f, 52f, 8f, 94f, 2.7f)
                        line(ink, 25f, 60f, 25f, 87.5f, 1.5f)
                        val panel = Path().apply {
                            moveTo(12f, 58f)
                            lineTo(22f, 62f)
                            lineTo(22f, 85.5f)
                            lineTo(12f, 89f)
                            close()
                        }
                        drawPath(panel, ink)
                        drawPath(panel, gold, style = Stroke(.9f, join = StrokeJoin.Round))
                        line(gold, 12f, 77f, 22f, 76f, .9f)
                        drawCircle(light, 1.45f, Offset(14.5f, 73f))
                    }
                }
            }
        }
    }
}
