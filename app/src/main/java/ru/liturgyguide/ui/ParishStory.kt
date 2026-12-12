package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ru.liturgyguide.service.ParishStory

/** The illustrated book marks local reading. Site lookup remains a separate explicit action. */
@Composable
internal fun ParishStoryEntry(story: ParishStory, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val large = LocalDensity.current.fontScale >= 1.4f
    Surface(onClick = onOpen, shape = MaterialTheme.shapes.medium, color = colors.primaryContainer,
        modifier = Modifier.fillMaxWidth().heightIn(min = GuideMetrics.target).testTag("visit_story")
            .semantics { role = Role.Button }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!large) VisitVignette(Modifier.size(56.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (story.scope == ParishStory.Scope.BUILDING) "Из истории храма" else "Что означает название",
                    style = MaterialTheme.typography.labelMedium, color = colors.primary)
                Text(story.title, style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = colors.primary)
        }
    }
}

@Composable
internal fun ParishStoryText(story: ParishStory) {
    val colors = MaterialTheme.colorScheme
    val large = LocalDensity.current.fontScale >= 1.4f
    val building = story.scope == ParishStory.Scope.BUILDING
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(story.title, Modifier.weight(1f).testTag("visit_story_title").semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
        }, style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium)
        if (!large) {
            if (story.scope == ParishStory.Scope.GENERAL) ChurchDoorArt(Modifier.size(54.dp, 72.dp))
            else VisitVignette(Modifier.size(68.dp))
        }
    }
    Text(story.text, Modifier.testTag("visit_story_text"), style = MaterialTheme.typography.bodyLarge)
    when (story.scope) {
        ParishStory.Scope.NAME -> Text("Так можно понять название. Об истории именно этого храма спросите у прихожан.",
            Modifier.testTag("visit_story_by_name"), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        ParishStory.Scope.GENERAL -> Surface(shape = MaterialTheme.shapes.medium, color = colors.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Можно спросить", style = MaterialTheme.typography.titleSmall)
                Text("«Подскажите, в честь кого или какого события назван этот храм?»",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        ParishStory.Scope.BUILDING -> Unit
    }
    HorizontalDivider(color = colors.outlineVariant)
    Text(when {
        building -> "Источники · декабрь 2026"
        story.sources.size == 1 -> "Источник"
        else -> "Источники"
    }, Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = colors.secondary)
}
