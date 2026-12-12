package ru.liturgyguide.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ManualMomentDesignTest {
    @get:Rule val compose = createComposeRule()

    @Test fun wordSearchAndMicrophoneAreSeparateReachableActions() {
        var search = 0
        var microphone = 0
        compose.setContent {
            GuideTheme(false) {
                ManualMomentScreen(ArrivalDraft(null, "Сретенский монастырь", ArrivalMode.NEW_SERVICE, ArrivalSource.MANUAL),
                    onLandmark = {}, onSearch = { search++ }, onBack = {}, onMicrophone = { microphone++ })
            }
        }
        val words = compose.onNodeWithTag("manual_search")
        val mic = compose.onNodeWithTag("manual_microphone")
        words.assertIsDisplayed()
        mic.assertIsDisplayed()
        val gap = mic.fetchSemanticsNode().boundsInRoot.top - words.fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("Independent actions must not overlap", gap > 0)
        captureReadingScreen("79-manual-moment")
        words.performClick()
        mic.performClick()
        compose.runOnIdle { assertEquals(1, search); assertEquals(1, microphone) }
    }

    @Test fun landmarkRemainsAnExplicitChoiceAtDoubleSizeWithoutMicrophone() {
        var selected: ManualLandmark? = null
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                GuideTheme(true) {
                    ManualMomentScreen(ArrivalDraft(null, "Сретенский монастырь", ArrivalMode.CORRECTION, ArrivalSource.MANUAL),
                        onLandmark = { selected = it }, onSearch = { fail() }, onBack = {}, onMicrophone = { fail() })
                }
            }
        }
        val list = compose.onNodeWithTag("manual_content")
        list.performScrollToNode(hasTestTag("manual_communion"))
        val cup = compose.onNodeWithTag("manual_communion").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertTextContains("Со страхом Божиим", substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        compose.runOnIdle { assertNull(selected) }
        cup.performClick()
        compose.runOnIdle {
            assertEquals("communion", selected?.stageId)
            assertEquals("Со страхом Божиим", selected?.query)
        }
    }

    @Test fun expiredArrivalOffersSearchWithoutStartingThePlayer() {
        var searches = 0
        compose.setContent {
            GuideTheme(false) {
                ArrivalScreen(ArrivalDraft(null, "Сретенский монастырь", ArrivalMode.NEW_SERVICE,
                    ArrivalSource.SCHEDULE, serviceTime = "09:30", upcoming = true),
                    stage = null, preparationCue = null, canAccept = false,
                    onAccept = { fail() }, onSearch = { searches++ }, onBack = {})
            }
        }
        val list = compose.onNodeWithTag("arrival_content")
        list.performScrollToNode(hasTestTag("arrival_expired"))
        compose.onNodeWithTag("arrival_expired").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("accept_arrival"))
        compose.onNodeWithTag("accept_arrival").assertIsNotEnabled()
        list.performScrollToNode(hasTestTag("arrival_search"))
        compose.onNodeWithTag("arrival_search").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, searches) }
    }
}
