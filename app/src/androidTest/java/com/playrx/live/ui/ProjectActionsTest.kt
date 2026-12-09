package com.playrx.live.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.playrx.live.MainActivity
import org.junit.Rule
import org.junit.Test

/** Use Android's regex implementation when exercising project serialization. */
class ProjectActionsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun saveNamedProjectAndOpenArrangerStarter() {
        ui.onNodeWithText("Menu").performClick()
        ui.onNodeWithText("Projects").performClick()
        val name = "Live set ${System.currentTimeMillis()}"
        ui.onNode(hasSetTextAction()).performTextInput(name)
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Saved $name").assertIsDisplayed()
        ui.onNodeWithText("Open starter").performClick()
        ui.onNodeWithText("Verse").assertIsDisplayed()
        ui.onNodeWithText("Chorus").assertIsDisplayed()
    }
}
