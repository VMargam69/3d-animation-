package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudioUiLaunchRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityLaunchesHubNavigatesTabsAndOpens3DEditorViewportCleanly() {
        composeRule.waitForIdle()

        // 1. Verify Projects Hub renders and quick-start action is visible
        composeRule.onNodeWithTag("quick_start_scene_button").assertIsDisplayed()

        // 2. Switch across Hub tabs (Characters -> Assets -> Creator -> Projects)
        composeRule.onNodeWithTag("hub_tab_characters").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hub_tab_assets").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hub_tab_creator").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hub_tab_projects").performClick()
        composeRule.waitForIdle()

        // 3. Open Quick-Start 3D Scene into the OpenGL ES 3.0 Editor
        composeRule.onNodeWithTag("quick_start_scene_button").performClick()
        composeRule.waitUntil(timeoutMillis = 8_000L) {
            composeRule.onAllNodesWithTag("viewport_3d_surface").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // 4. Verify 3D viewport surface, left Pro Studio tool rail, and key editor panels work without crash
        composeRule.onNodeWithTag("viewport_3d_surface").assertIsDisplayed()
        composeRule.onNodeWithTag("floating_left_tool_rail").assertIsDisplayed()

        composeRule.onNodeWithTag("editor_outliner_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_outliner_toggle").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rail_tool_material").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rail_tool_material").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shading_toggle_button").performClick()
        composeRule.waitForIdle()

        // 5. Return cleanly to Hub (verifies FilamentViewportSurface DisposableEffect cleanup does not crash)
        composeRule.onNodeWithTag("editor_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("quick_start_scene_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("quick_start_scene_button").assertIsDisplayed()
    }
}
