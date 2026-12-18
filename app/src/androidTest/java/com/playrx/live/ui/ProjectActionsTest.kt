package com.playrx.live.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInput
import com.playrx.live.MainActivity
import org.junit.Rule
import org.junit.Test

/** Use Android's regex implementation when exercising project serialization. */
class ProjectActionsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun editorKeepsSoundTabAcrossPadsAndResetsLevelOnDoubleTap() {
        ui.onNodeWithContentDescription("Edit").performClick()
        ui.onNodeWithText("Sound").performClick()
        ui.onNodeWithText("R1").performClick()
        ui.onNodeWithText("Y1").performClick()
        ui.onNodeWithText("Sound").assertIsSelected()
        ui.onNodeWithText("Y1").assertIsDisplayed()
        val level = ui.onNodeWithContentDescription("Pad level")
        level.performTouchInput { swipeLeft() }
        ui.onNodeWithText("100%").assertDoesNotExist()
        level.performTouchInput { doubleClick() }
        ui.onNodeWithText("100%").assertIsDisplayed()
        ui.onNodeWithContentDescription("Close editor").performClick()
    }

    @Test fun renameUnassignedPadSaveReopenAndRestoreDefault() {
        fun rename(label: String) {
            ui.onNodeWithContentDescription("Edit").performClick()
            ui.onNodeWithContentDescription("Rename pad").performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement(label)
            ui.onNodeWithText("Apply").performClick()
            ui.onNodeWithContentDescription("Close editor").performClick()
        }
        fun library() {
            ui.onNodeWithText("Menu").performClick()
            ui.onNodeWithText("Projects").performClick()
        }
        ui.onNodeWithText("R1").assertIsDisplayed()
        rename("Clave")
        ui.onNodeWithText("Clave").assertIsDisplayed()
        library()
        val name = "Percussion ${System.currentTimeMillis()}"
        ui.onNodeWithText("Save").performClick()
        ui.onNode(hasSetTextAction()).performTextInput(name)
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Saved $name").assertIsDisplayed()
        ui.activityRule.scenario.recreate()
        library()
        ui.waitUntil(5000) { ui.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(name).performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Clave").fetchSemanticsNodes().isNotEmpty() }
        rename("")
        ui.onNodeWithText("R1").assertIsDisplayed()
    }

    @Test fun saveNamedProjectAndOpenArrangerStarter() {
        ui.onNodeWithText("Menu").performClick()
        ui.onNodeWithText("Projects").performClick()
        val name = "Live set ${System.currentTimeMillis()}"
        ui.onNodeWithText("Save").performClick()
        ui.onNode(hasSetTextAction()).performTextInput(name)
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Saved $name").assertIsDisplayed()
        ui.onNodeWithText("New project").performClick()
        ui.onNode(hasText("Arranger Starter") and hasAnyAncestor(isDialog())).performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Verse").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Verse").assertIsDisplayed()
        ui.onNodeWithText("Chorus").assertIsDisplayed()
    }

    @Test fun createSearchCopyAndDeleteFromLibrary() {
        fun library() {
            ui.onNodeWithText("Menu").performClick()
            ui.onNodeWithText("Projects").performClick()
        }
        val title = "Soundcheck ${System.currentTimeMillis()}"
        library()
        ui.onNodeWithText("New project").performClick()
        ui.onNodeWithText("Blank project").performClick()
        ui.onNode(hasSetTextAction()).performTextInput(title)
        ui.onNodeWithText("Create").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Menu").fetchSemanticsNodes().isNotEmpty() }
        library()
        ui.onNodeWithContentDescription("Actions for $title").performClick()
        ui.onNodeWithText("Save a copy").performClick()
        val copy = "$title copy"
        ui.onNode(hasSetTextAction()).performTextReplacement(copy)
        ui.onNodeWithText("Save copy").performClick()
        ui.onNodeWithContentDescription("Search projects").performClick()
        ui.onNode(hasSetTextAction()).performTextInput(copy)
        ui.onNodeWithContentDescription("Actions for $title").assertDoesNotExist()
        ui.onNodeWithContentDescription("Actions for $copy").performClick()
        ui.onNodeWithText("Delete").performClick()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithContentDescription("Actions for $copy").performClick()
        ui.onNodeWithText("Delete").performClick()
        ui.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("No matching projects.").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Close search").performClick()
        ui.onNodeWithText("Recordings").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText(title).performClick()
        if (ui.onAllNodesWithText("Discard and load").fetchSemanticsNodes().isNotEmpty()) {
            ui.onNodeWithText("Discard and load").performClick()
        }
        ui.waitUntil(10000) { ui.onAllNodesWithText("Recent projects").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun liveSetTapQueuesSavedProject() {
        val title = "Next set ${System.currentTimeMillis()}"
        val starter = com.playrx.live.audio.ArrangerStarter.project()
        com.playrx.live.audio.ProjectStore.save(ui.activity, title) { starter.copy(name = it) }
        ui.onNodeWithText("Play").performClick()
        ui.onNodeWithText("Menu").performClick()
        ui.onNodeWithText("Projects").performClick()
        ui.onNodeWithText("Live set").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(title).performClick()
        ui.waitUntil(10000) {
            ui.onAllNodesWithText("Next project · $title").fetchSemanticsNodes().isNotEmpty() ||
                ui.onAllNodesWithText("Verse").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Recent projects").assertDoesNotExist()
    }
}
