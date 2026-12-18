package com.playrx.live.audio

import org.junit.Assert.*
import org.junit.Test

class SampleLibraryTest {
    private val kick = SampleInfo("a", "Kick.wav", "raw.wav", 44100, 1, 44100, 126f, null, SampleCategory.DRUM)
    private val folders = listOf(SampleFolder("set", "Live"), SampleFolder("kit", "Kit", "set"))
    private val library = SampleLibrary(listOf(kick.copy(folderId = "kit")), folders)

    private fun SampleLibrary.change(edit: LibraryEdit) = edit(edit) { _, _ -> error("unexpected audio copy") }

    @Test fun oldManifestLoadsInRootAndEmptyFoldersSurviveRestart() {
        val old = SampleEngine.manifestToJson(listOf(kick))
        val root = SampleEngine.libraryFromJson(old)
        assertEquals("", root.samples.single().folderId)
        val created = root.change(LibraryEdit.NewFolder("", "Live {2} \"B♭\""))
        val moved = created.change(LibraryEdit.Paste(created.folders.single().id, SampleClipboard(setOf("a"), true)))
            .change(LibraryEdit.NewFolder("", "Empty"))
        val json = SampleEngine.manifestToJson(moved.samples, moved.folders)
        assertEquals(moved, SampleEngine.libraryFromJson(json))
        assertEquals(moved.samples, SampleEngine.manifestFromJson(json))
    }

    @Test fun renameAndMovePreservePadIdsAndAudio() {
        val result = library.change(LibraryEdit.Rename("a", "Snare"))
            .change(LibraryEdit.Paste("", SampleClipboard(setOf("a"), true)))
        assertEquals(kick.copy(name = "Snare"), result.samples.single())
        assertEquals(result, result.change(LibraryEdit.Paste("", SampleClipboard(setOf("a"), true))))
    }

    @Test fun deepCopyGetsIndependentFolderTreeAndFiles() {
        val copy = library.edit(LibraryEdit.Paste("", SampleClipboard(setOf("set"), false))) { from, to ->
            assertEquals("raw.wav", from.fileName)
            assertNotEquals(from.fileName, to.fileName)
        }
        val remaining = copy.change(LibraryEdit.Delete(setOf("set")))
        val newRoot = remaining.folders.single { it.parentId == "" }
        assertEquals("Live (2)", newRoot.name)
        val newKit = remaining.folders.single { it.parentId == newRoot.id }
        val newKick = remaining.samples.single()
        assertNotEquals(kick.id, newKick.id)
        assertEquals(newKit.id, newKick.folderId)
        assertEquals("Kick.wav", newKick.name)
    }

    @Test fun batchAndMoveCollisionsNeverOverwrite() {
        val files = listOf(kick, kick.copy(id = "b", name = "kick.wav"))
        val result = library.forImport(files, "kit")
        assertEquals(listOf("Kick (2).wav", "kick (3).wav"), result.map { it.name })
        assertTrue(result.all { it.folderId == "kit" })
        val moved = library.copy(samples = library.samples + files.last())
            .change(LibraryEdit.Paste("kit", SampleClipboard(setOf("b"), true)))
        assertEquals("kick (2).wav", moved.byId["b"]?.name)
    }

    @Test fun invalidEditsAndMissingDestinationsAreRejected() {
        for (name in listOf(" ", ".", "..", "a/b", "a\\b", " kIt ")) {
            assertThrows(IllegalArgumentException::class.java) { library.change(LibraryEdit.NewFolder("set", name)) }
        }
        for (parent in listOf("set", "kit", "missing")) for (cut in listOf(true, false)) {
            assertThrows(IllegalArgumentException::class.java) {
                library.change(LibraryEdit.Paste(parent, SampleClipboard(setOf("set"), cut)))
            }
        }
        assertThrows(IllegalArgumentException::class.java) { library.forImport(listOf(kick), "missing") }
    }
}
