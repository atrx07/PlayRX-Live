package com.playrx.live.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectExportTest {

    @get:Rule
    val files = TemporaryFolder()

    private fun project(name: String) = ProjectData(
        name = name,
        bpm = 120f,
        projectKeyMidi = 0,
        masterVolume = 0.8f,
        defaultQuantizeBeats = 4f,
        defaultSnapToTempo = true,
        sequencesJson = "[]",
        songJson = SongTimeline().toJson(),
        assignmentsJson = "[]",
    )

    @Test
    fun reopeningSharedSamplesKeepsIndependentEditsAndReusesMatchingAudio() {
        val engine = PlaybackEngine()
        val raw = Pcm(FloatArray(44100) { 0.5f })
        val info = SampleInfo("phrase", "Phrase", "phrase.wav", 44100, 1, raw.size, 120f, 0, SampleCategory.MELODY)
        val assignments = listOf(4, 12, 20).joinToString(prefix = "[", postfix = "]") { pad ->
            val assignment = PadSample(pad, info.id, gain = if (pad == 20) 0.5f else 1f)
            ProjectFile.padAssignmentToJson(pad, info.id, assignment)
        }
        val saved = project("Saved set").copy(assignmentsJson = assignments)
        var decodes = 0
        val first = checkNotNull(engine.prepareProject(saved) { decodes++; raw to info })
        assertEquals(1, decodes)
        assertTrue(first.pads.getValue(4).rendered === first.pads.getValue(12).rendered)
        assertEquals(0.25f, first.pads.getValue(20).rendered.left[0], 0f)
        assertEquals(0.5f, raw.left[0], 0f)
        engine.loadPreparedProject(first)
        val next = checkNotNull(engine.prepareProject(saved) { checkNotNull(engine.loadedSource(info)) to info })
        assertTrue(first.pads.getValue(4).rendered === next.pads.getValue(4).rendered)
        val faster = checkNotNull(engine.prepareProject(saved, 150f) { raw to info })
        assertTrue(faster.pads.getValue(4).rendered.size < first.pads.getValue(4).rendered.size)
    }

    @Test
    fun projectSaveReusesFreeNumbersWithoutReplacingExistingSets() {
        val dir = files.newFolder()
        assertEquals("Project 1", ProjectStore.save(dir, "", ::project))
        assertEquals("Project 2", ProjectStore.save(dir, "", ::project))
        assertEquals("Project 3", ProjectStore.save(dir, "", ::project))
        val original = File(dir, "Project 3.json").readText()
        assertTrue(File(dir, "Project 2.json").delete())

        assertEquals("Project 2", ProjectStore.save(dir, "", ::project))
        assertEquals("Project 3 (2)", ProjectStore.save(dir, "Project 3", ::project))
        assertEquals(original, File(dir, "Project 3.json").readText())

        assertNull(ProjectStore.save(dir, "Failed") { error("Could not serialize project") })
        assertEquals(4, dir.listFiles()!!.size)
        assertEquals("Project 3 (2)", ProjectFile.fromJson(File(dir, "Project 3 (2).json").readText())?.name)
    }

    @Test
    fun updatingActiveProjectKeepsItsNameAndPreviousSaveOnFailure() {
        val dir = files.newFolder()
        val name = checkNotNull(ProjectStore.save(dir, "First Set", ::project))
        assertTrue(ProjectStore.saveCurrent(dir, name) { project(it).copy(bpm = 127f) })
        val saved = File(dir, "$name.json").readText()
        assertEquals(127f, checkNotNull(ProjectFile.fromJson(saved)).bpm, 0f)
        assertFalse(ProjectStore.saveCurrent(dir, name) { error("Could not serialize project") })
        assertEquals(saved, File(dir, "$name.json").readText())
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun projectLoadReplacesPadAssignmentsAndFallsBackForMissingSamples() {
        val engine = PlaybackEngine()
        val raw = FloatArray(4096) { 0.3f }
        fun info(id: String) = SampleInfo(id, id, "$id.wav", 44100, 1, raw.size, 120f, 0, SampleCategory.DRUM)
        fun assignment(pad: Int, id: String) = PadSample(pad, id, PlayMode.ONE_SHOT)

        engine.assignImportedSample(0, raw, assignment(0, "previous"), info("previous"))
        engine.assignImportedSample(1, raw, assignment(1, "previous"), info("previous"))
        engine.triggerOneShot(0)
        val assignments = listOf(assignment(1, "missing"), assignment(2, "saved"))
            .joinToString(prefix = "[", postfix = "]") {
                ProjectFile.padAssignmentToJson(it.pad, it.sampleId, it)
            }
        val loaded = project("Next set").copy(bpm = 135f, assignmentsJson = assignments)
        assertFalse(engine.loadProject(loaded.copy(sequencesJson = "[{}]")) { null })
        assertEquals(setOf(0, 1), engine.importedPadIds())

        assertTrue(engine.loadProject(loaded) { id ->
            if (id == "saved") Pcm(raw) to info(id) else null
        })
        assertEquals(setOf(2), engine.importedPadIds())
        assertEquals("saved", engine.importedSampleName(2))
        assertEquals(135f, engine.bpm, 0f)
        val output = ShortArray(1024)
        engine.renderBlock(output)
        assertTrue(output.all { it == 0.toShort() })
    }

    @Test
    fun masterTakeSurvivesFailedExportAndSameSecondExportsHaveUniqueNames() {
        val engine = PlaybackEngine()
        engine.setRecordMode(RecordMode.MASTER)
        val source = FloatArray(8820) { 0.5f }
        val info = SampleInfo("panned", "panned.wav", "panned.wav", 44100, 1, source.size, null, null, SampleCategory.DRUM)
        engine.assignImportedSample(0, source, PadSample(0, info.id, pan = -1f), info)
        engine.triggerOneShot(0)
        val liveOutput = ShortArray(9 * 1024)
        repeat(9) { block ->
            val output = ShortArray(1024)
            engine.renderBlock(output)
            output.copyInto(liveOutput, block * output.size)
        }
        val capture = checkNotNull(engine.finishMasterRecording())
        assertEquals(9 * 512, capture.frames)
        assertTrue(liveOutput[0] != liveOutput[1])
        org.junit.Assert.assertArrayEquals(liveOutput, capture.samples.copyOf(capture.frames * 2))

        val dir = files.newFolder()
        val name = "master-20261206-120000"
        assertNull(WavWriter.saveMasterRecording(File(dir, "missing"), name, capture))
        assertFalse(engine.masterRecording)
        val retry = checkNotNull(engine.finishMasterRecording())
        val first = checkNotNull(WavWriter.saveMasterRecording(dir, name, retry))
        engine.setRecordMode(RecordMode.DRUMS)
        assertTrue(engine.isRecording)
        val second = checkNotNull(WavWriter.saveMasterRecording(dir, name, retry))
        assertTrue(first != second)
        assertEquals(capture.frames, WavWriter.readInfo(first)?.frames)
        assertEquals(2, WavWriter.readInfo(first)?.channels)
        val pcm = java.nio.ByteBuffer.wrap(first.readBytes(), 44, liveOutput.size * 2)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val exported = ShortArray(liveOutput.size)
        pcm.get(exported)
        org.junit.Assert.assertArrayEquals(liveOutput, exported)
        assertEquals(capture.frames, WavWriter.readInfo(second)?.frames)
    }

    @Test
    fun recordMode_songCapturesLoopTapsAsClips() {
        val engine = PlaybackEngine()
        engine.setRecordMode(RecordMode.SONG)
        assertFalse(engine.isRecording)
        // Pad 5 is a Pad-column loop pad: tap to start, tap to stop.
        engine.triggerPad(5)
        assertTrue(engine.songTimeline.list().isEmpty())
        engine.triggerPad(5)
        val clips = engine.songTimeline.list()
        assertEquals(1, clips.size)
        assertEquals(5, clips[0].track)
        assertEquals(1, clips[0].startBar)
        assertEquals(1, clips[0].lengthBars)
        assertEquals(5, clips[0].pad)
        // A one-shot tap becomes a 1-bar clip on its track.
        engine.triggerPad(0)
        assertEquals(2, engine.songTimeline.list().size)
        assertEquals(0, engine.songTimeline.clipAt(0, 1)?.pad)
        // Leaving SONG mode stops DRUMS recording from being on.
        engine.setRecordMode(RecordMode.DRUMS)
        assertTrue(engine.isRecording)
        engine.setRecordMode(RecordMode.OFF)
        assertFalse(engine.isRecording)
    }

    @Test
    fun gatePad_pressAndRelease() {
        val engine = PlaybackEngine()
        val raw = SampleEngine.sineTone(440.0, 0.5)
        val info = SampleInfo("g1", "gate.wav", "gate.wav", 44100, 1, 22050, 120f, 60, SampleCategory.DRUM)
        engine.assignImportedSample(
            0, raw,
            PadSample(pad = 0, sampleId = "g1", playMode = PlayMode.GATE), info,
        )
        assertTrue(engine.activeGatePads().isEmpty())
        engine.pressGatePad(0)
        assertEquals(setOf(0), engine.activeGatePads())
        engine.pressGatePad(0) // second press is a no-op
        assertEquals(1, engine.activeGatePads().size)
        engine.releaseGatePad(0)
        assertTrue(engine.activeGatePads().isEmpty())
        // A non-GATE pad ignores presses.
        engine.pressGatePad(1)
        assertTrue(engine.activeGatePads().isEmpty())
        // Peaks: 64 buckets from the full-amplitude sine.
        val peaks = engine.samplePeaks(0)
        assertEquals(64, peaks.size)
        assertTrue(peaks.all { it > 0.5f })
        assertEquals(0, engine.samplePeaks(1).size)
    }

    @Test
    fun recordMode_masterShortCaptureReturnsNull() {
        val engine = PlaybackEngine()
        engine.setRecordMode(RecordMode.MASTER)
        assertTrue(engine.masterRecording)
        assertNull(engine.finishMasterRecording())
        assertFalse(engine.masterRecording)
        // setRecordMode back to OFF is a no-op for the buffer.
        engine.setRecordMode(RecordMode.OFF)
    }

    @Test
    fun songTimeline_loadFrom() {
        val source = SongTimeline(16).apply { addClip(0, 1, 4, 0, "Kick 1") }
        val target = SongTimeline(8)
        target.loadFrom(source)
        assertEquals(16, target.lengthBars)
        assertEquals(1, target.list().size)
        assertEquals("Kick 1", target.clipAt(0, 1)?.name)
    }

    @Test
    fun wavWriter_roundTrip() {
        val tmp = File.createTempFile("playrx-test", ".wav")
        try {
            val samples = FloatArray(4410) { i -> (Math.sin(i * 0.1) * 0.5).toFloat() }
            assertTrue(WavWriter.writeWav(tmp, samples, 44100, 1))
            val info = WavWriter.readInfo(tmp)
            assertNotNull(info)
            assertEquals(44100, info!!.sampleRate)
            assertEquals(1, info.channels)
            assertEquals(4410, info.frames)
            // Stereo: frame count is per-channel.
            assertTrue(WavWriter.writeWav(tmp, FloatArray(8820) { 0.1f }, 44100, 2))
            val stereo = WavWriter.readInfo(tmp)
            assertNotNull(stereo)
            assertEquals(2, stereo!!.channels)
            assertEquals(4410, stereo.frames)
            // Guard rails.
            assertNull(WavWriter.readInfo(File.createTempFile("playrx-empty", ".wav")))
            assertTrue(!WavWriter.writeWav(tmp, FloatArray(0), 44100, 1))
            assertTrue(!WavWriter.writeWav(tmp, FloatArray(10), 44100, 3))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun projectFile_assignmentRoundTrip() {
        val assignment = PadSample(
            pad = 5, sampleId = "abc-1", playMode = PlayMode.LOOP,
            transposeSemitones = 3, snapToTempo = true, quantizeBeats = 4f,
            repeatCount = 3, fitLoopToBars = false,
        )
        val json = ProjectFile.padAssignmentToJson(5, "abc-1", assignment)
        val parsed = ProjectFile.padAssignmentFromJson(json)
        assertNotNull(parsed)
        assertEquals(5, parsed!!.first)
        assertEquals("abc-1", parsed.second)
        assertEquals(PlayMode.LOOP, parsed.third.playMode)
        assertEquals(3, parsed.third.transposeSemitones)
        assertEquals(4f, parsed.third.quantizeBeats, 0.001f)
        assertEquals(3, parsed.third.repeatCount)
        assertFalse(parsed.third.fitLoopToBars)
        val legacy = json.replace("\"fitBars\":false,", "")
        assertTrue(ProjectFile.padAssignmentFromJson(legacy)!!.third.fitLoopToBars)
        assertNull(ProjectFile.padAssignmentFromJson("{}"))
    }

    @Test
    fun projectFile_fullRoundTrip() {
        val sequences = SequenceStore().apply {
            updateSelected { it.withCell(0, 0, StepCell(on = true)) }
        }
        val song = SongTimeline(16).apply { addClip(5, 1, 4, 5, "Pad 1") }
        val data = ProjectData(
            name = "My Song", bpm = 127f, projectKeyMidi = 5, masterVolume = 0.9f,
            defaultQuantizeBeats = 4f, defaultSnapToTempo = true,
            sequencesJson = sequences.toJson(), songJson = song.toJson(),
            assignmentsJson = "[" + ProjectFile.padAssignmentToJson(
                5, "abc-1",
                PadSample(pad = 5, sampleId = "abc-1", playMode = PlayMode.LOOP),
            ) + "]",
        )
        val parsed = ProjectFile.fromJson(ProjectFile.toJson(data))
        assertNotNull(parsed)
        assertEquals("My Song", parsed!!.name)
        assertEquals(127f, parsed.bpm, 0.001f)
        assertEquals(5, parsed.projectKeyMidi)
        // The embedded sequences + song parse back.
        val seqStore = SequenceStore()
        assertTrue(seqStore.loadJson(parsed.sequencesJson))
        assertTrue(seqStore.selected()!!.cell(0, 0).on)
        val parsedSong = SongTimeline.fromJson(parsed.songJson)
        assertNotNull(parsedSong)
        assertEquals(1, parsedSong!!.list().size)
        assertEquals("Pad 1", parsedSong.clipAt(5, 1)?.name)
        val assignments = ProjectFile.splitAssignmentObjects(parsed.assignmentsJson)
        assertEquals(1, assignments.size)
        assertEquals(5, ProjectFile.padAssignmentFromJson(assignments[0])?.first)
        assertNull(ProjectFile.fromJson("garbage"))
        assertEquals("Untitled", ProjectStore.sanitizeName("   "))
        assertEquals("My Song", ProjectStore.sanitizeName("My Song!@#"))
    }
}
