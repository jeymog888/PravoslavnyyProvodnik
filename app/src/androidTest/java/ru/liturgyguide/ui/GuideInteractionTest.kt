package ru.liturgyguide.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import java.time.LocalDate
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GuideInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun retryStaysReachableInShortDarkWindowAtDoubleType() {
        var requests = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                GuideTheme(true) {
                    Box(Modifier.size(320.dp, 360.dp)) { ContentUnavailable { requests++ } }
                }
            }
        }
        compose.onNodeWithText("Не удалось открыть путеводитель").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("guide_retry").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test fun selectionKeepsButtonBoundsAndReportsDisabledTab() {
        val selected = mutableStateOf(0)
        compose.setContent {
            GuideTheme(false) {
                Row(Modifier.width(320.dp).selectableGroup()) {
                    listOf("Один", "Два", "Три").forEachIndexed { index, text ->
                        GuideTab(selected.value == index, { selected.value = index },
                            Modifier.weight(1f).testTag("tab_$index"), enabled = index < 2) {
                            Text(text, Modifier.padding(vertical = 10.dp))
                        }
                    }
                }
            }
        }
        val nodes = (0..2).map { compose.onNodeWithTag("tab_$it").assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)) }
        val before = nodes.map { it.getBoundsInRoot() }
        nodes[0].assertIsSelected()
        nodes[1].assertIsNotSelected().performClick().assertIsSelected()
        nodes[0].assertIsNotSelected()
        nodes[2].assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, selected.value) }
        assertEquals(before, nodes.map { it.getBoundsInRoot() })
    }

    @Test fun modalInheritsAppTypeAndCalendarReportsTheYearAcrossJanuary() {
        val today = LocalDate.of(2026, 12, 31)
        val day = mutableStateOf(today.plusDays(2))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                GuideTheme(false) {
                    GuideModalSheet({}) {
                        ServiceDays(today, day.value, "sample", { true }) { day.value = it }
                    }
                }
            }
        }
        val calendar = compose.onNodeWithTag("sample_calendar").assertIsSelected()
            .assertTextContains("2 января 2027").assertHasClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        assertEquals("Выбрать дату", calendar.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Сегодня", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertEquals(1.3f, results.single().layoutInput.density.fontScale, .001f)
        compose.onNodeWithTag("sample_tomorrow").assertIsNotSelected().performClick().assertIsSelected()
        compose.onNodeWithTag("sample_calendar").assertIsNotSelected().assertContentDescriptionEquals("Выбрать дату")
        compose.runOnIdle { assertEquals(today.plusDays(1), day.value) }
    }
}
