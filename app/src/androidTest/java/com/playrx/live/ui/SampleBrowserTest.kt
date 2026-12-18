package com.playrx.live.ui

import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.playrx.live.MainActivity
import com.playrx.live.audio.*
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SampleBrowserTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun createBrowseSelectCopyAndPaste() {
        val name = "Kit-${UUID.randomUUID().toString().take(6)}"
        ui.onNodeWithContentDescription("Samples").performClick()
        ui.onNodeWithContentDescription("Sample options").performClick()
        ui.onNodeWithText("New folder").performClick()
        ui.onNode(hasSetTextAction()).performTextInput(name)
        ui.onNodeWithText("Create").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(name).performClick()
        ui.onNodeWithText("This folder is empty").assertIsDisplayed()
        ui.onNodeWithText("Library").performClick()
        ui.onNodeWithContentDescription("Sample options").performClick()
        ui.onNodeWithText("Select").performClick()
        ui.onNodeWithText(name).performClick()
        ui.onNodeWithContentDescription("Selection options").performClick()
        ui.onNodeWithText("Copy").performClick()
        ui.onNodeWithText("Paste here").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("$name (2)").fetchSemanticsNodes().isNotEmpty() }
        val ids = SampleStore.loadLibrary(ui.activity).folders.filter { it.name in setOf(name, "$name (2)") }
        assertEquals(2, ids.size)
        SampleStore.edit(ui.activity, LibraryEdit.Delete(ids.map { it.id }.toSet()))
    }

    @Test fun batchKeepsValidWavsAndCopiesSurviveSourceDeletion() {
        val context = ui.activity
        val dir = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val first = File(dir, "First.wav")
        val second = File(dir, "Second.wav")
        assertTrue(WavWriter.writeWav(first, SampleEngine.sineTone(220.0, .25), 44100))
        first.copyTo(second)
        val folder = SampleStore.edit(context, LibraryEdit.NewFolder("", dir.name)).folders.last()
        val progress = mutableListOf<Int>()
        val batch = listOf(first, File(dir, "Missing.wav"), second).map { Uri.fromFile(it) }
        val (_, files) = SampleStore.importUris(context, batch, SampleCategory.BASS, folder.id) { progress.add(it) }
        assertEquals(listOf(1, 2, 3), progress)
        assertEquals(2, files.size)
        assertTrue(files.all { it.folderId == folder.id })
        val copy = SampleStore.edit(context, LibraryEdit.Paste("", SampleClipboard(setOf(folder.id), false)))
        val newFolder = copy.folders.last()
        SampleStore.edit(context, LibraryEdit.Delete(setOf(folder.id)))
        val reopened = SampleStore.loadLibrary(context)
        val copies = reopened.samples.filter { it.folderId == newFolder.id }
        assertEquals(2, copies.size)
        assertTrue(files.all { !SampleStore.sampleFile(context, it).exists() })
        assertTrue(copies.all { SampleStore.decodeStored(context, it) != null })
        assertTrue(first.exists() && second.exists())
        SampleStore.edit(context, LibraryEdit.Delete(setOf(newFolder.id)))
        dir.deleteRecursively()
    }
}
