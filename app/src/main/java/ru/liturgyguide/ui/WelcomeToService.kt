package ru.liturgyguide.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp

/** One tap from a cold start. The illustration never occupies a text or touch target. */
@Composable
internal fun WelcomeToService(onRecognize: () -> Unit) {
    val night = MaterialTheme.colorScheme.background.luminance() < .5f
    val sky = if (night) Color(0xFF1E3933) else Color(0xFF164A42)
    val ivory = if (night) Color(0xFFDEEAE3) else Color(0xFFFFFBF0)
    val warm = if (night) Color(0xFFDEBD86) else Color(0xFFFFDDA5)
    val scale = LocalDensity.current.fontScale
    Surface(color = sky, contentColor = ivory, shape = MaterialTheme.shapes.large,
        onClick = onRecognize, modifier = Modifier.fillMaxWidth().testTag("guest_recognize")
            .semantics { role = Role.Button; onClick(label = "Узнать службу", action = null) }) {
        BoxWithConstraints(Modifier.fillMaxWidth().background(Brush.linearGradient(
            listOf(sky, if (night) Color(0xFF152B29) else Color(0xFF0F3835))))) {
            val wide = maxWidth >= 326.dp && scale < 1.18f
            val illustrated = wide || (maxWidth >= 280.dp && scale <= 1f)
            if (illustrated) {
                EveningSilhouette(Modifier.align(Alignment.BottomEnd).width(if (wide) 125.dp else 90.dp)
                    .height(if (wide) 198.dp else 154.dp), warm, night)
            }
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, top = 23.dp, bottom = 22.dp,
                end = if (wide) 112.dp else if (illustrated) 78.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Я уже в храме", style = MaterialTheme.typography.headlineMedium.copy(lineBreak = LineBreak.Heading))
                Text("Выберите, что видите или слышите. Знать название службы не нужно.",
                    style = MaterialTheme.typography.bodyMedium, color = ivory.copy(alpha = .94f))
                Surface(color = warm, contentColor = Color(0xFF243C34), shape = MaterialTheme.shapes.small) {
                    Row(Modifier.heightIn(min = 50.dp).padding(horizontal = 15.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Узнать службу", style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f, fill = false))
                        if (scale <= 1.3f) Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

/** Small original ink-and-gold landscape. All geometry is in a 125 by 198 viewport. */
@Composable
private fun EveningSilhouette(modifier: Modifier, gold: Color, night: Boolean) {
    Canvas(modifier) {
        scale(size.width / 125f, size.height / 198f, Offset.Zero) {
            val ink = if (night) Color(0xFF10221F) else Color(0xFF092F2D)
            val haze = if (night) Color(0xFF29473E) else Color(0xFF23574C)
            val stone = if (night) Color(0xFF658575) else Color(0xFFA9C5AC)
            val roof = if (night) Color(0xFF38594D) else Color(0xFF548274)
            val sun = Offset(84f, 93f)
            for (r in listOf(68f, 58f, 48f)) drawCircle(gold.copy(.18f), r, sun, style = Stroke(.65f))
            drawCircle(gold.copy(if (night) .40f else .77f), 39f, sun)
            fun star(x: Float, y: Float, r: Float) {
                drawLine(gold, Offset(x-r, y), Offset(x+r, y), .95f)
                drawLine(gold, Offset(x, y-r*1.6f), Offset(x, y+r*1.6f), .95f)
            }
            star(31f, 45f, 2.4f)
            star(107f, 19f, 1.9f)
            for ((x,y) in listOf(49f to 15f, 18f to 69f, 117f to 40f, 90f to 32f))
                drawCircle(gold.copy(.7f), .95f, Offset(x,y))
            drawPath(Path().apply {
                moveTo(0f,186f); cubicTo(41f,169f, 74f,117f, 125f,119f)
                lineTo(125f,198f); lineTo(0f,198f); close()
            }, haze)
            fun dome(x: Float, y: Float, factor: Float) {
                translate(x,y) {
                    scale(factor, factor, Offset.Zero) {
                        drawRect(stone, Offset(-12f, -2f), Size(24f, 42f))
                        drawRect(roof, Offset(5f, 0f), Size(7f, 36f))
                        for (dx in listOf(-7f, 0f, 7f))
                            drawLine(ink, Offset(dx, 6f), Offset(dx, 17f), 2.6f, StrokeCap.Round)
                        drawPath(Path().apply {
                            moveTo(-12f, 0f); cubicTo(-33f,-19f, -5f,-27f, 0f,-43f)
                            cubicTo(5f,-27f, 33f,-19f, 12f,0f); close()
                        }, ink)
                        drawPath(Path().apply {
                            moveTo(-9f, -3f); quadraticTo(-19f,-13f, -4f,-31f)
                        }, gold.copy(.8f), style = Stroke(1.15f))
                        drawLine(ink,Offset(0f,-42f),Offset(0f,-60f),3f)
                        drawLine(ink,Offset(-6f,-54f),Offset(6f,-54f),3f)
                        drawLine(gold,Offset(0f,-42f),Offset(0f,-60f),1.25f)
                        drawLine(gold,Offset(-6f,-54f),Offset(6f,-54f),1.25f)
                        drawCircle(gold,2.2f,Offset(0f,-42f))
                        drawLine(ink,Offset(-14f,0f),Offset(14f,0f),3f)
                    }
                }
            }
            dome(114f,116f,.64f); dome(47f,126f,.57f); dome(80f,99f,1f)
            for ((x,y) in listOf(114f to 149f, 80f to 136f, 47f to 151f)) {
                drawRect(stone, Offset(x-17f,y),Size(34f,61f))
                drawCircle(ink,18.3f,Offset(x,y))
                drawCircle(stone,16.3f,Offset(x,y))
                drawRect(stone,Offset(x-16.3f,y),Size(32.6f,30f))
                drawLine(ink,Offset(x,y-4f),Offset(x,y+15f),6f,StrokeCap.Round)
                drawLine(gold,Offset(x,y-3f),Offset(x,y+15f),3f,StrokeCap.Round)
                drawRect(roof,Offset(x+12f,y),Size(5f,52f))
            }
            drawPath(Path().apply {
                moveTo(0f,198f); cubicTo(48f,162f, 85f,192f, 125f,152f)
                lineTo(125f,198f); close()
            }, ink)
            for ((x,y) in listOf(24f to 159f, 33f to 142f, 121f to 132f, 96f to 148f)) {
                drawOval(ink, Offset(x-4f,y),Size(8f,44f))
            }
        }
    }
}

@Composable
internal fun HomeLink(title: String, description: String, icon: ImageVector, tag: String, onClick: () -> Unit) {
    val large = LocalDensity.current.fontScale >= 1.3f
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag(tag).semantics { role = Role.Button }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!large) {
                Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
