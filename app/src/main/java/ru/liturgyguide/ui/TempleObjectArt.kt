package ru.liturgyguide.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

internal enum class TempleObject { CHALICE, GOSPEL, CENSER }

/** The enclosing answer row owns both the label and the touch target. */
@Composable
internal fun TempleObjectArt(item: TempleObject, modifier: Modifier = Modifier) {
    val night = MaterialTheme.colorScheme.background.luminance() < .5f
    val green = if (night) Color(0xFF2C6258) else Color(0xFF155548)
    val ink = Color(0xFF0D3935)
    val brass = if (night) Color(0xFFC48F51) else Color(0xFF955923)
    val gold = if (night) Color(0xFFE0AE65) else Color(0xFFE1A448)
    val light = if (night) Color(0xFFFFDEA0) else Color(0xFFFFE6A7)
    val smoke = if (night) Color(0xFFBDDAD1) else Color(0xFF527972)
    Canvas(modifier.size(64.dp)) {
        val side = size.minDimension
        translate((size.width - side) / 2f, (size.height - side) / 2f) {
            scale(side / 64f, side / 64f, Offset.Zero) {
                fun metal(left: Float, right: Float) = Brush.horizontalGradient(
                    listOf(brass, gold, light, gold, brass), startX = left, endX = right
                )
                fun line(c: Color, x: Float, y: Float, u: Float, v: Float, w: Float) =
                    drawLine(c, Offset(x, y), Offset(u, v), w, StrokeCap.Round)
                fun oval(c: Color, x: Float, y: Float, w: Float, h: Float) =
                    drawOval(c, Offset(x, y), Size(w, h))
                fun cross(x: Float, y: Float, k: Float) {
                    scale(k, k, Offset(x, y)) {
                        line(light, x, y - 10f, x, y + 12f, 2.4f)
                        line(light, x - 3f, y - 7f, x + 3f, y - 7f, 1.8f)
                        line(light, x - 7f, y - 2f, x + 7f, y - 2f, 2.4f)
                        line(light, x - 4f, y + 4f, x + 4f, y + 8f, 1.8f)
                    }
                }

                when (item) {
                    TempleObject.CHALICE -> {
                        oval(green.copy(.13f), 11f, 53f, 42f, 7f)
                        oval(brass, 16f, 50f, 32f, 8f)
                        drawPath(Path().apply {
                            moveTo(16f, 54f)
                            cubicTo(17f, 50f, 29f, 49f, 29f, 41f)
                            lineTo(29f, 28f)
                            lineTo(35f, 28f)
                            lineTo(35f, 41f)
                            cubicTo(35f, 49f, 47f, 50f, 48f, 54f)
                            quadraticTo(32f, 58f, 16f, 54f)
                        }, metal(20f, 43f))
                        oval(brass, 25f, 34f, 14f, 8f)
                        oval(gold, 26f, 34f, 12f, 6f)
                        drawCircle(green, 2f, Offset(32f, 37f))
                        drawPath(Path().apply {
                            moveTo(13f, 10f)
                            cubicTo(14f, 40f, 50f, 40f, 51f, 10f)
                            close()
                        }, metal(13f, 51f))
                        oval(gold, 12f, 6f, 40f, 9f)
                        oval(brass, 14f, 7.5f, 36f, 6f)
                        oval(light.copy(.65f), 20f, 10f, 24f, 3f)
                        drawCircle(brass, 7f, Offset(32f, 22f))
                        drawCircle(green, 6f, Offset(32f, 22f))
                        cross(32f, 22f, .43f)
                    }
                    TempleObject.GOSPEL -> rotate(-9f, Offset(32f, 32f)) {
                        fun cover(c: Color, x: Float, y: Float, w: Float, h: Float) =
                            drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(2f))
                        cover(ink, 13f, 11f, 40f, 46f)
                        cover(gold, 15f, 10f, 37f, 45f)
                        cover(light, 15f, 11f, 35f, 43f)
                        cover(green, 11f, 6f, 39f, 46f)
                        cover(ink, 11f, 6f, 5f, 46f)
                        for (y in listOf(12f, 16f, 42f, 46f)) line(gold, 11f, y, 15f, y, 1.2f)
                        drawRoundRect(gold, Offset(19f, 10f), Size(27f, 38f),
                            CornerRadius(2f), style = Stroke(1.1f))
                        for (x in listOf(22f, 43f)) for (y in listOf(13f, 45f)) {
                            drawCircle(gold, 2.4f, Offset(x, y))
                            drawCircle(light, 1f, Offset(x, y))
                        }
                        cross(32.5f, 28f, 1.1f)
                    }
                    TempleObject.CENSER -> {
                        drawPath(Path().apply {
                            moveTo(37f, 37f)
                            cubicTo(49f, 30f, 57f, 35f, 52f, 24f)
                            cubicTo(47f, 15f, 58f, 17f, 57f, 9f)
                        }, smoke.copy(.65f), style = Stroke(2.1f, cap = StrokeCap.Round))
                        drawPath(Path().apply {
                            moveTo(47f, 28f)
                            cubicTo(46f, 23f, 40f, 21f, 47f, 15f)
                        }, smoke.copy(.42f), style = Stroke(1.6f, cap = StrokeCap.Round))
                        drawCircle(brass, 3f, Offset(29f, 6f), style = Stroke(1.6f))
                        for (dx in listOf(-15f, 0f, 15f)) {
                            line(brass, 29f, 9f, 29f + dx, 43f, 1.1f)
                            for (i in 1..6) {
                                val p = Offset(29f + dx * i / 7f, 9f + 34f * i / 7f)
                                drawCircle(gold, if (i == 4) 2f else 1.2f, p)
                            }
                        }
                        drawCircle(brass, 3f, Offset(29f, 28f))
                        drawPath(Path().apply {
                            moveTo(15f, 42f)
                            cubicTo(21f, 39f, 18f, 31f, 29f, 29f)
                            cubicTo(40f, 31f, 37f, 39f, 43f, 42f)
                            cubicTo(40f, 61f, 18f, 61f, 15f, 42f)
                        }, metal(16f, 42f))
                        for (x in listOf(23f, 29f, 35f)) oval(ink, x - 1.3f, 35f, 2.6f, 4f)
                        line(green, 15f, 44f, 43f, 44f, 4.5f)
                        line(gold, 14f, 42f, 44f, 42f, 2f)
                        line(brass, 25f, 56f, 33f, 56f, 2.6f)
                        drawCircle(gold, 2f, Offset(29f, 59f))
                    }
                }
            }
        }
    }
}
