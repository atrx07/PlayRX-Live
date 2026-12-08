package com.playrx.live.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.playrx.live.MainActivity
import org.junit.Rule
import org.junit.Test

class SongPlacementTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun eachEmptyCellPlacesAClipAtItsOwnTrackAndBar() {
        ui.onNodeWithText("SONG").performClick()
        val first = ui.onNodeWithContentDescription("Kick, bar 1")
        val third = ui.onNodeWithContentDescription("Snare, bar 3")
        first.performScrollTo().performClick()
        first.assertDoesNotExist()
        ui.onNodeWithText("Kick 1").assertIsDisplayed()

        third.performScrollTo().performClick()
        third.assertDoesNotExist()
        ui.onAllNodesWithText("Kick 1").assertCountEquals(2)

        ui.onNodeWithText("Undo").performScrollTo().performClick()
        third.assertExists()
        first.assertDoesNotExist()
    }
}
