package com.playrx.live.ui

import com.playrx.live.audio.*
import org.junit.Assert.*
import org.junit.Test

class BeatCountersTest {
    @Test fun gateUsesTrimmedFramesAndStopsOnReleaseWithoutStartingTransport() {
        val engine = PlaybackEngine()
        val rate = SampleBank.SAMPLE_RATE
        val meters = PlaybackMeters()
        engine.assignImportedSample(3, FloatArray(rate),
            PadSample(3, "gate", PlayMode.GATE, endFrame = rate / 2),
            SampleInfo("gate", "Note", "note.wav", rate, 1, rate, null, null, SampleCategory.MELODY))
        engine.pressGatePad(3)
        engine.renderBlock(ShortArray(rate / 2))
        assertFalse(engine.isPlaying)
        assertTrue(engine.readMeters(meters))
        assertEquals(1f, meters.duration[3], 0.001f)
        assertEquals(0.5f, meters.position[3], 0.001f)
        engine.releaseGatePad(3)
        assertFalse(engine.readMeters(meters))
        assertEquals(0f, meters.duration[3])
    }


    @Test fun ringsFollowDifferentRenderedLengthsAndLaunchOffsets() {
        val engine = PlaybackEngine()
        val rate = SampleBank.SAMPLE_RATE
        val meters = PlaybackMeters()
        val counters = ConsoleCounters()
        for (pad in 0..1) {
            val sample = FloatArray(rate * (pad + 1))
            engine.assignImportedSample(pad, sample, PadSample(pad, "loop", PlayMode.LOOP, snapToTempo = false),
                SampleInfo("loop", "Pulse", "pulse.wav", rate, 1, sample.size, null, null, SampleCategory.DRUM))
            engine.triggerPad(pad)
            engine.renderBlock(ShortArray(rate)) // Half a second, one beat.
        }
        engine.renderBlock(ShortArray(rate / 2))
        assertTrue(engine.readMeters(meters))
        counters.refresh(meters, 2, 8)
        assertEquals(0.25f, counters.pads[0].progress, 0.001f)
        assertEquals(0.375f, counters.pads[1].progress, 0.001f)
        assertEquals(2, counters.pads[1].beat)
        assertEquals(counters.pads[1].progress, counters.loop.progress)
        assertEquals(0.3125f, counters.sequence.progress, 0.001f)
        assertEquals(0.625f, counters.drums.progress, 0.001f)
        assertEquals(2.5f / 32, counters.song.progress, 0.001f)
        engine.setPlaying(false)
        engine.renderBlock(ShortArray(256))
        assertFalse(engine.readMeters(meters))
        counters.refresh(meters, 2, 8)
        assertEquals(0.375f, counters.pads[1].progress, 0.001f)
        engine.stopAll()
        assertFalse(engine.readMeters(meters))
        counters.refresh(meters, 2, 8)
        assertEquals(0, counters.pads[1].beat)
        assertEquals(0f, counters.loop.progress)
    }
}
