package com.playrx.live.audio

import com.playrx.live.midi.ChordDetector
import org.junit.Assert.*
import org.junit.Test

class PadEditorTest {
    private val source = SampleEngine.sineTone(233.08, 1.0)
    private val info = SampleInfo("bb", "Keys", "keys.wav", 44100, 1, source.size, null, 10, SampleCategory.MELODY)
    private val assignment = PadSample(4, "bb", PlayMode.LOOP, snapToTempo = false, followProjectKey = false)

    @Test fun previewPlaysRenderedSliceOnceAndLeavesLiveLoopAlone() {
        val engine = PlaybackEngine()
        val meters = PlaybackMeters()
        val block = ShortArray(1024)
        engine.assignImportedSample(4, source, assignment.copy(startFrame = 512, endFrame = 1536), info)
        assertEquals(1024f / 44100 * engine.bpm / 60, engine.renderedBeats(4)!!, .001f)
        engine.previewPad(4)
        engine.readMeters(meters)
        assertEquals(4, meters.previewPad)
        engine.renderBlock(block)
        assertTrue(block.any { it != 0.toShort() })
        repeat(2) { engine.renderBlock(block) }
        engine.readMeters(meters)
        assertNull(meters.previewPad)
        assertFalse(engine.isPlaying)
        assertTrue(engine.activeLoopPads().isEmpty())
        engine.triggerPad(4)
        engine.previewPad(4)
        engine.previewPad(null)
        engine.readMeters(meters)
        assertNull(meters.previewPad)
        assertEquals(setOf(4), engine.activeLoopPads())
        engine.renderBlock(block)
        assertTrue(block.any { it != 0.toShort() })
    }

    @Test fun tuningTracksLatchedMidiProjectAndManualPitchWithoutDoubleCounting() {
        val engine = PlaybackEngine()
        engine.assignImportedSample(4, source, assignment, info)
        assertEquals(PadTuning(null, 0, 10), engine.padTuning(4))
        val chord = checkNotNull(ChordDetector.detect(setOf(48, 52, 55)))
        engine.setLiveChord(chord)
        engine.setFollowLiveChords(true)
        engine.setLiveChord(null)
        assertEquals(PadTuning(chord.name, 2, 0), engine.padTuning(4))
        engine.setProjectKey(11)
        engine.updateImportedAssignment(4, assignment.copy(followProjectKey = true, transposeSemitones = 3))
        assertEquals(PadTuning(chord.name, 5, 3), engine.padTuning(4))
        engine.setPadChordFollow(4, false)
        assertEquals(PadTuning(chord.name, 4, 2), engine.padTuning(4))
        engine.clearLiveChord()
        assertEquals(PadTuning(null, 4, 2), engine.padTuning(4))
    }
}
