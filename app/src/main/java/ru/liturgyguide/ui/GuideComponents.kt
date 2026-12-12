package ru.liturgyguide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Align a screen's header and content in the same column, including split screen. */
internal fun Modifier.guidePage() = fillMaxWidth().wrapContentWidth()
    .widthIn(max = GuideMetrics.readingWidth).fillMaxWidth()

@Composable
fun PageHeader(title: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.guidePage().padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(GuideMetrics.target)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад")
        }
        Text(title, Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium)
        action?.invoke()
    }
}

/** Tab labels may have their own measured width. The indicator never displaces the label. */
@Composable
internal fun GuideTab(active: Boolean, onSelect: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val highlighted = active && enabled
    val foreground = when {
        !enabled -> colors.onSurface.copy(alpha = .38f)
        highlighted -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }
    Box(modifier.heightIn(min = GuideMetrics.target).clip(MaterialTheme.shapes.small)
        .background(if (highlighted) colors.primary else colors.surfaceContainerLow)
        .then(if (!highlighted) Modifier.border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small) else Modifier)
        .selectable(selected = active, enabled = enabled, role = Role.Tab, onClick = onSelect),
        contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides foreground) { content() }
        if (highlighted) {
            Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                .size(width = 22.dp, height = 3.dp).background(foreground, CircleShape))
        }
    }
}

@Composable
fun ContentUnavailable(onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(),
        contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = GuideMetrics.readingWidth).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Outlined.AutoStories, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Не удалось открыть путеводитель", Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall)
            Text("Тексты службы пока недоступны. Попробуйте открыть их ещё раз.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().heightIn(min = GuideMetrics.target)
                .testTag("guide_retry"), shape = MaterialTheme.shapes.small) { Text("Попробовать снова") }
        }
    }
}

/** A sheet owns a separate Android window. Keep the requested type scale and system bar contrast. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuideModalSheet(onDismiss: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit) {
    val readerDensity = LocalDensity.current
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier,
        sheetMaxWidth = GuideMetrics.sheetWidth,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        GuideSheetSystemBars()
        CompositionLocalProvider(LocalDensity provides readerDensity) { content() }
    }
}
